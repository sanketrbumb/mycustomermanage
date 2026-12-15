-- V41: Tenancy feature flags table (tenant_features) + Tips support on payments & invoice line items

CREATE TABLE IF NOT EXISTS tenant_features (
    id          BIGSERIAL    PRIMARY KEY,
    tenant_id   UUID         NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    feature_key VARCHAR(64)  NOT NULL,
    enabled     BOOLEAN      NOT NULL DEFAULT FALSE,
    updated_by  BIGINT,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_tenant_features_tenant_key UNIQUE (tenant_id, feature_key),
    CONSTRAINT fk_tenant_features_updated_by_tenant
        FOREIGN KEY (tenant_id, updated_by) REFERENCES users(tenant_id, id) ON DELETE SET NULL (updated_by)
);

CREATE INDEX IF NOT EXISTS idx_tenant_features_tenant ON tenant_features(tenant_id);

DROP TRIGGER IF EXISTS trg_tenant_features_upd ON tenant_features;
CREATE TRIGGER trg_tenant_features_upd
    BEFORE UPDATE ON tenant_features
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

ALTER TABLE payments
    ADD COLUMN IF NOT EXISTS tip_amount NUMERIC(10, 2) NOT NULL DEFAULT 0.00;

ALTER TABLE invoice_line_items
    ADD COLUMN IF NOT EXISTS is_tip BOOLEAN NOT NULL DEFAULT FALSE;

