package com.yourowncrm.controller;

import com.yourowncrm.config.RoleSeeder;
import com.yourowncrm.exception.BusinessException;
import com.yourowncrm.security.RateLimiter;
import com.yourowncrm.security.TenantSubdomainResolver;
import com.yourowncrm.model.Tenant;
import com.yourowncrm.model.User;
import com.yourowncrm.model.enums.UserRole;
import com.yourowncrm.repository.TenantRepository;
import com.yourowncrm.repository.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@RestController
@RequestMapping("/api/public")
public class PublicController {

    private static final Logger log   = LoggerFactory.getLogger(PublicController.class);
    private static final Logger AUDIT = LoggerFactory.getLogger("AUDIT");

    private final TenantRepository      tenantRepo;
    private final UserRepository        userRepo;
    private final PasswordEncoder       encoder;
    private final RateLimiter           rateLimiter;
    private final RoleSeeder            roleSeeder;
    private final TenantSubdomainResolver subdomainResolver;

    public PublicController(TenantRepository tenantRepo,
                            UserRepository userRepo,
                            PasswordEncoder encoder,
                            RateLimiter rateLimiter,
                            RoleSeeder roleSeeder) {
        this(tenantRepo, userRepo, encoder, rateLimiter, roleSeeder, new TenantSubdomainResolver(""));
    }

    @Autowired
    public PublicController(TenantRepository tenantRepo,
                            UserRepository userRepo,
                            PasswordEncoder encoder,
                            RateLimiter rateLimiter,
                            RoleSeeder roleSeeder,
                            TenantSubdomainResolver subdomainResolver) {
        this.tenantRepo        = tenantRepo;
        this.userRepo          = userRepo;
        this.encoder           = encoder;
        this.rateLimiter       = rateLimiter;
        this.roleSeeder        = roleSeeder;
        this.subdomainResolver = subdomainResolver;
    }

    /** Real-time slug availability check — called as the user types in the signup form */
    @GetMapping("/check-slug")
    public Map<String, Object> checkSlug(@RequestParam String slug,
                                        HttpServletRequest request) {
        // 30 slug checks per minute per IP
        rateLimiter.check("slug-check", getClientIp(request), 30, 60);
        String normalised = normaliseSlug(slug);
        boolean available = normalised.length() >= 3
                && !subdomainResolver.isReservedSlug(normalised)
                && !tenantRepo.existsBySlug(normalised);
        return Map.of("slug", normalised, "available", available);
    }

    /** Resolves tenant workspace context from the current request subdomain (or optional host query). */
    @GetMapping("/tenant-context")
    public Map<String, Object> getTenantContext(@RequestParam(required = false) String host,
                                              HttpServletRequest request) {
        Optional<String> slugOpt = subdomainResolver.extractSubdomainSlug(request);
        if (slugOpt.isEmpty() && host != null && !host.isBlank()) {
            slugOpt = subdomainResolver.extractSubdomainFromHostname(host);
        }
        String baseDomain = subdomainResolver.getBaseDomain();
        if (slugOpt.isEmpty()) {
            return Map.of(
                "subdomainDetected", false,
                "slug", "",
                "found", false,
                "practiceName", "Your Own CRM",
                "baseDomain", baseDomain
            );
        }
        String slug = slugOpt.get();
        Optional<Tenant> tenant = tenantRepo.findBySlug(slug);
        return Map.of(
            "subdomainDetected", true,
            "slug", slug,
            "found", tenant.isPresent(),
            "practiceName", tenant.map(Tenant::getName).orElse("Your Own CRM"),
            "baseDomain", baseDomain
        );
    }

    /** Fetch dynamic practice name by slug for login page */
    @GetMapping("/practice-name")
    public Map<String, Object> getPracticeName(@RequestParam String slug) {
        String normalised = normaliseSlug(slug);
        String name = tenantRepo.findBySlug(normalised)
                .map(Tenant::getName)
                .orElse("Your Own CRM");
        return Map.of("practiceName", name);
    }

