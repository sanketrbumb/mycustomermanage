package com.yourowncrm.controller;

import com.yourowncrm.model.Tenant;
import com.yourowncrm.repository.TenantRepository;
import com.yourowncrm.security.TenantSubdomainResolver;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.Optional;

@RestController
@RequestMapping("/api/public")
public class PublicController {

    private final TenantRepository      tenantRepo;
    private final TenantSubdomainResolver subdomainResolver;

    public PublicController(TenantRepository tenantRepo) {
        this(tenantRepo, new TenantSubdomainResolver(""));
    }

    @Autowired
    public PublicController(TenantRepository tenantRepo,
                            TenantSubdomainResolver subdomainResolver) {
        this.tenantRepo        = tenantRepo;
        this.subdomainResolver = subdomainResolver;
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

    /** Converts any user input into a safe org slug */
    private String normaliseSlug(String input) {
        if (input == null) return "";
        return input.toLowerCase().trim()
                .replaceAll("[^a-z0-9-]", "-")
                .replaceAll("-{2,}", "-")
                .replaceAll("^-+|-+$", "");
    }
}