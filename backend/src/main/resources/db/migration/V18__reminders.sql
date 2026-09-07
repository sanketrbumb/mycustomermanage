-- V18: Appointment Reminder System & Customer Opt-in fields

ALTER TABLE customers ADD COLUMN IF NOT EXISTS opt_in_email BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE customers ADD COLUMN IF NOT EXISTS opt_in_sms BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE customers ADD COLUMN IF NOT EXISTS preferred_language VARCHAR(10) NOT NULL DEFAULT 'en';

CREATE TABLE IF NOT EXISTS external_providers (
    id            BIGSERIAL    PRIMARY KEY,
    tenant_id     UUID         NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    provider_type VARCHAR(20)  NOT NULL,
    provider_name VARCHAR(50)  NOT NULL,
    config_json   TEXT,
    active        BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    UNIQUE(tenant_id, provider_type)
);

CREATE TABLE IF NOT EXISTS reminder_templates (
    id            BIGSERIAL    PRIMARY KEY,
    tenant_id     UUID         NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    name          VARCHAR(100) NOT NULL,
    channel       VARCHAR(10)  NOT NULL,
    language_code VARCHAR(10)  NOT NULL DEFAULT 'en',
    subject       VARCHAR(200),
    body          TEXT         NOT NULL,
    active        BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    UNIQUE(tenant_id, channel, language_code, name)
);
