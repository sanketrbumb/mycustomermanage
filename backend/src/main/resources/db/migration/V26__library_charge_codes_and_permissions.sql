-- ============================================================================
-- V26: Admin Library (Charge Master audit columns + RBAC permissions)
-- ============================================================================

ALTER TABLE charge_codes
    ADD COLUMN IF NOT EXISTS updated_by BIGINT;

ALTER TABLE charge_codes
    DROP CONSTRAINT IF EXISTS fk_audit_charge_codes_updated_by_tenant;

ALTER TABLE charge_codes
    ADD CONSTRAINT fk_audit_charge_codes_updated_by_tenant
    FOREIGN KEY (tenant_id, updated_by) REFERENCES users(tenant_id, id)
    ON DELETE SET NULL (updated_by);

-- Backfill new Library permissions into existing tenant roles in PostgreSQL
INSERT INTO role_permissions (role_id, permission_name)
SELECT r.id, p.perm
FROM roles r
CROSS JOIN (VALUES ('LIBRARY_VIEW'), ('LIBRARY_MANAGE')) AS p(perm)
WHERE r.name = 'SUPER_ADMIN'
ON CONFLICT (role_id, permission_name) DO NOTHING;

INSERT INTO role_permissions (role_id, permission_name)
SELECT r.id, 'LIBRARY_VIEW'
FROM roles r
WHERE r.name = 'MANAGER'
ON CONFLICT (role_id, permission_name) DO NOTHING;
