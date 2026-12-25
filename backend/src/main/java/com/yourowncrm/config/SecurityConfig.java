package com.yourowncrm.config;

import com.yourowncrm.security.JwtAuthenticationFilter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    @Autowired
    private JwtAuthenticationFilter jwtFilter;

    /**
     * Reads allowed origins from application.yml (app.cors.allowed-origins).
     * In local dev this is "http://localhost:4200".
     * In production set it to "https://yourdomain.com" in your application.yml.
     * Supports comma-separated multiple origins:
     * app.cors.allowed-origins: https://yourdomain.com,https://www.yourdomain.com
     */
    @Value("${app.cors.allowed-origins:http://localhost:4200}")
    private String allowedOrigins;

    @Value("${app.cors.allowed-origin-patterns:}")
    private String allowedOriginPatterns;

    @Value("${app.domain.base-domain:}")
    private String baseDomain;

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
                .cors(c -> c.configurationSource(corsSource()))
                .csrf(c -> c.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a
                        // ── Genuinely public — no JWT ever needed ─────────────────────
                        .requestMatchers("/api/auth/login").permitAll()
                        .requestMatchers("/api/auth/refresh").permitAll()
                        .requestMatchers("/api/tenancy-admin/auth/login").permitAll()
                        .requestMatchers("/api/tenancy-admin/auth/logout").permitAll()
                        .requestMatchers("/api/public/tenant-context", "/api/public/practice-name").permitAll()
                        .requestMatchers("/api/billing/webhook").permitAll() // verified by gateway signature
                        .requestMatchers("/api/stripe/webhook/**").permitAll() // verified by tenant-specific Stripe
                                                                               // webhook signature
                        .requestMatchers("/api/stripe/connect/webhook").permitAll() // legacy Connect endpoint
                        .requestMatchers("/actuator/health").permitAll()
                        // ── Everything else — including /api/auth/me — requires JWT ───
                        .anyRequest().authenticated())
                .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public CorsConfigurationSource corsSource() {
        CorsConfiguration cfg = new CorsConfiguration();

        // Parse comma-separated origins/patterns from config — NO bare wildcard "*" in
        // production
        java.util.LinkedHashSet<String> patterns = new java.util.LinkedHashSet<>();
        Arrays.stream(allowedOrigins.split(","))
                .map(String::trim)
                .filter(s -> !s.isBlank() && !"*".equals(s))
                .forEach(patterns::add);
        Arrays.stream(allowedOriginPatterns.split(","))
                .map(String::trim)
                .filter(s -> !s.isBlank() && !"*".equals(s))
                .forEach(patterns::add);
        if (baseDomain != null && !baseDomain.isBlank()) {
            String cleanDomain = baseDomain.trim().toLowerCase(java.util.Locale.ROOT);
            patterns.add("https://" + cleanDomain);
            patterns.add("https://*." + cleanDomain);
        }

        cfg.setAllowedOriginPatterns(List.copyOf(patterns));
        cfg.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        cfg.setAllowedHeaders(List.of("*"));
        cfg.setAllowCredentials(true);
        cfg.setMaxAge(3600L); // cache preflight for 1 hour

        UrlBasedCorsConfigurationSource src = new UrlBasedCorsConfigurationSource();
        src.registerCorsConfiguration("/**", cfg);
        return src;
    }
}
