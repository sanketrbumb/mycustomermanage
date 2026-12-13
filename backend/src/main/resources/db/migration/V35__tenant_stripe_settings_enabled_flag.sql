-- Store tenant Stripe enablement in tenant_stripe_settings (false by default when no row exists)
-- and allow saving the toggle before API credentials are configured.
ALTER TABLE tenant_stripe_settings
    ADD COLUMN IF NOT EXISTS stripe_enabled BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE tenant_stripe_settings
    ALTER COLUMN secret_key_ciphertext DROP NOT NULL,
    ALTER COLUMN webhook_secret_ciphertext DROP NOT NULL,
    ALTER COLUMN publishable_key DROP NOT NULL,
    ALTER COLUMN key_mode DROP NOT NULL;

UPDATE tenant_stripe_settings ts
SET stripe_enabled = t.stripe_enabled
FROM tenants t
WHERE t.id = ts.tenant_id;

UPDATE tenants t
SET stripe_enabled = FALSE
WHERE NOT EXISTS (
    SELECT 1 FROM tenant_stripe_settings ts WHERE ts.tenant_id = t.id
);
