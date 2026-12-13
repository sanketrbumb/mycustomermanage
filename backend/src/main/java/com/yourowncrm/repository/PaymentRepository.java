package com.yourowncrm.repository;

import com.yourowncrm.model.Payment;
import org.springframework.data.jpa.repository.*;
import jakarta.persistence.LockModeType;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Repository
public interface PaymentRepository extends TenantScopedRepository<Payment> {

    @Query("""
        SELECT p FROM Payment p
        WHERE p.tenantId    = :tenantId
          AND p.paymentDate >= :from
          AND p.paymentDate <= :to
        ORDER BY p.paymentDate DESC
        """)
    List<Payment> findByDateRange(
            @Param("tenantId") UUID tenantId,
            @Param("from")     LocalDate from,
            @Param("to")       LocalDate to);

    @Query("""
        SELECT DISTINCT p FROM Payment p
        JOIN p.invoiceLinks l
        WHERE p.tenantId = :tenantId
          AND l.invoice.id = :invoiceId
        ORDER BY p.paymentDate DESC
        """)
    List<Payment> findByInvoiceId(
            @Param("tenantId")  UUID tenantId,
            @Param("invoiceId") Long invoiceId);

    List<Payment> findByTenantIdOrderByPaymentDateDesc(UUID tenantId);

    java.util.Optional<Payment> findByTenantIdAndReference(UUID tenantId, String reference);

    java.util.Optional<Payment> findByTenantIdAndProcessorPaymentIntentId(UUID tenantId, String processorPaymentIntentId);

    @Query("SELECT p FROM Payment p WHERE p.tenantId = :tenantId AND p.appointment.id = :apptId")
    java.util.Optional<Payment> findByTenantIdAndAppointmentId(
            @Param("tenantId") UUID tenantId,
            @Param("apptId")   Long apptId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Payment p WHERE p.tenantId = :tenantId AND p.appointment.id = :apptId")
    java.util.Optional<Payment> findByTenantIdAndAppointmentIdForUpdate(
            @Param("tenantId") UUID tenantId, @Param("apptId") Long apptId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Payment p WHERE p.id = :id AND p.tenantId = :tenantId")
    java.util.Optional<Payment> findByIdAndTenantIdForUpdate(@Param("id") Long id, @Param("tenantId") UUID tenantId);

    @Query(value = "SELECT nextval('crm_payment_number_seq')", nativeQuery = true)
    Long nextPaymentNumber();
}
