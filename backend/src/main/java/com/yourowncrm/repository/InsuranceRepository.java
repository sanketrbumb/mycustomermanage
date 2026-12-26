package com.yourowncrm.repository;

import com.yourowncrm.model.Insurance;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface InsuranceRepository extends TenantScopedRepository<Insurance> {
    List<Insurance> findByTenantIdOrderByNameAsc(UUID tenantId);

    List<Insurance> findByTenantIdAndActiveTrueOrderByNameAsc(UUID tenantId);

    @Query("""
        SELECT i FROM Insurance i
        WHERE i.tenantId = :tenantId
          AND (:activeOnly = false OR i.active = true)
          AND (
            :q = ''
            OR lower(i.name) LIKE lower(concat('%', :q, '%'))
            OR lower(coalesce(i.payerId, '')) LIKE lower(concat('%', :q, '%'))
          )
        ORDER BY i.name ASC
        """)
    List<Insurance> search(
            @Param("tenantId") UUID tenantId,
            @Param("activeOnly") boolean activeOnly,
            @Param("q") String q);
}
