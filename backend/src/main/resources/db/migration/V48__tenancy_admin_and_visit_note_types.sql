-- V48: Tenancy Admin accounts & sessions, encrypted tenant customer profiles, and Visit Note Types

CREATE TABLE IF NOT EXISTS tenancy_admin_accounts (
    id                  BIGSERIAL    PRIMARY KEY,
    username_hash       VARCHAR(64)  NOT NULL UNIQUE,
    username_ciphertext BYTEA        NOT NULL,
    kms_key_name        VARCHAR(512),
    password_hash       VARCHAR(255) NOT NULL,
    must_reset_password BOOLEAN      NOT NULL DEFAULT TRUE,
    password_updated_at TIMESTAMPTZ,
    fail_count          SMALLINT     NOT NULL DEFAULT 0,
    locked              BOOLEAN      NOT NULL DEFAULT FALSE,
    last_login_at       TIMESTAMPTZ,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at          TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

DROP TRIGGER IF EXISTS trg_tenancy_admin_accounts_updated_at ON tenancy_admin_accounts;
CREATE TRIGGER trg_tenancy_admin_accounts_updated_at
    BEFORE UPDATE ON tenancy_admin_accounts
    FOR EACH ROW EXECUTE FUNCTION set_updated_at_timestamp();

CREATE TABLE IF NOT EXISTS tenancy_admin_sessions (
    token_id         UUID        PRIMARY KEY,
    admin_id         BIGINT      NOT NULL REFERENCES tenancy_admin_accounts(id) ON DELETE CASCADE,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_activity_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    expires_at       TIMESTAMPTZ NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_tenancy_admin_sessions_admin
    ON tenancy_admin_sessions(admin_id);

CREATE TABLE IF NOT EXISTS tenancy_customer_profiles (
    tenant_id           UUID        PRIMARY KEY REFERENCES tenants(id) ON DELETE CASCADE,
    details_ciphertext  BYTEA,
    kms_key_name        VARCHAR(512),
    updated_by_admin_id BIGINT      REFERENCES tenancy_admin_accounts(id) ON DELETE SET NULL,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

DROP TRIGGER IF EXISTS trg_tenancy_customer_profiles_updated_at ON tenancy_customer_profiles;
CREATE TRIGGER trg_tenancy_customer_profiles_updated_at
    BEFORE UPDATE ON tenancy_customer_profiles
    FOR EACH ROW EXECUTE FUNCTION set_updated_at_timestamp();

CREATE TABLE IF NOT EXISTS visit_note_types (
    code        VARCHAR(64)  PRIMARY KEY,
    name        VARCHAR(120) NOT NULL,
    description TEXT,
    is_default  BOOLEAN      NOT NULL DEFAULT FALSE,
    active      BOOLEAN      NOT NULL DEFAULT TRUE,
    sort_order  INTEGER      NOT NULL DEFAULT 100,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

DROP TRIGGER IF EXISTS trg_visit_note_types_updated_at ON visit_note_types;
CREATE TRIGGER trg_visit_note_types_updated_at
    BEFORE UPDATE ON visit_note_types
    FOR EACH ROW EXECUTE FUNCTION set_updated_at_timestamp();

INSERT INTO visit_note_types (code, name, description, is_default, active, sort_order)
VALUES (
    'SOAP',
    'SOAP Note',
    'Standard clinical Subjective, Objective, Assessment, and Plan visit note.',
    TRUE,
    TRUE,
    1
)
ON CONFLICT (code) DO NOTHING;

ALTER TABLE tenants
    ADD COLUMN IF NOT EXISTS visit_note_type VARCHAR(64) NOT NULL DEFAULT 'SOAP';

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'fk_tenants_visit_note_type'
          AND conrelid = 'tenants'::regclass
    ) THEN
        ALTER TABLE tenants
            ADD CONSTRAINT fk_tenants_visit_note_type
            FOREIGN KEY (visit_note_type) REFERENCES visit_note_types(code);
    END IF;
END$$;

ALTER TABLE appointment_notes
    ADD COLUMN IF NOT EXISTS note_type VARCHAR(64) NOT NULL DEFAULT 'SOAP';
