package com.yourowncrm.service.impl;

import com.yourowncrm.model.TenantSmsSetting;
import com.yourowncrm.repository.TenantSmsSettingRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.UUID;

@Service
public class TenantSmsSettingsService {
    private final TenantSmsSettingRepository repository;
    public TenantSmsSettingsService(TenantSmsSettingRepository repository) { this.repository = repository; }
    @Transactional(readOnly = true)
    public boolean isEnabled(UUID tenantId) {
        return tenantId != null && repository.findById(tenantId).map(TenantSmsSetting::isSmsEnabled).orElse(false);
    }
    @Transactional
    public boolean setEnabled(UUID tenantId, boolean enabled) {
        if (tenantId == null) throw new IllegalArgumentException("Tenant is required");
        TenantSmsSetting setting = repository.findById(tenantId).orElseGet(() -> {
            TenantSmsSetting created = new TenantSmsSetting();
            created.setTenantId(tenantId);
            created.setMonthlySmsLimit(500);
            return created;
        });
        if (enabled && (setting.getSenderNumber() == null || setting.getSenderNumber().isBlank()))
            throw new IllegalStateException("Your business must have an assigned SMS phone number before SMS can be enabled");
        setting.setSmsEnabled(enabled);
        return repository.save(setting).isSmsEnabled();
    }
    @Transactional(readOnly = true)
    public TenantSmsSetting get(UUID tenantId) {
        return repository.findById(tenantId).orElseGet(() -> {
            TenantSmsSetting empty = new TenantSmsSetting();
            empty.setTenantId(tenantId);
            empty.setSmsEnabled(false);
            empty.setMonthlySmsLimit(500);
            return empty;
        });
    }
}
