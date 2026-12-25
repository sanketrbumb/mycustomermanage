package com.yourowncrm.service.impl;

import com.yourowncrm.exception.BusinessException;
import com.yourowncrm.model.TenancyAdminAccount;
import com.yourowncrm.model.TenancyAdminSession;
import com.yourowncrm.repository.RevokedTokenRepository;
import com.yourowncrm.repository.TenancyAdminAccountRepository;
import com.yourowncrm.repository.TenancyAdminSessionRepository;
import com.yourowncrm.security.JwtTokenProvider;
import com.yourowncrm.security.RateLimiter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
public class TenancyAdminAuthService {

    private static final Logger AUDIT = LoggerFactory.getLogger("AUDIT");
    private static final int MAX_FAIL_ATTEMPTS = 5;
    private static final String INITIAL_PASSWORD = "T3n@ntsett";

    private final TenancyAdminAccountRepository accountRepo;
    private final TenancyAdminSessionRepository sessionRepo;
    private final RevokedTokenRepository revokedTokenRepo;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtProvider;
    private final CredentialEncryptionService encryptionService;
    private final RateLimiter rateLimiter;

    public TenancyAdminAuthService(
            TenancyAdminAccountRepository accountRepo,
            TenancyAdminSessionRepository sessionRepo,
            RevokedTokenRepository revokedTokenRepo,
            PasswordEncoder passwordEncoder,
            JwtTokenProvider jwtProvider,
            CredentialEncryptionService encryptionService,
            RateLimiter rateLimiter) {
        this.accountRepo = accountRepo;
        this.sessionRepo = sessionRepo;
        this.revokedTokenRepo = revokedTokenRepo;
        this.passwordEncoder = passwordEncoder;
        this.jwtProvider = jwtProvider;
        this.encryptionService = encryptionService;
        this.rateLimiter = rateLimiter;
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public Map<String, Object> login(String username, String password, String clientIp) {
        String normalizedUser = username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
        String usernameHash = encryptionService.sha256Hex(normalizedUser);
        rateLimiter.check("tenancy-admin-login-ip", clientIp == null ? "unknown" : clientIp, 30, 60);
        rateLimiter.check("tenancy-admin-login-user", usernameHash, 10, 900);

        TenancyAdminAccount account = accountRepo.findByUsernameHash(usernameHash)
                .orElseThrow(() -> {
                    AUDIT.warn("TENANCY_ADMIN_LOGIN_FAILED reason=unknown_user ip={}", clientIp);
                    return new BusinessException("Invalid credentials");
                });

        if (account.isLocked()) {
            AUDIT.warn("TENANCY_ADMIN_LOGIN_FAILED adminId={} reason=locked", account.getId());
            throw new BusinessException("Account is locked due to too many failed attempts.");
        }

        if (password == null || !passwordEncoder.matches(password, account.getPasswordHash())) {
            short fails = (short) (account.getFailCount() + 1);
            account.setFailCount(fails);
            if (fails >= MAX_FAIL_ATTEMPTS) {
                account.setLocked(true);
                AUDIT.warn("TENANCY_ADMIN_LOCKED adminId={} failures={}", account.getId(), fails);
            }
            accountRepo.save(account);
            AUDIT.warn("TENANCY_ADMIN_LOGIN_FAILED adminId={} reason=bad_password attempt={}", account.getId(), fails);
            throw new BusinessException("Invalid credentials");
        }

        account.setFailCount((short) 0);
        account.setLastLoginAt(Instant.now());
        accountRepo.save(account);

        String decryptedUsername = encryptionService.decrypt(account.getUsernameCiphertext(), account.getKmsKeyName());
        String token = jwtProvider.generateTenancyAdminToken(
                account.getId(),
                decryptedUsername,
                account.isMustResetPassword());
        createSession(token, account.getId());

        AUDIT.info("TENANCY_ADMIN_LOGIN_SUCCESS adminId={} mustResetPassword={}", account.getId(), account.isMustResetPassword());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("accessToken", token);
        out.put("username", decryptedUsername);
        out.put("mustResetPassword", account.isMustResetPassword());
        return out;
    }

    @Transactional
    public Map<String, Object> resetPassword(String rawToken, String currentPassword, String newPassword, String confirmPassword) {
        Long adminId = jwtProvider.getUserId(rawToken);
        UUID oldTokenId = jwtProvider.getTokenId(rawToken);
        Instant oldExpiry = jwtProvider.getExpiration(rawToken).toInstant();

        TenancyAdminAccount account = accountRepo.findById(adminId)
                .orElseThrow(() -> new BusinessException("Tenancy admin account was not found."));

        if (currentPassword == null || !passwordEncoder.matches(currentPassword, account.getPasswordHash())) {
            throw new BusinessException("Current password is incorrect.");
        }
        if (newPassword == null || newPassword.length() < 8 || newPassword.length() > 128) {
            throw new BusinessException("New password must be between 8 and 128 characters.");
        }
        if (!newPassword.equals(confirmPassword)) {
            throw new BusinessException("New password and confirmation password do not match.");
        }
        if (INITIAL_PASSWORD.equals(newPassword) || passwordEncoder.matches(newPassword, account.getPasswordHash())) {
            throw new BusinessException("Please choose a new password different from the current or initial password.");
        }

        account.setPasswordHash(passwordEncoder.encode(newPassword));
        account.setMustResetPassword(false);
        account.setPasswordUpdatedAt(Instant.now());
        account.setFailCount((short) 0);
        accountRepo.save(account);

        revokedTokenRepo.revoke(oldTokenId, oldExpiry);
        sessionRepo.deleteByAdminId(adminId);

        String decryptedUsername = encryptionService.decrypt(account.getUsernameCiphertext(), account.getKmsKeyName());
        String freshToken = jwtProvider.generateTenancyAdminToken(adminId, decryptedUsername, false);
        createSession(freshToken, adminId);

        AUDIT.info("TENANCY_ADMIN_PASSWORD_RESET adminId={}", adminId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("accessToken", freshToken);
        out.put("username", decryptedUsername);
        out.put("mustResetPassword", false);
        out.put("message", "Password updated successfully.");
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> me(String rawToken) {
        Long adminId = jwtProvider.getUserId(rawToken);
        TenancyAdminAccount account = accountRepo.findById(adminId)
                .orElseThrow(() -> new BusinessException("Tenancy admin account was not found."));
        String decryptedUsername = encryptionService.decrypt(account.getUsernameCiphertext(), account.getKmsKeyName());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("username", decryptedUsername);
        out.put("mustResetPassword", account.isMustResetPassword());
        out.put("lastLoginAt", account.getLastLoginAt());
        out.put("passwordUpdatedAt", account.getPasswordUpdatedAt());
        return out;
    }

    @Transactional
    public void logout(String bearerHeader) {
        if (bearerHeader == null || !bearerHeader.startsWith("Bearer ")) {
            return;
        }
        String rawToken = bearerHeader.substring(7);
        try {
            UUID tokenId = jwtProvider.getTokenId(rawToken);
            Instant expiresAt = jwtProvider.getExpiration(rawToken).toInstant();
            revokedTokenRepo.revoke(tokenId, expiresAt);
            sessionRepo.deleteById(tokenId);
            AUDIT.info("TENANCY_ADMIN_LOGOUT adminId={}", jwtProvider.getUserId(rawToken));
        } catch (Exception ignored) {
            // Invalid or already-expired token requires no further action.
        }
    }

    private void createSession(String token, Long adminId) {
        Instant now = Instant.now();
        TenancyAdminSession session = new TenancyAdminSession();
        session.setTokenId(jwtProvider.getTokenId(token));
        session.setAdminId(adminId);
        session.setCreatedAt(now);
        session.setLastActivityAt(now);
        session.setExpiresAt(jwtProvider.getExpiration(token).toInstant());
        sessionRepo.save(session);
    }
}
