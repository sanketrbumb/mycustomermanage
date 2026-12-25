package com.yourowncrm.repository;
import com.yourowncrm.model.TenantSmsSetting;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import java.util.UUID;
public interface TenantSmsSettingRepository extends JpaRepository<TenantSmsSetting, UUID> {
    /** Atomic first-write/update, matching the tenant email-settings persistence pattern. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Transactional
    @Query(value = """
            INSERT INTO tenant_sms_settings (tenant_id, sms_enabled, monthly_sms_limit, created_at, updated_at)
            VALUES (:tenantId, :enabled, 500, NOW(), NOW())
            ON CONFLICT (tenant_id)
            DO UPDATE SET sms_enabled = EXCLUDED.sms_enabled,
                          updated_at = NOW()
            """, nativeQuery = true)
    int upsertSmsEnabled(@Param("tenantId") UUID tenantId,
                         @Param("enabled") boolean enabled);
}
