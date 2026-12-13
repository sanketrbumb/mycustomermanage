-- Central Stripe credentials. Secret values are encrypted with Google Cloud KMS;
-- publishable key is not secret. Tenant connected-account IDs remain on tenants.
CREATE TABLE IF NOT EXISTS platform_stripe_settings (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    secret_key_ciphertext BYTEA,
    connect_webhook_secret_ciphertext BYTEA,
    kms_key_name VARCHAR(512),
    publishable_key VARCHAR(255),
    active BOOLEAN NOT NULL DEFAULT FALSE,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

INSERT INTO platform_stripe_settings (id, active)
VALUES (1, FALSE)
ON CONFLICT (id) DO NOTHING;

DROP TRIGGER IF EXISTS trg_platform_stripe_settings_updated_at ON platform_stripe_settings;
CREATE TRIGGER trg_platform_stripe_settings_updated_at
BEFORE UPDATE ON platform_stripe_settings
FOR EACH ROW EXECUTE FUNCTION set_updated_at_timestamp();
