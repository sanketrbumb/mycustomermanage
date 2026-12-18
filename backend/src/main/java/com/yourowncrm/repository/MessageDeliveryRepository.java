package com.yourowncrm.repository;

import com.yourowncrm.model.MessageDelivery;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface MessageDeliveryRepository extends JpaRepository<MessageDelivery, Long> {
    @Modifying
    @Query(value = """
        INSERT INTO message_deliveries
          (tenant_id, appointment_id, template_id, channel, recipient, scheduled_at,
           status, attempt_count, next_attempt_at, created_at, updated_at)
        VALUES (:tenantId, :appointmentId, :templateId, :channel, :recipient, :scheduledAt,
                'PENDING', 0, :now, NOW(), NOW())
        ON CONFLICT (tenant_id, appointment_id, template_id) DO NOTHING
        """, nativeQuery = true)
    int insertIfAbsent(@Param("tenantId") UUID tenantId,
                       @Param("appointmentId") Long appointmentId,
                       @Param("templateId") Long templateId,
                       @Param("channel") String channel,
                       @Param("recipient") String recipient,
                       @Param("scheduledAt") Instant scheduledAt,
                       @Param("now") Instant now);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM MessageDelivery d WHERE d.tenantId = :tenantId AND d.appointmentId = :appointmentId AND d.templateId = :templateId")
    Optional<MessageDelivery> findForUpdate(@Param("tenantId") UUID tenantId,
                                            @Param("appointmentId") Long appointmentId,
                                            @Param("templateId") Long templateId);
}
