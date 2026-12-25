package com.yourowncrm.service.impl;

import com.yourowncrm.dto.request.LoginRequest;
import com.yourowncrm.dto.response.AuthResponse;
import com.yourowncrm.exception.BusinessException;
import com.yourowncrm.exception.ResourceNotFoundException;
import com.yourowncrm.model.Tenant;
import com.yourowncrm.model.User;
import com.yourowncrm.model.enums.UserRole;
import com.yourowncrm.repository.LocationRepository;
import com.yourowncrm.repository.RoleRepository;
import com.yourowncrm.repository.TenantRepository;
import com.yourowncrm.repository.UserRepository;
import com.yourowncrm.repository.UserSessionRepository;
import com.yourowncrm.model.UserSession;
import com.yourowncrm.security.JwtTokenProvider;
import com.yourowncrm.security.Permission;
import com.yourowncrm.service.UserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

@Service
public class UserServiceImpl implements UserService {

    private static final org.slf4j.Logger AUDIT = LoggerFactory.getLogger("AUDIT");

    private static final Logger log = Logger.getLogger(UserServiceImpl.class.getName());
    private static final int MAX_FAIL = 5;

    private final UserRepository     userRepo;
    private final TenantRepository   tenantRepo;
    private final LocationRepository locationRepo;
    private final RoleRepository     roleRepo;
    private final PasswordEncoder    encoder;
    private final JwtTokenProvider   jwtProvider;
    private final UserSessionRepository userSessionRepo;

    @Autowired
    public UserServiceImpl(UserRepository userRepo, TenantRepository tenantRepo,
                           LocationRepository locationRepo,
                           RoleRepository roleRepo,
                           PasswordEncoder encoder, JwtTokenProvider jwtProvider,
                           UserSessionRepository userSessionRepo) {
        this.userRepo     = userRepo;
        this.tenantRepo   = tenantRepo;
        this.locationRepo = locationRepo;
        this.roleRepo     = roleRepo;
        this.encoder      = encoder;
        this.jwtProvider  = jwtProvider;
        this.userSessionRepo = userSessionRepo;
    }

    @Override
    // Commit failed-login counters even when the invalid-credentials exception is
    // returned; otherwise Spring's default rollback would reset the lockout counter.
    @Transactional(noRollbackFor = BusinessException.class)
    public AuthResponse login(LoginRequest req) {
        String tenantSlug = req.getTenantSlug() != null
                ? req.getTenantSlug().trim().toLowerCase(java.util.Locale.ROOT)
                : "";
        String usernameInput = req.getUsername() != null ? req.getUsername().trim() : "";
        var tenant = tenantRepo.findBySlug(tenantSlug)
            .orElseThrow(() -> {
                AUDIT.warn("LOGIN_FAILED user={} tenant={} reason=tenant_not_found",
                        usernameInput, tenantSlug);
                return new BusinessException("Organisation not found: " + req.getTenantSlug());
            });
        if (!tenant.isActive()) {
            AUDIT.warn("LOGIN_FAILED user={} tenant={} reason=tenant_disabled",
                    usernameInput, tenantSlug);
            throw new BusinessException("This organization's CRM access is currently disabled.");
        }
        var user = userRepo.findByTenantIdAndUsernameIgnoreCase(tenant.getId(), usernameInput)
            .orElseThrow(() -> {
                AUDIT.warn("LOGIN_FAILED user={} tenant={} reason=user_not_found",
                        usernameInput, tenantSlug);
                return new BusinessException("Invalid credentials");
            });

        if (!user.isActive()) {
            AUDIT.warn("LOGIN_FAILED user={} tenant={} reason=account_deactivated",
                    req.getUsername(), req.getTenantSlug());
            throw new BusinessException("Account is deactivated");
        }
        if (user.isLocked()) {
            AUDIT.warn("LOGIN_FAILED user={} tenant={} reason=account_locked",
                    req.getUsername(), req.getTenantSlug());
            throw new BusinessException("Account locked — contact your administrator");
        }

        if (!encoder.matches(req.getPassword(), user.getPasswordHash())) {
            short fails = (short)(user.getFailCount() + 1);
            user.setFailCount(fails);
            if (fails >= tenant.getMaxFailedLogins()) {
                user.setLocked(true);
                log.warning("User " + user.getUsername() + " locked after " + fails + " failures");
                AUDIT.warn("ACCOUNT_LOCKED user={} tenant={} failures={}",
                        user.getUsername(), req.getTenantSlug(), fails);
            }
            userRepo.save(user);
            AUDIT.warn("LOGIN_FAILED user={} tenant={} reason=bad_password attempt={}",
                    req.getUsername(), req.getTenantSlug(), fails);
            throw new BusinessException("Invalid credentials");
        }

        user.setFailCount((short) 0);
        user.setLastLoginAt(Instant.now());
        userRepo.save(user);

        AUDIT.info("LOGIN_SUCCESS user={} userId={} tenant={} role={}",
                user.getUsername(), user.getId(), req.getTenantSlug(), user.getRole());

        String token = jwtProvider.generateToken(
            user.getId(), user.getUsername(), user.getRole().name(), tenant.getId());
        Instant sessionStartedAt = Instant.now();
        userSessionRepo.save(new UserSession(jwtProvider.getTokenId(token), tenant.getId(),
                user.getId(), sessionStartedAt, jwtProvider.getExpiration(token).toInstant()));

        AuthResponse res = new AuthResponse();
        res.setAccessToken(token);
        res.setUserId(user.getId());
        res.setUsername(user.getUsername());
        res.setFullName(user.getFirstName() + " " + user.getLastName());
        res.setRole(user.getRole());
        res.setTenantId(tenant.getId().toString());
        res.setTenantName(tenant.getName());
        return res;
    }

