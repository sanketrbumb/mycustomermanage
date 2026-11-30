package com.yourowncrm.repository;

import com.yourowncrm.model.AuditLog;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface AuditLogRepository extends TenantScopedRepository<AuditLog> {

    List<AuditLog> findByTenantIdAndEntityTypeAndEntityIdOrderByCreatedAtDescIdDesc(
            UUID tenantId, String entityType, Long entityId);

    List<AuditLog> findByTenantIdAndEntityTypeOrderByCreatedAtDescIdDesc(
            UUID tenantId, String entityType);
}
