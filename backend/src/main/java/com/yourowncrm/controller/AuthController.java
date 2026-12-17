package com.yourowncrm.controller;
import com.yourowncrm.dto.request.LoginRequest;
import com.yourowncrm.dto.response.AuthResponse;
import com.yourowncrm.exception.BusinessException;
import com.yourowncrm.security.JwtTokenProvider;
import com.yourowncrm.security.TenantSubdomainResolver;
import com.yourowncrm.security.RateLimiter;
import com.yourowncrm.service.UserService;
import com.yourowncrm.repository.RevokedTokenRepository;
import com.yourowncrm.repository.UserSessionRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.*;

@RestController @RequestMapping("/api/auth") public class AuthController {
    private static final Logger AUDIT = LoggerFactory.getLogger("AUDIT");

    private final UserService userService;
    private final JwtTokenProvider jwtProvider;
    private final RevokedTokenRepository revokedTokenRepository;
    private final UserSessionRepository userSessionRepository;
    private final TenantSubdomainResolver subdomainResolver;
    private final RateLimiter rateLimiter;

    @org.springframework.beans.factory.annotation.Autowired
    public AuthController(UserService userService, JwtTokenProvider jwtProvider,
                          RevokedTokenRepository revokedTokenRepository,
                          UserSessionRepository userSessionRepository,
                          TenantSubdomainResolver subdomainResolver,
                          RateLimiter rateLimiter) {
        this.userService = userService;
        this.jwtProvider = jwtProvider;
        this.revokedTokenRepository = revokedTokenRepository;
        this.userSessionRepository = userSessionRepository;
        this.subdomainResolver = subdomainResolver;
        this.rateLimiter = rateLimiter;
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest req, HttpServletRequest request) {
        String remoteAddress = request.getRemoteAddr() == null ? "unknown" : request.getRemoteAddr();
        String tenantKey = req.getTenantSlug() == null ? "" : req.getTenantSlug().trim().toLowerCase(java.util.Locale.ROOT);
        String usernameKey = req.getUsername() == null ? "" : req.getUsername().trim().toLowerCase(java.util.Locale.ROOT);
        rateLimiter.check("login-ip", remoteAddress, 30, 60);
        rateLimiter.check("login-account", tenantKey + ":" + usernameKey, 10, 900);
        subdomainResolver.extractSubdomainSlug(request).ifPresent(hostSlug -> {
            if (req.getTenantSlug() == null || req.getTenantSlug().isBlank()) {
                req.setTenantSlug(hostSlug);
            } else if (!hostSlug.equalsIgnoreCase(req.getTenantSlug().trim())) {
                throw new BusinessException(
                    "Please sign in at the workspace URL for '" + req.getTenantSlug().trim() + "'.");
            }
        });
        return userService.login(req);
    }

    /**
     * Revoke the presented JWT in the shared database so it cannot be reused
     * after logout, including when requests are routed to another instance.
     */
    @PostMapping("/logout")
    public void logout(@RequestHeader(value = "Authorization", required = false) String token) {
        if (token == null || !token.startsWith("Bearer ")) {
            AUDIT.info("LOGOUT (no token)");
            return;
        }

        String rawToken = token.substring(7);
        final Long userId;
        final String username;
        final java.util.UUID tokenId;
        final java.time.Instant expiresAt;
        try {
            userId = jwtProvider.getUserId(rawToken);
            username = jwtProvider.getUsername(rawToken);
            tokenId = jwtProvider.getTokenId(rawToken);
            expiresAt = jwtProvider.getExpiration(rawToken).toInstant();
        } catch (Exception invalidToken) {
            AUDIT.info("LOGOUT (invalid/expired token)");
            return;
        }

        // Do not swallow persistence failures: the caller must know if revocation failed.
        revokedTokenRepository.revoke(tokenId, expiresAt);
        userSessionRepository.deleteById(tokenId);
        AUDIT.info("LOGOUT user={} userId={}", username, userId);
    }
}