    @Override
    @Transactional(readOnly=true)
    public List<User> getAll(UUID tenantId) { return userRepo.findByTenantId(tenantId); }

    @Override
    @Transactional(readOnly=true)
    public User getById(UUID tenantId, Long id) {
        return userRepo.findByIdAndTenantId(id, tenantId)
            .orElseThrow(() -> new ResourceNotFoundException("User", id));
    }

    @Override
    @Transactional
    public User create(UUID tenantId, Map<String, Object> req) {
        String username = requireNonBlankName((String) req.get("username"), "Username");
        if (userRepo.findByTenantIdAndUsernameIgnoreCase(tenantId, username).isPresent())
            throw new BusinessException("Username already taken: " + username);
        Tenant tenant = tenantRepo.findById(tenantId)
            .orElseThrow(() -> new BusinessException("Tenant not found"));
        String rawPassword = (String) req.get("password");
        if (rawPassword == null || rawPassword.length() < tenant.getMinPasswordLength()) {
            throw new BusinessException("Password must be at least " + tenant.getMinPasswordLength() + " characters long.");
        }
        User u = new User();
        u.setTenantId(tenantId);
        u.setUsername(username);
        String emailVal = (String) req.get("email");
        u.setEmail(emailVal != null && !emailVal.isBlank() ? emailVal.trim() : null);
        u.setPasswordHash(encoder.encode(rawPassword));
        String firstName = requireNonBlankName((String) req.get("firstName"), "First name");
        String lastName = requireNonBlankName((String) req.get("lastName"), "Last name");
        u.setFirstName(firstName);
        u.setLastName(lastName);
        String requestedRole = (String) req.getOrDefault("role", "STAFF");
        validateRoleChangePermission(null, requestedRole);
        assignRole(u, requestedRole);
        u.setPhone((String) req.get("phone"));
        u.setActive(req.containsKey("active") ? (Boolean) req.get("active") : true);
        if (req.containsKey("canBookAppts")) u.setCanBookAppts((Boolean) req.get("canBookAppts"));
        Long locId = parseLocationId(req.get("locationId"));
        if (locId != null) {
            u.setLocation(locationRepo.findByIdAndTenantId(locId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Location", locId)));
        }
        if (req.containsKey("_createdBy")) u.setCreatedBy((Long) req.get("_createdBy"));
        return userRepo.save(u);
    }

    @Override
    @Transactional
    public User update(UUID tenantId, Long id, Map<String, Object> req) {
        User u = getById(tenantId, id);
        if (req.containsKey("role")) {
            validateRoleChangePermission(u, (String) req.get("role"));
        } else if (u.getRole() == UserRole.SUPER_ADMIN) {
            validateRoleChangePermission(u, UserRole.SUPER_ADMIN.name());
        }
        if (req.containsKey("firstName")) u.setFirstName(requireNonBlankName((String) req.get("firstName"), "First name"));
        if (req.containsKey("lastName"))  u.setLastName(requireNonBlankName((String) req.get("lastName"), "Last name"));
        if (req.containsKey("email")) {
            String emailVal = (String) req.get("email");
            u.setEmail(emailVal != null && !emailVal.isBlank() ? emailVal.trim() : null);
        }
        if (req.containsKey("locationId")) {
            Long locId = parseLocationId(req.get("locationId"));
            if (locId == null) {
                u.setLocation(null);
            } else {
                u.setLocation(locationRepo.findByIdAndTenantId(locId, tenantId)
                    .orElseThrow(() -> new ResourceNotFoundException("Location", locId)));
            }
        }
        if (req.containsKey("phone"))     u.setPhone((String) req.get("phone"));
        if (req.containsKey("role"))      assignRole(u, (String) req.get("role"));
        if (req.containsKey("locked"))       u.setLocked((Boolean) req.get("locked"));
        if (req.containsKey("active")) {
            boolean targetActive = Boolean.TRUE.equals(req.get("active"));
            guardNotSelfOrLastAdminDeactivation(u, targetActive);
            u.setActive(targetActive);
        }
        if (req.containsKey("canBookAppts")) u.setCanBookAppts((Boolean) req.get("canBookAppts"));
        if (req.containsKey("password") && req.get("password") != null
                && !req.get("password").toString().isEmpty()) {
            String rawPassword = req.get("password").toString();
            Tenant tenant = tenantRepo.findById(tenantId)
                .orElseThrow(() -> new BusinessException("Tenant not found"));
            if (rawPassword.length() < tenant.getMinPasswordLength()) {
                throw new BusinessException("Password must be at least " + tenant.getMinPasswordLength() + " characters long.");
            }
            u.setPasswordHash(encoder.encode(rawPassword));
        }
        if (req.containsKey("_updatedBy")) u.setUpdatedBy((Long) req.get("_updatedBy"));
        return userRepo.save(u);
    }

    @Override
    @Transactional
    public void deactivate(UUID tenantId, Long id) {
        User u = getById(tenantId, id);
        if (u.getRole() == UserRole.SUPER_ADMIN) {
            validateRoleChangePermission(u, UserRole.SUPER_ADMIN.name());
        }
        guardNotSelfOrLastAdminDeactivation(u, false);
        u.setActive(false);
        userRepo.save(u);
    }

    /**
     * Prevents non-SUPER_ADMIN callers (e.g., managers with USER_CREATE / USER_EDIT)
     * from creating, modifying, or deactivating SUPER_ADMIN accounts.
     */
    private void validateRoleChangePermission(User target, String requestedRole) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof org.springframework.security.authentication.AnonymousAuthenticationToken) {
            throw new AccessDeniedException("An authenticated caller is required to manage privileged roles.");
        }
        boolean callerIsSuperAdmin = auth.getAuthorities().stream()
                .anyMatch(a -> "ROLE_SUPER_ADMIN".equals(a.getAuthority()));
        if (callerIsSuperAdmin) {
            return;
        }
        if (target != null && target.getRole() == UserRole.SUPER_ADMIN) {
            throw new AccessDeniedException("Only SUPER_ADMIN may modify or deactivate a SUPER_ADMIN account.");
        }
        if (requestedRole != null && "SUPER_ADMIN".equalsIgnoreCase(requestedRole.trim().replace(" ", "_"))) {
            throw new AccessDeniedException("Only SUPER_ADMIN may assign the SUPER_ADMIN role.");
        }
    }

