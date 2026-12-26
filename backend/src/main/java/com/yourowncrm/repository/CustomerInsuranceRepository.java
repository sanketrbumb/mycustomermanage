package com.yourowncrm.repository;

import com.yourowncrm.model.CustomerInsurance;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface CustomerInsuranceRepository extends TenantScopedRepository<CustomerInsurance> {
    List<CustomerInsurance> findByTenantIdAndCustomerIdOrderByIdDesc(UUID tenantId, Long customerId);

    Optional<CustomerInsurance> findByIdAndTenantIdAndCustomerId(Long id, UUID tenantId, Long customerId);

    boolean existsByTenantIdAndInsuranceId(UUID tenantId, Long insuranceId);
}
