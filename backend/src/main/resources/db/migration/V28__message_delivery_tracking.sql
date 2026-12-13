-- Track each appointment/template delivery independently. This replaces the
-- single appointment.reminder_sent_at flag as the source of truth.
CREATE TABLE IF NOT EXISTS message_deliveries (
    id BIGSERIAL PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    appointment_id BIGINT NOT NULL REFERENCES appointments(id) ON DELETE CASCADE,
    template_id BIGINT NOT NULL REFERENCES reminder_templates(id) ON DELETE CASCADE,
    channel VARCHAR(10) NOT NULL,
    recipient VARCHAR(320) NOT NULL,
    scheduled_at TIMESTAMPTZ NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    attempt_count INTEGER NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ,
    sent_at TIMESTAMPTZ,
    provider_message_id VARCHAR(200),
    last_error VARCHAR(1000),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_message_delivery_appointment_template UNIQUE (appointment_id, template_id)
);

CREATE INDEX IF NOT EXISTS idx_message_deliveries_due
    ON message_deliveries(status, next_attempt_at);
CREATE INDEX IF NOT EXISTS idx_message_deliveries_tenant
    ON message_deliveries(tenant_id, scheduled_at);

CREATE TRIGGER trg_message_deliveries_upd
    BEFORE UPDATE ON message_deliveries
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();
