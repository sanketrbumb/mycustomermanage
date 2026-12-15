package com.yourowncrm.security;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.server.ResponseStatusException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import com.yourowncrm.repository.RevokedTokenRepository;
import com.yourowncrm.repository.UserSessionRepository;
import com.yourowncrm.repository.TenantRepository;
import com.yourowncrm.model.UserSession;
import com.yourowncrm.model.Tenant;
import java.time.Instant;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtTokenProvider tokenProvider;
    private final PermissionService permissionService;
    private final RevokedTokenRepository revokedTokenRepository;
    private final UserSessionRepository userSessionRepository;
    private final TenantRepository tenantRepository;

    @Autowired
    public JwtAuthenticationFilter(JwtTokenProvider tokenProvider,
            PermissionService permissionService,
            RevokedTokenRepository revokedTokenRepository,
            UserSessionRepository userSessionRepository,
            TenantRepository tenantRepository) {
        this.tokenProvider = tokenProvider;
        this.permissionService = permissionService;
        this.revokedTokenRepository = revokedTokenRepository;
        this.userSessionRepository = userSessionRepository;
        this.tenantRepository = tenantRepository;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req,
            HttpServletResponse res,
            FilterChain chain) throws ServletException, IOException {
        String token = resolveToken(req);
        if (token != null && tokenProvider.validateToken(token)) {
            // Revocation is shared in the database, so logout works across all
            // Cloud Run instances rather than relying on a process-local UUID.
            UUID tokenId = tokenProvider.getTokenId(token);
            if (revokedTokenRepository.existsById(tokenId)) {
                res.sendError(HttpServletResponse.SC_UNAUTHORIZED, "Session has been revoked");
                return;
            }

            var claims = tokenProvider.parseToken(token);
            UUID tenantId = UUID.fromString(claims.get("tenantId", String.class));
            Long userId = Long.valueOf(claims.getSubject());
            UserSession session = userSessionRepository.findById(tokenId).orElse(null);
            if (session == null || !session.getTenantId().equals(tenantId)
                    || !session.getUserId().equals(userId)) {
                revokedTokenRepository.revoke(tokenId, tokenProvider.getExpiration(token).toInstant());
                res.sendError(HttpServletResponse.SC_UNAUTHORIZED, "Session is no longer valid; please sign in again");
                return;
            }
            Tenant tenant = tenantRepository.findById(tenantId).orElse(null);
            if (tenant == null) {
                revokedTokenRepository.revoke(tokenId, tokenProvider.getExpiration(token).toInstant());
                res.sendError(HttpServletResponse.SC_UNAUTHORIZED, "Session tenant is unavailable");
                return;
            }
            int idleMinutes = tenant.getIdleTimeoutMinutes() > 0 ? tenant.getIdleTimeoutMinutes() : 60;
            Instant now = Instant.now();
            if (!session.getLastActivityAt().plusSeconds(idleMinutes * 60L).isAfter(now)) {
                revokedTokenRepository.revoke(tokenId, tokenProvider.getExpiration(token).toInstant());
                res.sendError(HttpServletResponse.SC_UNAUTHORIZED, "Session expired due to inactivity");
                return;
            }
            // Only explicit browser activity heartbeats refresh the server-side idle clock.
            // Background API polling cannot keep an unattended session alive.
            if ("/api/auth/activity".equals(req.getServletPath()) && "POST".equalsIgnoreCase(req.getMethod())) {
                userSessionRepository.touch(tokenId, now);
            }

            Set<String> permissions;
            String roleAuthority;
            try {
                permissions = permissionService.permissionNamesFor(tenantId, userId);
                roleAuthority = permissionService.roleAuthorityFor(tenantId, userId);
            } catch (ResponseStatusException ex) {
                revokedTokenRepository.revoke(tokenId, tokenProvider.getExpiration(token).toInstant());
                userSessionRepository.deleteById(tokenId);
                res.sendError(HttpServletResponse.SC_UNAUTHORIZED,
                        ex.getReason() != null ? ex.getReason() : "Account unavailable; please sign in again");
                return;
            }
            List<GrantedAuthority> authorities = new ArrayList<>();
            authorities.add(new SimpleGrantedAuthority(roleAuthority));
            for (String perm : permissions) {
                authorities.add(new SimpleGrantedAuthority(perm));
            }

            var auth = new UsernamePasswordAuthenticationToken(
                    claims,
                    null,
                    authorities);
            SecurityContextHolder.getContext().setAuthentication(auth);
        }
        chain.doFilter(req, res);
    }

    private String resolveToken(HttpServletRequest req) {
        String bearer = req.getHeader("Authorization");
        if (StringUtils.hasText(bearer) && bearer.startsWith("Bearer ")) {
            return bearer.substring(7);
        }
        return null;
    }
}