    /**
     * Self-serve tenant registration.
     * Creates a Tenant + SUPER_ADMIN user in a single operation.
     * The new admin can then log in and configure locations, staff etc.
     */
    @PostMapping("/signup")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public Map<String, Object> signup(@Valid @RequestBody SignupRequest req,
                                      HttpServletRequest request) {
        // 5 signup attempts per hour per IP — prevents automated tenant spam
        rateLimiter.check("signup", getClientIp(request), 5, 3600);
        String slug = normaliseSlug(req.getOrgSlug());

        if (slug.length() < 3) {
            throw new BusinessException(
                "Organisation URL must be at least 3 characters (letters, numbers, hyphens only).");
        }
        if (subdomainResolver.isReservedSlug(slug)) {
            throw new BusinessException(
                "That subdomain name is reserved. Please choose a different one.");
        }
        if (tenantRepo.existsBySlug(slug)) {
            throw new BusinessException(
                "That organisation URL is already taken. Please choose a different one.");
        }
        if (userRepo.existsByUsernameIgnoreCase(req.getUsername().trim())) {
            throw new BusinessException(
                "Username '" + req.getUsername().trim() + "' is already in use. Please choose another.");
        }

        // Create tenant & seed default RBAC roles
        Tenant tenant = new Tenant();
        tenant.setId(UUID.randomUUID());
        tenant.setName(req.getOrgName().trim());
        tenant.setSlug(slug);
        tenant.setTimezone("America/New_York");
        tenant.setCurrencyCode("USD");
        tenant.setActive(true);
        tenant = tenantRepo.save(tenant);
        roleSeeder.seedDefaultRolesFor(tenant.getId());

        // Create SUPER_ADMIN user
        User admin = new User();
        admin.setTenantId(tenant.getId());
        admin.setUsername(req.getUsername().toLowerCase().trim());
        admin.setFirstName(req.getFirstName().trim());
        admin.setLastName(req.getLastName().trim());
        admin.setEmail(req.getEmail().toLowerCase().trim());
        admin.setPhone(req.getPhone() != null ? req.getPhone().trim() : null);
        admin.setPasswordHash(encoder.encode(req.getPassword()));
        admin.setRole(UserRole.SUPER_ADMIN);
        admin.setRoleName(UserRole.SUPER_ADMIN.name());
        admin.setActive(true);
        admin.setCanBookAppts(true);
        userRepo.save(admin);

        AUDIT.info("NEW_TENANT_SIGNUP org=\"{}\" slug=\"{}\" admin=\"{}\" email=\"{}\"",
                tenant.getName(), slug, req.getUsername(), req.getEmail());
        log.info("New tenant registered: {} (slug: {}, admin: {})",
                tenant.getName(), slug, req.getUsername());

        String workspaceUrl = subdomainResolver.resolveTenantBaseUrl(slug, request, "");
        return Map.of(
            "orgName",      tenant.getName(),
            "slug",         slug,
            "workspaceUrl", workspaceUrl,
            "username",     admin.getUsername(),
            "message",      "Account created successfully. You can now log in."
        );
    }

    /** Extract real client IP, respecting X-Forwarded-For from OCI Load Balancer */
    private String getClientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            // X-Forwarded-For can be a comma-separated list; take the first (original client)
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }

    /** Converts any user input into a safe org slug */
    private String normaliseSlug(String input) {
        if (input == null) return "";
        return input.toLowerCase().trim()
                .replaceAll("[^a-z0-9-]", "-")
                .replaceAll("-{2,}", "-")
                .replaceAll("^-+|-+$", "");
    }

    public static class SignupRequest {
        @NotBlank @Size(min = 2, max = 100)
        private String orgName;

        @NotBlank @Size(min = 3, max = 40)
        private String orgSlug;

        @NotBlank @Size(min = 2, max = 50)
        private String firstName;

        @NotBlank @Size(min = 2, max = 50)
        private String lastName;

        @NotBlank @Email
        private String email;

        private String phone;

        @NotBlank @Size(min = 3, max = 30)
        private String username;

        @NotBlank @Size(min = 8, max = 128)
        private String password;

        public String getOrgName()    { return orgName; }
        public String getOrgSlug()    { return orgSlug; }
        public String getFirstName()  { return firstName; }
        public String getLastName()   { return lastName; }
        public String getEmail()      { return email; }
        public String getPhone()      { return phone; }
        public String getUsername()   { return username; }
        public String getPassword()   { return password; }
        public void setOrgName(String v)   { this.orgName = v; }
        public void setOrgSlug(String v)   { this.orgSlug = v; }
        public void setFirstName(String v) { this.firstName = v; }
        public void setLastName(String v)  { this.lastName = v; }
        public void setEmail(String v)     { this.email = v; }
        public void setPhone(String v)     { this.phone = v; }
        public void setUsername(String v)  { this.username = v; }
        public void setPassword(String v)  { this.password = v; }
    }
}