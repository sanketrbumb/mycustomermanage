package com.yourowncrm.repository;

import com.yourowncrm.model.ExternalProvider;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ExternalProviderRepository extends TenantScopedRepository<ExternalProvider> {
    List<ExternalProvider> findByTenantId(UUID tenantId);
    Optional<ExternalProvider> findByTenantIdAndProviderType(UUID tenantId, String providerType);
}
