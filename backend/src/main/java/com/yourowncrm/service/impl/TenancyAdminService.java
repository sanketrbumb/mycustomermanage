package com.yourowncrm.service.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yourowncrm.config.RoleSeeder;
import com.yourowncrm.exception.BusinessException;
import com.yourowncrm.exception.ResourceNotFoundException;
import com.yourowncrm.model.*;
import com.yourowncrm.model.enums.UserRole;
import com.yourowncrm.repository.*;
import com.yourowncrm.security.TenantSubdomainResolver;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
public class TenancyAdminService {

    private static final Logger AUDIT = LoggerFactory.getLogger("AUDIT");
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private final TenantRepository tenantRepo;
    private final UserRepository userRepo;
    private final RoleSeeder roleSeeder;
    private final PasswordEncoder passwordEncoder;
    private final TenantSubdomainResolver subdomainResolver;
    private final TenancyCustomerProfileRepository profileRepo;
    private final TenantFeatureService featureService;
    private final ChargeCodeRepository chargeCodeRepo;
    private final TenantSmsSettingRepository smsSettingRepo;
    private final VisitNoteTypeRepository visitNoteTypeRepo;
    private final CredentialEncryptionService encryptionService;
    private final ObjectMapper objectMapper;

    public TenancyAdminService(
            TenantRepository tenantRepo,
            UserRepository userRepo,
            RoleSeeder roleSeeder,
            PasswordEncoder passwordEncoder,
            TenantSubdomainResolver subdomainResolver,
            TenancyCustomerProfileRepository profileRepo,
            TenantFeatureService featureService,
            ChargeCodeRepository chargeCodeRepo,
            TenantSmsSettingRepository smsSettingRepo,
            VisitNoteTypeRepository visitNoteTypeRepo,
            CredentialEncryptionService encryptionService,
            ObjectMapper objectMapper) {
        this.tenantRepo = tenantRepo;
        this.userRepo = userRepo;
        this.roleSeeder = roleSeeder;
        this.passwordEncoder = passwordEncoder;
        this.subdomainResolver = subdomainResolver;
        this.profileRepo = profileRepo;
        this.featureService = featureService;
        this.chargeCodeRepo = chargeCodeRepo;
        this.smsSettingRepo = smsSettingRepo;
        this.visitNoteTypeRepo = visitNoteTypeRepo;
        this.encryptionService = encryptionService;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listTenants() {
        List<Tenant> tenants = tenantRepo.findAll(Sort.by(Sort.Direction.DESC, "createdAt"));
        Map<UUID, TenancyCustomerProfile> profilesByTenant = new HashMap<>();
        for (TenancyCustomerProfile p : profileRepo.findAll()) {
            profilesByTenant.put(p.getTenantId(), p);
        }
        Map<UUID, TenantSmsSetting> smsByTenant = new HashMap<>();
        for (TenantSmsSetting s : smsSettingRepo.findAll()) {
            smsByTenant.put(s.getTenantId(), s);
        }
        Map<String, String> noteTypeNames = visitNoteTypeNameMap();

        List<Map<String, Object>> out = new ArrayList<>();
        for (Tenant t : tenants) {
            Map<String, Object> profileData = decryptProfileDetails(profilesByTenant.get(t.getId()));
            TenantSmsSetting sms = smsByTenant.get(t.getId());
            Map<String, Boolean> features = featureService.getFeatureMap(t.getId());

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", t.getId().toString());
            row.put("name", t.getName());
            row.put("slug", t.getSlug());
            row.put("active", t.isActive());
            row.put("subscriptionStatus", t.getSubscriptionStatus());
            row.put("planId", t.getPlanId());
            row.put("visitNoteType", t.getVisitNoteType());
            row.put("visitNoteTypeName", noteTypeNames.getOrDefault(t.getVisitNoteType(), t.getVisitNoteType()));
            row.put("addTipsEnabled", Boolean.TRUE.equals(features.get("ADD_TIPS")));
            row.put("membershipEnabled", Boolean.TRUE.equals(features.get("ENABLE_MEMBERSHIP")));
            row.put("insurancesEnabled", Boolean.TRUE.equals(features.get("ENABLE_INSURANCES")));
            row.put("smsEnabled", sms != null && sms.isSmsEnabled());
            row.put("contactName", profileData.getOrDefault("contactName", ""));
            row.put("contactEmail", profileData.getOrDefault("contactEmail", ""));
            row.put("contactPhone", profileData.getOrDefault("contactPhone", ""));
            row.put("createdAt", t.getCreatedAt());
            out.add(row);
        }
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> checkSlug(String slug) {
        String normalised = normaliseSlug(slug);
        boolean available = normalised.length() >= 3
                && !subdomainResolver.isReservedSlug(normalised)
                && !tenantRepo.existsBySlug(normalised);
        return Map.of("slug", normalised, "available", available);
    }

    @Transactional
    public Map<String, Object> createTenant(Long adminId, CreateTenantPayload req, HttpServletRequest request) {
        String slug = normaliseSlug(req.orgSlug);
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
        if (userRepo.existsByUsernameIgnoreCase(req.username.trim())) {
            throw new BusinessException(
                    "Username '" + req.username.trim() + "' is already in use. Please choose another.");
        }

        Tenant tenant = new Tenant();
        tenant.setId(UUID.randomUUID());
        tenant.setName(req.orgName.trim());
        tenant.setSlug(slug);
        tenant.setTimezone("America/New_York");
        tenant.setCurrencyCode("USD");
        tenant.setActive(true);
        tenant.setVisitNoteType("SOAP");
        tenant = tenantRepo.save(tenant);
        roleSeeder.seedDefaultRolesFor(tenant.getId());

        User admin = new User();
        admin.setTenantId(tenant.getId());
        admin.setUsername(req.username.toLowerCase().trim());
        admin.setFirstName(req.firstName.trim());
        admin.setLastName(req.lastName.trim());
        admin.setEmail(req.email.toLowerCase().trim());
        admin.setPhone(req.phone != null ? req.phone.trim() : null);
        admin.setPasswordHash(passwordEncoder.encode(req.password));
        admin.setRole(UserRole.SUPER_ADMIN);
        admin.setRoleName(UserRole.SUPER_ADMIN.name());
        admin.setActive(true);
        admin.setCanBookAppts(true);
        userRepo.save(admin);

        Map<String, Object> initialDetails = new LinkedHashMap<>();
        initialDetails.put("contactName", (req.firstName.trim() + " " + req.lastName.trim()).trim());
        initialDetails.put("contactEmail", req.email.toLowerCase().trim());
        initialDetails.put("contactPhone", req.phone != null ? req.phone.trim() : "");
        saveEncryptedProfile(tenant.getId(), adminId, initialDetails);

        AUDIT.info("TENANCY_ADMIN_CREATE_TENANT adminId={} org=\"{}\" slug=\"{}\" tenantId={}",
                adminId, tenant.getName(), slug, tenant.getId());

        String workspaceUrl = subdomainResolver.resolveTenantBaseUrl(slug, request, "");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("tenantId", tenant.getId().toString());
        out.put("orgName", tenant.getName());
        out.put("slug", slug);
        out.put("workspaceUrl", workspaceUrl);
        out.put("username", admin.getUsername());
        out.put("message", "Tenant created successfully.");
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getTenantDetail(UUID tenantId) {
        Tenant t = tenantRepo.findById(tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Tenant", tenantId));
        Map<String, Object> profileData = decryptProfileDetails(profileRepo.findById(tenantId).orElse(null));
        TenantSmsSetting sms = smsSettingRepo.findById(tenantId).orElse(null);

        Map<String, Object> tenantMap = new LinkedHashMap<>();
        tenantMap.put("id", t.getId().toString());
        tenantMap.put("name", t.getName());
        tenantMap.put("slug", t.getSlug());
        tenantMap.put("timezone", t.getTimezone());
        tenantMap.put("currencyCode", t.getCurrencyCode());
        tenantMap.put("active", t.isActive());
        tenantMap.put("subscriptionStatus", t.getSubscriptionStatus());
        tenantMap.put("planId", t.getPlanId());
        tenantMap.put("visitNoteType", t.getVisitNoteType());
        tenantMap.put("createdAt", t.getCreatedAt());

        Map<String, Object> smsMap = new LinkedHashMap<>();
        smsMap.put("smsEnabled", sms != null && sms.isSmsEnabled());
        smsMap.put("senderNumber", sms != null && sms.getSenderNumber() != null ? sms.getSenderNumber() : "");
        smsMap.put("monthlySmsLimit", sms != null ? sms.getMonthlySmsLimit() : 500);
        smsMap.put("apiKeyConfigured", sms != null && sms.getApiKeyCiphertext() != null && sms.getApiKeyCiphertext().length > 0);

        List<Map<String, Object>> chargeCodes = chargeCodeRepo.findByTenantIdAndActiveTrueOrderByCodeAsc(tenantId)
                .stream()
                .map(cc -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", cc.getId());
                    m.put("code", cc.getCode());
                    m.put("description", cc.getDescription());
                    return m;
                })
                .toList();

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("tenant", tenantMap);
        out.put("customerDetails", profileData);
        out.put("features", featureService.getFeatureMap(tenantId));
        out.put("featureItems", featureService.listFeatures(tenantId));
        out.putAll(featureService.getTipChargeCodeConfig(tenantId));
        out.put("chargeCodes", chargeCodes);
        out.put("smsSettings", smsMap);
        out.put("visitNoteTypes", listVisitNoteTypes());
        return out;
    }

    @Transactional
    public Map<String, Object> updateTenantProfile(UUID tenantId, Long adminId, TenantProfilePayload req) {
        Tenant t = tenantRepo.findById(tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Tenant", tenantId));
        if (req.name == null || req.name.trim().length() < 2) {
            throw new BusinessException("Business / Practice Name must be at least 2 characters.");
        }
        t.setName(req.name.trim());
        t.setActive(req.active);
        if (req.timezone != null && !req.timezone.isBlank()) {
            t.setTimezone(req.timezone.trim());
        }
        if (req.currencyCode != null && req.currencyCode.trim().length() == 3) {
            t.setCurrencyCode(req.currencyCode.trim().toUpperCase(Locale.ROOT));
        }
        if (req.subscriptionStatus != null && !req.subscriptionStatus.isBlank()) {
            t.setSubscriptionStatus(req.subscriptionStatus.trim().toUpperCase(Locale.ROOT));
        }
        t.setPlanId(req.planId != null && !req.planId.isBlank() ? req.planId.trim() : null);
        tenantRepo.save(t);

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("contactName", clean(req.contactName));
        details.put("contactEmail", clean(req.contactEmail));
        details.put("contactPhone", clean(req.contactPhone));
        details.put("businessAddress", clean(req.businessAddress));
        details.put("city", clean(req.city));
        details.put("state", clean(req.state));
        details.put("zip", clean(req.zip));
        details.put("notes", clean(req.notes));
        saveEncryptedProfile(tenantId, adminId, details);

        AUDIT.info("TENANCY_ADMIN_UPDATE_TENANT_PROFILE adminId={} tenantId={} active={}", adminId, tenantId, req.active);
        return getTenantDetail(tenantId);
    }

    @Transactional
    public Map<String, Object> updateTenantFeatures(UUID tenantId, Long adminId, Map<String, Object> req) {
        tenantRepo.findById(tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Tenant", tenantId));
        String featureKey = req != null && req.get("featureKey") != null ? String.valueOf(req.get("featureKey")) : "ADD_TIPS";
        boolean enabled = Boolean.TRUE.equals(req != null ? req.get("enabled") : null);
        featureService.setEnabled(tenantId, null, featureKey, enabled);
        if ("ADD_TIPS".equalsIgnoreCase(featureKey) && req != null && req.containsKey("tipChargeCodeId")) {
            Object rawId = req.get("tipChargeCodeId");
            Long tipChargeCodeId = rawId instanceof Number ? ((Number) rawId).longValue() : null;
            featureService.setTipChargeCode(tenantId, null, tipChargeCodeId);
        }
        AUDIT.info("TENANCY_ADMIN_UPDATE_FEATURE adminId={} tenantId={} featureKey={} enabled={}",
                adminId, tenantId, featureKey, enabled);
        return getTenantDetail(tenantId);
    }

    @Transactional
    public Map<String, Object> updateTenantSmsSettings(UUID tenantId, Long adminId, SmsSettingsPayload req) {
        tenantRepo.findById(tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Tenant", tenantId));
        TenantSmsSetting setting = smsSettingRepo.findById(tenantId).orElseGet(() -> {
            TenantSmsSetting s = new TenantSmsSetting();
            s.setTenantId(tenantId);
            s.setMonthlySmsLimit(500);
            return s;
        });

        String sender = clean(req.senderNumber);
        if (!sender.isEmpty() && !sender.matches("^\\+[1-9]\\d{7,14}$")) {
            throw new BusinessException("Phone number must be in E.164 format (for example, +14155550123).");
        }
        int limit = req.monthlySmsLimit != null && req.monthlySmsLimit > 0 ? req.monthlySmsLimit : 500;
        setting.setSmsEnabled(req.smsEnabled);
        setting.setSenderNumber(sender.isEmpty() ? null : sender);
        setting.setMonthlySmsLimit(limit);

        if (req.clearApiKey) {
            setting.setApiKeyCiphertext(null);
            setting.setKmsKeyName(null);
        } else if (req.apiKey != null && !req.apiKey.trim().isEmpty()) {
            var encrypted = encryptionService.encrypt(req.apiKey.trim());
            setting.setApiKeyCiphertext(encrypted.ciphertext());
            setting.setKmsKeyName(encrypted.keyName());
        }
        smsSettingRepo.save(setting);

        AUDIT.info("TENANCY_ADMIN_UPDATE_SMS adminId={} tenantId={} smsEnabled={} hasPhone={} hasApiKey={}",
                adminId, tenantId, setting.isSmsEnabled(), setting.getSenderNumber() != null,
                setting.getApiKeyCiphertext() != null && setting.getApiKeyCiphertext().length > 0);
        return getTenantDetail(tenantId);
    }

    @Transactional
    public Map<String, Object> updateTenantVisitNoteType(UUID tenantId, Long adminId, String code) {
        Tenant t = tenantRepo.findById(tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Tenant", tenantId));
        String cleanCode = code == null ? "" : code.trim().toUpperCase(Locale.ROOT);
        VisitNoteType noteType = visitNoteTypeRepo.findById(cleanCode)
                .orElseThrow(() -> new BusinessException("Unknown Visit Note Type: " + code));
        if (!noteType.isActive()) {
            throw new BusinessException("Selected Visit Note Type is inactive: " + noteType.getName());
        }
        t.setVisitNoteType(noteType.getCode());
        tenantRepo.save(t);
        AUDIT.info("TENANCY_ADMIN_UPDATE_VISIT_NOTE_TYPE adminId={} tenantId={} visitNoteType={}",
                adminId, tenantId, noteType.getCode());
        return getTenantDetail(tenantId);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listVisitNoteTypes() {
        return visitNoteTypeRepo.findAllByOrderBySortOrderAscNameAsc().stream()
                .map(v -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("code", v.getCode());
                    m.put("name", v.getName());
                    m.put("description", v.getDescription());
                    m.put("isDefault", v.isDefault());
                    m.put("active", v.isActive());
                    return m;
                })
                .toList();
    }

    @Transactional
    public List<Map<String, Object>> createVisitNoteType(Long adminId, VisitNoteTypePayload req) {
        String code = req.code == null ? "" : req.code.trim().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9_]", "_");
        if (code.length() < 2 || code.length() > 64) {
            throw new BusinessException("Visit note type code must be 2 to 64 characters.");
        }
        if (visitNoteTypeRepo.existsById(code)) {
            throw new BusinessException("Visit note type code already exists: " + code);
        }
        VisitNoteType v = new VisitNoteType();
        v.setCode(code);
        v.setName(req.name.trim());
        v.setDescription(clean(req.description));
        v.setDefault(false);
        v.setActive(true);
        v.setSortOrder((int) (visitNoteTypeRepo.count() + 10));
        visitNoteTypeRepo.save(v);
        AUDIT.info("TENANCY_ADMIN_CREATE_VISIT_NOTE_TYPE adminId={} code={}", adminId, code);
        return listVisitNoteTypes();
    }

    private void saveEncryptedProfile(UUID tenantId, Long adminId, Map<String, Object> details) {
        try {
            String json = objectMapper.writeValueAsString(details);
            var encrypted = encryptionService.encrypt(json);
            TenancyCustomerProfile profile = profileRepo.findById(tenantId).orElseGet(TenancyCustomerProfile::new);
            profile.setTenantId(tenantId);
            profile.setDetailsCiphertext(encrypted.ciphertext());
            profile.setKmsKeyName(encrypted.keyName());
            profile.setUpdatedByAdminId(adminId);
            profileRepo.save(profile);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to encrypt tenant customer details", e);
        }
    }

    private Map<String, Object> decryptProfileDetails(TenancyCustomerProfile profile) {
        Map<String, Object> defaults = new LinkedHashMap<>();
        defaults.put("contactName", "");
        defaults.put("contactEmail", "");
        defaults.put("contactPhone", "");
        defaults.put("businessAddress", "");
        defaults.put("city", "");
        defaults.put("state", "");
        defaults.put("zip", "");
        defaults.put("notes", "");
        if (profile == null || profile.getDetailsCiphertext() == null || profile.getDetailsCiphertext().length == 0) {
            return defaults;
        }
        try {
            String json = encryptionService.decrypt(profile.getDetailsCiphertext(), profile.getKmsKeyName());
            Map<String, Object> parsed = objectMapper.readValue(json, MAP_TYPE);
            defaults.putAll(parsed);
            return defaults;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to decrypt tenant customer details", e);
        }
    }

    private Map<String, String> visitNoteTypeNameMap() {
        Map<String, String> map = new HashMap<>();
        for (VisitNoteType v : visitNoteTypeRepo.findAll()) {
            map.put(v.getCode(), v.getName());
        }
        return map;
    }

    private String normaliseSlug(String input) {
        if (input == null) return "";
        return input.toLowerCase(Locale.ROOT).trim()
                .replaceAll("[^a-z0-9-]", "-")
                .replaceAll("-{2,}", "-")
                .replaceAll("^-+|-+$", "");
    }

    private String clean(String v) {
        return v == null ? "" : v.trim();
    }

    public static class CreateTenantPayload {
        public String orgName;
        public String orgSlug;
        public String firstName;
        public String lastName;
        public String email;
        public String phone;
        public String username;
        public String password;
    }

    public static class TenantProfilePayload {
        public String name;
        public boolean active = true;
        public String timezone;
        public String currencyCode;
        public String subscriptionStatus;
        public String planId;
        public String contactName;
        public String contactEmail;
        public String contactPhone;
        public String businessAddress;
        public String city;
        public String state;
        public String zip;
        public String notes;
    }

    public static class SmsSettingsPayload {
        public boolean smsEnabled;
        public String senderNumber;
        public String apiKey;
        public boolean clearApiKey;
        public Integer monthlySmsLimit;
    }

    public static class VisitNoteTypePayload {
        public String code;
        public String name;
        public String description;
    }
}
