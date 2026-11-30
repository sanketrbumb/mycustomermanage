package com.yourowncrm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.NoRepositoryBean;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Shared base repository for tenant-owned entities with a Long primary key
 * and a {@code tenantId} UUID attribute.
 */
@NoRepositoryBean
public interface TenantScopedRepository<T> extends JpaRepository<T, Long> {

    Optional<T> findByIdAndTenantId(Long id, UUID tenantId);

    List<T> findAllByTenantId(UUID tenantId);

    boolean existsByIdAndTenantId(Long id, UUID tenantId);
}
