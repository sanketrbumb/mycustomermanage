package com.yourowncrm.service.impl;

import com.yourowncrm.model.TenantEmailSetting;
import com.yourowncrm.repository.TenantEmailSettingRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class TenantEmailSettingsService {
    private final TenantEmailSettingRepository repository;

    public TenantEmailSettingsService(TenantEmailSettingRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public boolean isEnabled(UUID tenantId) {
        return tenantId != null
                && repository.findById(tenantId)
                             .map(TenantEmailSetting::isEmailEnabled)
                             .orElse(false);
    }

    @Transactional
    public boolean setEnabled(UUID tenantId, boolean enabled) {
        if (tenantId == null) {
            throw new IllegalArgumentException("A tenant is required to update email settings");
        }

        int affected = repository.upsertEmailEnabled(tenantId, enabled);
        if (affected != 1) {
            throw new IllegalStateException("Email notification setting was not persisted");
        }

        // Read back the committed value so the API response reflects the DB.
        return repository.findById(tenantId)
                .map(TenantEmailSetting::isEmailEnabled)
                .orElseThrow(() -> new IllegalStateException(
                        "Email notification setting could not be read after saving"));
    }
}
