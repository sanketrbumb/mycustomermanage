package com.yourowncrm.repository;

import com.yourowncrm.model.DiscountCode;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface DiscountCodeRepository extends TenantScopedRepository<DiscountCode> {
    Optional<DiscountCode> findByTenantIdAndCodeIgnoreCase(UUID tenantId, String code);
    List<DiscountCode> findByTenantIdOrderByCodeAsc(UUID tenantId);
    List<DiscountCode> findByTenantIdAndActiveTrueOrderByCodeAsc(UUID tenantId);
}
