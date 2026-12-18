package com.yourowncrm.repository;
import com.yourowncrm.model.TenantSmsUsage;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
public interface TenantSmsUsageRepository extends JpaRepository<TenantSmsUsage, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from TenantSmsUsage u where u.tenantId = :tenantId and u.usageMonth = :month")
    Optional<TenantSmsUsage> findForUpdate(@Param("tenantId") UUID tenantId, @Param("month") LocalDate month);
}
