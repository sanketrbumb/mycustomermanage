-- One central Telnyx account for all tenants by default. API keys are stored encrypted.
CREATE TABLE IF NOT EXISTS platform_sms_settings (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    provider VARCHAR(30) NOT NULL DEFAULT 'TELNYX',
    api_key_ciphertext BYTEA,
    kms_key_name VARCHAR(512),
    from_number VARCHAR(25),
    active BOOLEAN NOT NULL DEFAULT FALSE,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

INSERT INTO platform_sms_settings (id, provider, active)
VALUES (1, 'TELNYX', FALSE)
ON CONFLICT (id) DO NOTHING;

-- Optional tenant BYO-Telnyx override. It is selected only when both fields are populated.
ALTER TABLE tenant_sms_settings
    ADD COLUMN IF NOT EXISTS api_key_ciphertext BYTEA,
    ADD COLUMN IF NOT EXISTS kms_key_name VARCHAR(512);

DROP TRIGGER IF EXISTS trg_platform_sms_settings_updated_at ON platform_sms_settings;
CREATE TRIGGER trg_platform_sms_settings_updated_at
BEFORE UPDATE ON platform_sms_settings
FOR EACH ROW EXECUTE FUNCTION set_updated_at_timestamp();
