package com.yourowncrm.controller;

import com.yourowncrm.model.Tenant;
import com.yourowncrm.repository.TenantRepository;
import com.yourowncrm.security.JwtTokenProvider;
import com.yourowncrm.service.impl.TenantFeatureService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/settings")
public class SettingsController {

    private final TenantRepository tenantRepo;
    private final JwtTokenProvider jwtProvider;
    private final TenantFeatureService featureService;

    @Autowired
    public SettingsController(TenantRepository tenantRepo, JwtTokenProvider jwtProvider,
            TenantFeatureService featureService) {
        this.tenantRepo = tenantRepo;
        this.jwtProvider = jwtProvider;
        this.featureService = featureService;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('SETTINGS_VIEW')")
    public Map<String, Object> getSettings(@RequestHeader("Authorization") String token) {
        UUID tenantId = jwtProvider.getTenantId(token.substring(7));
        Tenant tenant = tenantRepo.findById(tenantId)
                .orElseThrow(() -> new RuntimeException("Tenant not found"));

        java.util.Map<String, Object> out = new java.util.HashMap<>();
        out.put("practiceName", tenant.getName());
        out.put("minPasswordLength", tenant.getMinPasswordLength());
        out.put("maxFailedLogins", tenant.getMaxFailedLogins());
        out.put("idleTimeoutMinutes", tenant.getIdleTimeoutMinutes());
        return out;
    }

    @PutMapping
    @PreAuthorize("hasAuthority('SETTINGS_EDIT')")
    public Map<String, Object> updateSettings(
            @RequestHeader("Authorization") String token,
            @RequestBody Map<String, Object> req) {
        UUID tenantId = jwtProvider.getTenantId(token.substring(7));
        Tenant tenant = tenantRepo.findById(tenantId)
                .orElseThrow(() -> new RuntimeException("Tenant not found"));

        if (req.containsKey("practiceName")) {
            tenant.setName((String) req.get("practiceName"));
        }
        if (req.containsKey("minPasswordLength")) {
            tenant.setMinPasswordLength(((Number) req.get("minPasswordLength")).intValue());
        }
        if (req.containsKey("maxFailedLogins")) {
            tenant.setMaxFailedLogins(((Number) req.get("maxFailedLogins")).intValue());
        }
        if (req.containsKey("idleTimeoutMinutes")) {
            Object value = req.get("idleTimeoutMinutes");
            if (!(value instanceof Number)) {
                throw new IllegalArgumentException("idleTimeoutMinutes must be a number");
            }
            int minutes = ((Number) value).intValue();
            if (minutes < 1 || minutes > 1440) {
                throw new IllegalArgumentException("Idle timeout must be between 1 and 1440 minutes");
            }
            tenant.setIdleTimeoutMinutes(minutes);
        }

        tenantRepo.save(tenant);

        java.util.Map<String, Object> out = new java.util.HashMap<>();
        out.put("practiceName", tenant.getName());
        out.put("minPasswordLength", tenant.getMinPasswordLength());
        out.put("maxFailedLogins", tenant.getMaxFailedLogins());
        out.put("idleTimeoutMinutes", tenant.getIdleTimeoutMinutes());
        return out;
    }

    @GetMapping("/features")
    @PreAuthorize("hasAnyAuthority('SETTINGS_VIEW','BILLING_VIEW','PAYMENT_COLLECT','PAYMENT_COLLECT_OWN','APPOINTMENT_VIEW_ANY','APPOINTMENT_VIEW_OWN','REPORT_VIEW')")
    public Map<String, Object> getFeatures(@RequestHeader("Authorization") String token) {
        UUID tenantId = jwtProvider.getTenantId(token.substring(7));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("features", featureService.getFeatureMap(tenantId));
        out.put("items", featureService.listFeatures(tenantId));
        out.putAll(featureService.getTipChargeCodeConfig(tenantId));
        return out;
    }

    @PutMapping("/features/{featureKey}")
    @PreAuthorize("hasAuthority('SETTINGS_EDIT')")
    public Map<String, Object> updateFeature(
            @RequestHeader("Authorization") String token,
            @PathVariable String featureKey,
            @RequestBody Map<String, Object> req) {
        UUID tenantId = jwtProvider.getTenantId(token.substring(7));
        Long userId = jwtProvider.getUserId(token.substring(7));
        boolean enabled = Boolean.TRUE.equals(req != null ? req.get("enabled") : null);
        Map<String, Object> updated = featureService.setEnabled(tenantId, userId, featureKey, enabled);
        if ("ADD_TIPS".equalsIgnoreCase(featureKey) && req != null && req.containsKey("tipChargeCodeId")) {
            Object rawId = req.get("tipChargeCodeId");
            Long tipChargeCodeId = rawId instanceof Number ? ((Number) rawId).longValue() : null;
            featureService.setTipChargeCode(tenantId, userId, tipChargeCodeId);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("feature", updated);
        out.put("features", featureService.getFeatureMap(tenantId));
        out.put("items", featureService.listFeatures(tenantId));
        out.putAll(featureService.getTipChargeCodeConfig(tenantId));
        return out;
    }
}
