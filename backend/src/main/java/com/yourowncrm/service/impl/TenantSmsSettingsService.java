package com.yourowncrm.service.impl;

import com.yourowncrm.model.TenantSmsSetting;
import com.yourowncrm.repository.TenantSmsSettingRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class TenantSmsSettingsService {
    private final TenantSmsSettingRepository repository;

    public TenantSmsSettingsService(TenantSmsSettingRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public boolean isEnabled(UUID tenantId) {
        return tenantId != null && repository.findById(tenantId)
                .map(TenantSmsSetting::isSmsEnabled).orElse(false);
    }

    @Transactional
    public boolean setEnabled(UUID tenantId, boolean enabled) {
        if (tenantId == null) throw new IllegalArgumentException("Tenant is required");

        // SMS sender credentials and the sending number are platform-wide. A tenant
        // only controls its own opt-in; it must not need a tenant-specific sender number.
        int affected = repository.upsertSmsEnabled(tenantId, enabled);
        if (affected != 1) {
            throw new IllegalStateException("SMS notification setting was not persisted");
        }
        return repository.findById(tenantId)
                .map(TenantSmsSetting::isSmsEnabled)
                .orElseThrow(() -> new IllegalStateException(
                        "SMS notification setting could not be read after saving"));
    }

    @Transactional(readOnly = true)
    public TenantSmsSetting get(UUID tenantId) {
        if (tenantId == null) throw new IllegalArgumentException("Tenant is required");
        return repository.findById(tenantId).orElseGet(() -> {
            TenantSmsSetting empty = new TenantSmsSetting();
            empty.setTenantId(tenantId);
            empty.setSmsEnabled(false);
            empty.setMonthlySmsLimit(500);
            return empty;
        });
    }
}
