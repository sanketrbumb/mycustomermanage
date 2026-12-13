-- Tenant-controlled email service opt-in. Absence of a row means disabled (fail closed).
CREATE TABLE IF NOT EXISTS tenant_email_settings (
    tenant_id UUID PRIMARY KEY REFERENCES tenants(id) ON DELETE CASCADE,
    email_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- One platform-wide Resend account. API key ciphertext is encrypted by Google Cloud KMS;
-- the KMS key resource name is metadata, not a secret. No tenant can read this table via API.
CREATE TABLE IF NOT EXISTS platform_email_settings (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    provider VARCHAR(30) NOT NULL DEFAULT 'RESEND',
    api_key_ciphertext BYTEA,
    kms_key_name VARCHAR(512),
    from_address VARCHAR(255),
    from_name VARCHAR(120) NOT NULL DEFAULT 'Your Own CRM',
    active BOOLEAN NOT NULL DEFAULT FALSE,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
INSERT INTO platform_email_settings (id, provider, active)
VALUES (1, 'RESEND', FALSE)
ON CONFLICT (id) DO NOTHING;

CREATE OR REPLACE FUNCTION set_updated_at_timestamp()
RETURNS TRIGGER AS $$
BEGIN
    NEW.updated_at = NOW();
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_tenant_email_settings_updated_at ON tenant_email_settings;
CREATE TRIGGER trg_tenant_email_settings_updated_at
BEFORE UPDATE ON tenant_email_settings
FOR EACH ROW EXECUTE FUNCTION set_updated_at_timestamp();
DROP TRIGGER IF EXISTS trg_platform_email_settings_updated_at ON platform_email_settings;
CREATE TRIGGER trg_platform_email_settings_updated_at
BEFORE UPDATE ON platform_email_settings
FOR EACH ROW EXECUTE FUNCTION set_updated_at_timestamp();
