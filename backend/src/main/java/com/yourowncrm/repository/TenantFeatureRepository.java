package com.yourowncrm.repository;

import com.yourowncrm.model.TenantFeature;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface TenantFeatureRepository extends TenantScopedRepository<TenantFeature> {

    Optional<TenantFeature> findByTenantIdAndFeatureKey(UUID tenantId, String featureKey);

    List<TenantFeature> findAllByTenantId(UUID tenantId);
}

