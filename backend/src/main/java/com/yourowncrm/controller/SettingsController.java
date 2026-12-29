package com.yourowncrm.controller;

import com.yourowncrm.exception.BusinessException;
import com.yourowncrm.model.Tenant;
import com.yourowncrm.model.VisitNoteType;
import com.yourowncrm.repository.TenantRepository;
import com.yourowncrm.repository.VisitNoteTypeRepository;
import com.yourowncrm.security.JwtTokenProvider;
import com.yourowncrm.service.impl.TenantFeatureService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/settings")
public class SettingsController {

    private final TenantRepository tenantRepo;
    private final JwtTokenProvider jwtProvider;
    private final TenantFeatureService featureService;
    private final VisitNoteTypeRepository visitNoteTypeRepo;

    public SettingsController(TenantRepository tenantRepo, JwtTokenProvider jwtProvider,
            TenantFeatureService featureService) {
        this(tenantRepo, jwtProvider, featureService, null);
    }

    @Autowired
    public SettingsController(TenantRepository tenantRepo, JwtTokenProvider jwtProvider,
            TenantFeatureService featureService, VisitNoteTypeRepository visitNoteTypeRepo) {
        this.tenantRepo = tenantRepo;
        this.jwtProvider = jwtProvider;
        this.featureService = featureService;
        this.visitNoteTypeRepo = visitNoteTypeRepo;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('SETTINGS_VIEW')")
    public Map<String, Object> getSettings(@RequestHeader("Authorization") String token) {
        UUID tenantId = jwtProvider.getTenantId(token.substring(7));
        Tenant tenant = tenantRepo.findById(tenantId)
                .orElseThrow(() -> new RuntimeException("Tenant not found"));

        java.util.Map<String, Object> out = new java.util.HashMap<>();
        out.put("practiceName", tenant.getName());
        out.put("practiceLogo", tenant.getLogoUrl());
        out.put("minPasswordLength", tenant.getMinPasswordLength());
        out.put("maxFailedLogins", tenant.getMaxFailedLogins());
        out.put("idleTimeoutMinutes", tenant.getIdleTimeoutMinutes());
        return out;
    }

    private static final int MAX_LOGO_DATA_URL_CHARS = 300_000;
    private static final java.util.regex.Pattern SAFE_IMAGE_DATA_URL =
            java.util.regex.Pattern.compile("^data:image/(png|jpeg|jpg|webp|gif);base64,([A-Za-z0-9+/=]+)$");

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
        if (req.containsKey("practiceLogo")) {
            Object rawLogo = req.get("practiceLogo");
            if (rawLogo == null || String.valueOf(rawLogo).isBlank()) {
                tenant.setLogoUrl(null);
            } else {
                String logoData = String.valueOf(rawLogo).trim();
                var matcher = SAFE_IMAGE_DATA_URL.matcher(logoData);
                if (!matcher.matches()) {
                    throw new BusinessException(
                            "Practice logo must be a valid PNG, JPEG, WebP, or GIF image.");
                }
                if (logoData.length() > MAX_LOGO_DATA_URL_CHARS) {
                    throw new BusinessException(
                            "Practice logo image is too large for header display. Please upload a smaller logo.");
                }
                String declaredSubtype = matcher.group(1).toLowerCase(java.util.Locale.ROOT);
                byte[] decoded;
                try {
                    decoded = java.util.Base64.getDecoder().decode(matcher.group(2));
                } catch (IllegalArgumentException ex) {
                    throw new BusinessException("Practice logo contains invalid image encoding.");
                }
                if (!matchesImageMagicBytes(declaredSubtype, decoded)) {
                    throw new BusinessException(
                            "Invalid practice logo file content. Only genuine PNG, JPEG, WebP, or GIF images are allowed.");
                }
                tenant.setLogoUrl(logoData);
            }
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
        out.put("practiceLogo", tenant.getLogoUrl());
        out.put("minPasswordLength", tenant.getMinPasswordLength());
        out.put("maxFailedLogins", tenant.getMaxFailedLogins());
        out.put("idleTimeoutMinutes", tenant.getIdleTimeoutMinutes());
        return out;
    }

    private static boolean matchesImageMagicBytes(String subtype, byte[] bytes) {
        if (bytes == null || bytes.length < 4) return false;
        switch (subtype) {
            case "png":
                return bytes.length >= 8
                        && (bytes[0] & 0xFF) == 0x89
                        && bytes[1] == 0x50
                        && bytes[2] == 0x4E
                        && bytes[3] == 0x47
                        && bytes[4] == 0x0D
                        && bytes[5] == 0x0A
                        && bytes[6] == 0x1A
                        && bytes[7] == 0x0A;
            case "jpeg":
            case "jpg":
                return (bytes[0] & 0xFF) == 0xFF
                        && (bytes[1] & 0xFF) == 0xD8
                        && (bytes[2] & 0xFF) == 0xFF;
            case "gif":
                return bytes.length >= 6
                        && bytes[0] == 'G' && bytes[1] == 'I' && bytes[2] == 'F'
                        && bytes[3] == '8' && (bytes[4] == '7' || bytes[4] == '9') && bytes[5] == 'a';
            case "webp":
                return bytes.length >= 12
                        && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                        && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P';
            default:
                return false;
        }
    }

    @GetMapping("/features")
    @PreAuthorize("hasAnyAuthority('SETTINGS_VIEW','BILLING_VIEW','PAYMENT_COLLECT','PAYMENT_COLLECT_OWN','APPOINTMENT_VIEW_ANY','APPOINTMENT_VIEW_OWN','REPORT_VIEW','SCHEDULE_VIEW','CUSTOMER_VIEW','CUSTOMER_CREATE','CUSTOMER_EDIT','LIBRARY_VIEW','LIBRARY_MANAGE')")
    public Map<String, Object> getFeatures(@RequestHeader("Authorization") String token) {
        UUID tenantId = jwtProvider.getTenantId(token.substring(7));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("features", featureService.getFeatureMap(tenantId));
        out.put("items", featureService.listFeatures(tenantId));
        out.putAll(featureService.getTipChargeCodeConfig(tenantId));
        String visitNoteType = tenantRepo.findById(tenantId)
                .map(Tenant::getVisitNoteType)
                .filter(v -> v != null && !v.isBlank())
                .orElse("SOAP");
        String visitNoteTypeName = visitNoteTypeRepo != null
                ? visitNoteTypeRepo.findById(visitNoteType).map(VisitNoteType::getName).orElse(visitNoteType)
                : ("SOAP".equals(visitNoteType) ? "SOAP Note" : visitNoteType);
        out.put("visitNoteType", visitNoteType);
        out.put("visitNoteTypeName", visitNoteTypeName);
        return out;
    }

    @PutMapping("/features/{featureKey}")
    @PreAuthorize("hasAuthority('SETTINGS_EDIT')")
    public Map<String, Object> updateFeature(
            @RequestHeader("Authorization") String token,
            @PathVariable String featureKey,
            @RequestBody Map<String, Object> req) {
        if ("ADD_TIPS".equalsIgnoreCase(featureKey)
                || "ENABLE_MEMBERSHIP".equalsIgnoreCase(featureKey)
                || "ENABLE_INSURANCES".equalsIgnoreCase(featureKey)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "This feature is managed in Tenancy Admin and cannot be modified from CRM settings.");
        }
        UUID tenantId = jwtProvider.getTenantId(token.substring(7));
        Long userId = jwtProvider.getUserId(token.substring(7));
        boolean enabled = Boolean.TRUE.equals(req != null ? req.get("enabled") : null);
        Map<String, Object> updated = featureService.setEnabled(tenantId, userId, featureKey, enabled);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("feature", updated);
        out.put("features", featureService.getFeatureMap(tenantId));
        out.put("items", featureService.listFeatures(tenantId));
        out.putAll(featureService.getTipChargeCodeConfig(tenantId));
        return out;
    }
}
