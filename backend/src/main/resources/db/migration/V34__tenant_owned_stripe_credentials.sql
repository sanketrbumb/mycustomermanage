-- Tenant-owned Stripe API credentials. Secret values are encrypted before insertion.
CREATE TABLE IF NOT EXISTS tenant_stripe_settings (
    tenant_id UUID PRIMARY KEY REFERENCES tenants(id) ON DELETE CASCADE,
    secret_key_ciphertext BYTEA NOT NULL,
    webhook_secret_ciphertext BYTEA NOT NULL,
    encryption_key_name VARCHAR(512),
    publishable_key VARCHAR(255) NOT NULL,
    stripe_account_id VARCHAR(100),
    key_mode VARCHAR(10) NOT NULL CHECK (key_mode IN ('TEST','LIVE')),
    secret_key_last4 VARCHAR(4),
    authenticated BOOLEAN NOT NULL DEFAULT FALSE,
    last_authenticated_at TIMESTAMPTZ,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
DROP TRIGGER IF EXISTS trg_tenant_stripe_settings_updated_at ON tenant_stripe_settings;
CREATE TRIGGER trg_tenant_stripe_settings_updated_at
BEFORE UPDATE ON tenant_stripe_settings
FOR EACH ROW EXECUTE FUNCTION set_updated_at_timestamp();
