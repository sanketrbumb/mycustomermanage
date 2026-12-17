-- V43: Enforce case-insensitive username uniqueness within each tenant

CREATE UNIQUE INDEX IF NOT EXISTS uq_users_tenant_username_ci
    ON users (tenant_id, lower(username));
