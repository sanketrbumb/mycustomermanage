package com.yourowncrm.service.impl;

import com.yourowncrm.model.TenantSmsSetting;
import com.yourowncrm.repository.TenantSmsSettingRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TenantSmsSettingsServiceTest {
    @Mock
    private TenantSmsSettingRepository repository;

    @Test
    void enablesTenantWithoutTenantSpecificSenderNumber() {
        UUID tenantId = UUID.randomUUID();
        TenantSmsSetting setting = new TenantSmsSetting();
        setting.setTenantId(tenantId);
        setting.setSmsEnabled(true);
        setting.setMonthlySmsLimit(500);
        // senderNumber intentionally remains empty: all tenants use the platform number.

        when(repository.upsertSmsEnabled(tenantId, true)).thenReturn(1);
        when(repository.findById(tenantId)).thenReturn(Optional.of(setting));

        TenantSmsSettingsService service = new TenantSmsSettingsService(repository);

        assertTrue(service.setEnabled(tenantId, true));
        verify(repository).upsertSmsEnabled(tenantId, true);
    }
}
