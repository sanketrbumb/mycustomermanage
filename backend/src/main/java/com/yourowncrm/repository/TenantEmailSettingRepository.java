package com.yourowncrm.repository;

import com.yourowncrm.model.TenantEmailSetting;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

public interface TenantEmailSettingRepository extends JpaRepository<TenantEmailSetting, UUID> {

    /**
     * Atomic insert/update avoids the read-then-insert race when a tenant
     * toggles email notifications for the first time from two sessions.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Transactional
    @Query(value = """
            INSERT INTO tenant_email_settings (tenant_id, email_enabled, updated_at)
            VALUES (:tenantId, :enabled, NOW())
            ON CONFLICT (tenant_id)
            DO UPDATE SET email_enabled = EXCLUDED.email_enabled,
                          updated_at = NOW()
            """, nativeQuery = true)
    int upsertEmailEnabled(@Param("tenantId") UUID tenantId,
                           @Param("enabled") boolean enabled);
}
