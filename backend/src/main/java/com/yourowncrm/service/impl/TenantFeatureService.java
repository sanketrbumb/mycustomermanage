package com.yourowncrm.service.impl;

import com.yourowncrm.exception.BusinessException;
import com.yourowncrm.exception.ResourceNotFoundException;
import com.yourowncrm.model.ChargeCode;
import com.yourowncrm.model.Tenant;
import com.yourowncrm.model.TenantFeature;
import com.yourowncrm.model.enums.TenantFeatureKey;
import com.yourowncrm.repository.ChargeCodeRepository;
import com.yourowncrm.repository.TenantFeatureRepository;
import com.yourowncrm.repository.TenantRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
public class TenantFeatureService {

    private final TenantFeatureRepository featureRepo;
    private final AuditLogService auditLogService;
    private final TenantRepository tenantRepo;
    private final ChargeCodeRepository chargeCodeRepo;

    public TenantFeatureService(TenantFeatureRepository featureRepo, AuditLogService auditLogService) {
        this(featureRepo, auditLogService, null, null);
    }

    @Autowired
    public TenantFeatureService(
            TenantFeatureRepository featureRepo,
            AuditLogService auditLogService,
            TenantRepository tenantRepo,
            ChargeCodeRepository chargeCodeRepo) {
        this.featureRepo = featureRepo;
        this.auditLogService = auditLogService;
        this.tenantRepo = tenantRepo;
        this.chargeCodeRepo = chargeCodeRepo;
    }

    @Transactional(readOnly = true)
    public boolean isEnabled(UUID tenantId, TenantFeatureKey key) {
        if (tenantId == null || key == null) return false;
        return featureRepo.findByTenantIdAndFeatureKey(tenantId, key.name())
                .map(TenantFeature::isEnabled)
                .orElse(false);
    }

    @Transactional(readOnly = true)
    public void requireEnabled(UUID tenantId, TenantFeatureKey key, String message) {
        if (!isEnabled(tenantId, key)) {
            throw new BusinessException(message);
        }
    }

    @Transactional(readOnly = true)
    public Map<String, Boolean> getFeatureMap(UUID tenantId) {
        Map<String, Boolean> map = new LinkedHashMap<>();
        for (TenantFeatureKey key : TenantFeatureKey.values()) {
            map.put(key.name(), false);
        }
        for (TenantFeature row : featureRepo.findAllByTenantId(tenantId)) {
            if (row.getFeatureKey() != null) {
                map.put(row.getFeatureKey(), row.isEnabled());
            }
        }
        return map;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listFeatures(UUID tenantId) {
        Map<String, Boolean> enabledMap = getFeatureMap(tenantId);
        List<Map<String, Object>> list = new ArrayList<>();
        for (TenantFeatureKey key : TenantFeatureKey.values()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("key", key.name());
            item.put("label", key.getLabel());
            item.put("description", key.getDescription());
            item.put("enabled", Boolean.TRUE.equals(enabledMap.get(key.name())));
            list.add(item);
        }
        return list;
    }

    @Transactional
    public Map<String, Object> setEnabled(UUID tenantId, Long userId, String rawKey, boolean enabled) {
        TenantFeatureKey key = parseKey(rawKey);
        TenantFeature row = featureRepo.findByTenantIdAndFeatureKey(tenantId, key.name()).orElse(null);
        boolean wasEnabled = row != null && row.isEnabled();
        if (row == null) {
            row = new TenantFeature();
            row.setTenantId(tenantId);
            row.setFeatureKey(key.name());
        }
        row.setEnabled(enabled);
        row.setUpdatedBy(userId);
        row = featureRepo.save(row);

        if (wasEnabled != enabled || row.getCreatedAt() == null) {
            auditLogService.record(
                    tenantId,
                    "UPDATED",
                    "TENANT_FEATURE",
                    row.getId(),
                    userId,
                    Map.of("featureKey", key.name(), "enabled", String.valueOf(wasEnabled)),
                    Map.of("featureKey", key.name(), "enabled", String.valueOf(enabled))
            );
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("key", key.name());
        out.put("label", key.getLabel());
        out.put("description", key.getDescription());
        out.put("enabled", row.isEnabled());
        return out;
    }

    @Transactional(readOnly = true)
    public Optional<ChargeCode> resolveTipChargeCode(UUID tenantId) {
        if (tenantId == null || tenantRepo == null || chargeCodeRepo == null) {
            return Optional.empty();
        }
        return tenantRepo.findById(tenantId)
                .map(Tenant::getTipChargeCodeId)
                .flatMap(ccId -> chargeCodeRepo.findByIdAndTenantId(ccId, tenantId));
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getTipChargeCodeConfig(UUID tenantId) {
        Map<String, Object> out = new LinkedHashMap<>();
        ChargeCode cc = resolveTipChargeCode(tenantId).orElse(null);
        out.put("tipChargeCodeId", cc != null ? cc.getId() : null);
        out.put("tipChargeCode", cc != null ? cc.getCode() : null);
        out.put("tipChargeCodeDescription", cc != null ? cc.getDescription() : null);
        return out;
    }

    @Transactional
    public Map<String, Object> setTipChargeCode(UUID tenantId, Long userId, Long chargeCodeId) {
        if (tenantRepo == null || chargeCodeRepo == null) {
            throw new BusinessException("Tip charge code repository is not configured.");
        }
        Tenant tenant = tenantRepo.findById(tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Tenant", tenantId));
        Long previousId = tenant.getTipChargeCodeId();
        ChargeCode nextCc = null;
        if (chargeCodeId != null) {
            nextCc = chargeCodeRepo.findByIdAndTenantId(chargeCodeId, tenantId)
                    .orElseThrow(() -> new ResourceNotFoundException("ChargeCode", chargeCodeId));
        }
        Long nextId = nextCc != null ? nextCc.getId() : null;
        if (!Objects.equals(previousId, nextId)) {
            tenant.setTipChargeCodeId(nextId);
            tenantRepo.save(tenant);
            if (auditLogService != null) {
                auditLogService.record(
                        tenantId,
                        "UPDATED",
                        "TENANT_FEATURE",
                        null,
                        userId,
                        Map.of("tipChargeCodeId", previousId != null ? String.valueOf(previousId) : ""),
                        Map.of(
                                "tipChargeCodeId", nextId != null ? String.valueOf(nextId) : "",
                                "tipChargeCode", nextCc != null ? nextCc.getCode() : "TIP"
                        )
                );
            }
        }
        return getTipChargeCodeConfig(tenantId);
    }

    private TenantFeatureKey parseKey(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            throw new BusinessException("Feature key is required.");
        }
        try {
            return TenantFeatureKey.valueOf(rawKey.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BusinessException("Unknown tenant feature: " + rawKey);
        }
    }
}

