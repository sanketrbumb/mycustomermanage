package com.yourowncrm.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Resolves tenant slugs from request hostnames such as <tenant>.busaalcsm.com
 * (or <tenant>.localhost during local development).
 */
@Component
public class TenantSubdomainResolver {

    private static final Set<String> RESERVED_SUBDOMAINS = Set.of(
        "www", "app", "api", "admin", "mail", "smtp", "cdn", "static",
        "assets", "docs", "support", "status", "billing", "auth", "login", "signup"
    );
    private static final Pattern VALID_LABEL = Pattern.compile("^[a-z0-9](?:[a-z0-9-]{0,58}[a-z0-9])?$");

    private final String baseDomain;

    public TenantSubdomainResolver(@Value("${app.domain.base-domain:}") String baseDomain) {
        this.baseDomain = normalizeHost(baseDomain);
    }

    public String getBaseDomain() {
        return baseDomain;
    }

    public boolean isReservedSlug(String slug) {
        return slug != null && RESERVED_SUBDOMAINS.contains(slug.toLowerCase(Locale.ROOT));
    }

    /** Extracts a tenant slug from X-Forwarded-Host / Host on the incoming HTTP request. */
    public Optional<String> extractSubdomainSlug(HttpServletRequest request) {
        if (request == null) return Optional.empty();
        String forwardedHost = request.getHeader("X-Forwarded-Host");
        String host = (forwardedHost != null && !forwardedHost.isBlank())
                ? forwardedHost.split(",")[0].trim()
                : request.getHeader("Host");
        if (host == null || host.isBlank()) {
            host = request.getServerName();
        }
        return extractSubdomainFromHostname(host);
    }

    /** Extracts a single-label tenant slug from a hostname or host:port value. */
    public Optional<String> extractSubdomainFromHostname(String rawHost) {
        String host = normalizeHost(rawHost);
        if (host.isEmpty()) return Optional.empty();

        String candidate = null;
        if (!baseDomain.isEmpty()) {
            if (host.equals(baseDomain)) return Optional.empty();
            String suffix = "." + baseDomain;
            if (host.endsWith(suffix)) {
                candidate = host.substring(0, host.length() - suffix.length());
            }
        } else if (host.endsWith(".localhost")) {
            candidate = host.substring(0, host.length() - ".localhost".length());
        }

        if (candidate == null || candidate.contains(".")) return Optional.empty();
        if (!VALID_LABEL.matcher(candidate).matches()) return Optional.empty();
        if (RESERVED_SUBDOMAINS.contains(candidate)) return Optional.empty();
        return Optional.of(candidate);
    }

    /** Builds the external base URL for a tenant workspace when a base domain is configured. */
    public String resolveTenantBaseUrl(String slug, HttpServletRequest request, String fallbackUrl) {
        if (!baseDomain.isEmpty() && slug != null && !slug.isBlank()) {
            String scheme = "https";
            if (request != null) {
                String proto = request.getHeader("X-Forwarded-Proto");
                if (proto != null && !proto.isBlank()) {
                    scheme = proto.split(",")[0].trim().toLowerCase(Locale.ROOT);
                } else if (request.getScheme() != null && !request.getScheme().isBlank()) {
                    scheme = request.getScheme().toLowerCase(Locale.ROOT);
                }
            }
            return scheme + "://" + slug.toLowerCase(Locale.ROOT) + "." + baseDomain;
        }
        return fallbackUrl;
    }

    private static String normalizeHost(String raw) {
        if (raw == null) return "";
        String cleaned = raw.trim().toLowerCase(Locale.ROOT);
        int colon = cleaned.indexOf(':');
        if (colon >= 0) cleaned = cleaned.substring(0, colon);
        while (cleaned.endsWith(".")) {
            cleaned = cleaned.substring(0, cleaned.length() - 1);
        }
        return cleaned;
    }
}