    private void assignRole(User u, String roleStr) {
        if (roleStr == null || roleStr.isBlank()) {
            u.setRole(UserRole.STAFF);
            u.setRoleName("STAFF");
            return;
        }
        String trimmed = roleStr.trim();
        String normalized = trimmed.toUpperCase().replace(" ", "_");
        try {
            UserRole ur = UserRole.valueOf(normalized);
            u.setRole(ur);
            u.setRoleName(trimmed);
        } catch (IllegalArgumentException e) {
            // Custom or renamed role: infer Spring Security coarse role from its granted permissions
            UserRole inferred = UserRole.STAFF;
            if (roleRepo != null && u.getTenantId() != null) {
                var customRoleOpt = roleRepo.findByTenantIdAndName(u.getTenantId(), trimmed);
                if (customRoleOpt.isPresent()) {
                    var perms = customRoleOpt.get().getPermissions();
                    if (perms.contains(Permission.SUBSCRIPTION_MANAGE.name())) {
                        inferred = UserRole.SUPER_ADMIN;
                    } else if (perms.contains(Permission.USER_VIEW.name())
                            || perms.contains(Permission.BILLING_VIEW.name())
                            || perms.contains(Permission.APPOINTMENT_VIEW_ANY.name())) {
                        inferred = UserRole.MANAGER;
                    }
                }
            }
            u.setRole(inferred);
            u.setRoleName(trimmed);
        }
    }

    private void guardNotSelfOrLastAdminDeactivation(User target, boolean activeAfter) {
        if (activeAfter) return;
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof io.jsonwebtoken.Claims claims) {
            String sub = claims.getSubject();
            if (sub != null && sub.equals(String.valueOf(target.getId()))) {
                throw new BusinessException("You cannot deactivate your own account.");
            }
        }
        if (target.getRole() == UserRole.SUPER_ADMIN && target.isActive()) {
            long activeAdmins = userRepo.findByTenantId(target.getTenantId()).stream()
                    .filter(u -> u.isActive() && u.getRole() == UserRole.SUPER_ADMIN)
                    .count();
            if (activeAdmins <= 1) {
                throw new BusinessException("Cannot deactivate the only active Super Admin account.");
            }
        }
    }

    private String requireNonBlankName(String value, String label) {
        if (value == null || value.isBlank()) {
            throw new BusinessException(label + " is required.");
        }
        return value.trim();
    }

    private Long parseLocationId(Object raw) {
        if (raw == null) return null;
        if (raw instanceof Number n) return n.longValue();
        String s = raw.toString().trim();
        if (s.isEmpty()) return null;
        try {
            return Long.valueOf(s);
        } catch (NumberFormatException ex) {
            throw new BusinessException("Invalid location ID: " + s);
        }
    }
}
