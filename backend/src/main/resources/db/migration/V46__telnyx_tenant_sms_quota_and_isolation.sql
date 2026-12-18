-- Central Telnyx credentials are supplied only by server-side configuration (TELNYX_API_KEY).
-- Each tenant owns its sender number, enablement, templates, consent and usage ledger.
CREATE TABLE IF NOT EXISTS tenant_sms_settings (
    tenant_id UUID PRIMARY KEY REFERENCES tenants(id) ON DELETE CASCADE,
    sms_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    sender_number VARCHAR(25),
    monthly_sms_limit INTEGER NOT NULL DEFAULT 500 CHECK (monthly_sms_limit > 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS tenant_sms_usage (
    id BIGSERIAL PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    usage_month DATE NOT NULL,
    segments_used INTEGER NOT NULL DEFAULT 0 CHECK (segments_used >= 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_tenant_sms_usage_month UNIQUE (tenant_id, usage_month)
);

CREATE INDEX IF NOT EXISTS idx_tenant_sms_usage_month ON tenant_sms_usage(usage_month, tenant_id);

-- Make delivery idempotency explicitly tenant-scoped. Existing records remain intact.
ALTER TABLE message_deliveries DROP CONSTRAINT IF EXISTS uq_message_delivery_appointment_template;
ALTER TABLE message_deliveries DROP CONSTRAINT IF EXISTS message_deliveries_appointment_id_template_id_key;
CREATE UNIQUE INDEX IF NOT EXISTS uq_message_delivery_tenant_appointment_template
    ON message_deliveries(tenant_id, appointment_id, template_id);
CREATE INDEX IF NOT EXISTS idx_message_deliveries_tenant_status
    ON message_deliveries(tenant_id, status, next_attempt_at);

-- Templates are already tenant-owned; enforce tenant-scoped lookup/index support.
CREATE INDEX IF NOT EXISTS idx_reminder_templates_tenant_channel_active
    ON reminder_templates(tenant_id, channel, active);

-- Composite tenant keys prevent a tenant-owned appointment/delivery from pointing
-- at another tenant's customer, appointment, or reminder template.
CREATE UNIQUE INDEX IF NOT EXISTS uq_customers_tenant_id_id ON customers(tenant_id, id);
CREATE UNIQUE INDEX IF NOT EXISTS uq_appointments_tenant_id_id ON appointments(tenant_id, id);
CREATE UNIQUE INDEX IF NOT EXISTS uq_reminder_templates_tenant_id_id ON reminder_templates(tenant_id, id);

DO $$ BEGIN
    ALTER TABLE appointments ADD CONSTRAINT fk_appointments_tenant_customer
        FOREIGN KEY (tenant_id, customer_id) REFERENCES customers(tenant_id, id) NOT VALID;
EXCEPTION WHEN duplicate_object THEN NULL; END $$;
DO $$ BEGIN
    ALTER TABLE message_deliveries ADD CONSTRAINT fk_message_delivery_tenant_appointment
        FOREIGN KEY (tenant_id, appointment_id) REFERENCES appointments(tenant_id, id) NOT VALID;
EXCEPTION WHEN duplicate_object THEN NULL; END $$;
DO $$ BEGIN
    ALTER TABLE message_deliveries ADD CONSTRAINT fk_message_delivery_tenant_template
        FOREIGN KEY (tenant_id, template_id) REFERENCES reminder_templates(tenant_id, id) NOT VALID;
EXCEPTION WHEN duplicate_object THEN NULL; END $$;

ALTER TABLE message_deliveries ADD COLUMN IF NOT EXISTS customer_id BIGINT;
CREATE INDEX IF NOT EXISTS idx_message_deliveries_tenant_customer_created
    ON message_deliveries(tenant_id, customer_id, created_at);
DO $$ BEGIN
    ALTER TABLE message_deliveries ADD CONSTRAINT fk_message_delivery_tenant_customer
        FOREIGN KEY (tenant_id, customer_id) REFERENCES customers(tenant_id, id) NOT VALID;
EXCEPTION WHEN duplicate_object THEN NULL; END $$;
