-- ============================================================================
-- V22: Migrate legacy V1 role_permissions table to V11 dynamic RBAC schema
--
-- V1__init_schema.sql created:
--   role_permissions(id, tenant_id, role user_role, permission, granted)
-- V11__dynamic_roles.sql used CREATE TABLE IF NOT EXISTS role_permissions
--   (role_id, permission_name), which was silently skipped on existing DBs.
--
-- This migration safely migrates existing granted permissions into the
-- (role_id, permission_name) structure expected by Role.java without losing
-- tenant-specific customizations.
-- ============================================================================

DO $$
DECLARE
    has_legacy_col BOOLEAN;
    legacy_count   BIGINT := 0;
    migrated_count BIGINT := 0;
BEGIN
    SELECT EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = current_schema()
          AND table_name   = 'role_permissions'
          AND column_name  = 'permission'
    ) INTO has_legacy_col;

    IF has_legacy_col THEN
        -- 1. Create the target table under a temporary name
        DROP TABLE IF EXISTS role_permissions_new;
        CREATE TABLE role_permissions_new (
            role_id         BIGINT      NOT NULL REFERENCES roles(id) ON DELETE CASCADE,
            permission_name VARCHAR(80) NOT NULL,
            PRIMARY KEY (role_id, permission_name)
        );

        -- 2. Ensure matching role rows exist for every (tenant_id, role) in legacy table
        INSERT INTO roles (tenant_id, name, description, system_role)
        SELECT DISTINCT
            rp.tenant_id,
            rp.role::text,
            'Migrated built-in role ' || rp.role::text,
            TRUE
        FROM role_permissions rp
        ON CONFLICT (tenant_id, name) DO NOTHING;

        -- 3. Count distinct granted (tenant_id, role, permission) rows
        SELECT COUNT(*) INTO legacy_count
        FROM (
            SELECT DISTINCT rp.tenant_id, rp.role::text AS role_name, rp.permission
            FROM role_permissions rp
            WHERE COALESCE(rp.granted, TRUE) = TRUE
        ) src;

        -- 4. Copy granted permissions into the new role-based join table
        INSERT INTO role_permissions_new (role_id, permission_name)
        SELECT DISTINCT
            r.id,
            rp.permission
        FROM role_permissions rp
        JOIN roles r
          ON r.tenant_id = rp.tenant_id
         AND r.name      = rp.role::text
        WHERE COALESCE(rp.granted, TRUE) = TRUE
        ON CONFLICT (role_id, permission_name) DO NOTHING;

        -- 5. Verify all granted records were preserved before replacing old table
        SELECT COUNT(*) INTO migrated_count FROM role_permissions_new;
        IF migrated_count <> legacy_count THEN
            RAISE EXCEPTION
                'role_permissions migration verification failed: expected %, copied %',
                legacy_count, migrated_count;
        END IF;

        -- 6. Swap tables atomically inside the migration transaction
        DROP TABLE role_permissions;
        ALTER TABLE role_permissions_new RENAME TO role_permissions;
    ELSE
        -- Ensure table exists with expected columns if neither existed
        CREATE TABLE IF NOT EXISTS role_permissions (
            role_id         BIGINT      NOT NULL REFERENCES roles(id) ON DELETE CASCADE,
            permission_name VARCHAR(80) NOT NULL,
            PRIMARY KEY (role_id, permission_name)
        );
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_role_perms_role ON role_permissions(role_id);

-- Ensure all users have role_name backfilled for dynamic permission lookups
UPDATE users SET role_name = role::text WHERE role_name IS NULL;
