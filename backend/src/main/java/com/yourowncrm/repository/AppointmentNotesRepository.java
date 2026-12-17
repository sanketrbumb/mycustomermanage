package com.yourowncrm.repository;

import com.yourowncrm.model.AppointmentNotes;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface AppointmentNotesRepository extends TenantScopedRepository<AppointmentNotes> {
    Optional<AppointmentNotes> findByAppointmentIdAndTenantId(Long appointmentId, UUID tenantId);

    Optional<AppointmentNotes> findByAppointmentIdAndTenantIdAndCustomerId(
            Long appointmentId, UUID tenantId, Long customerId);
}
