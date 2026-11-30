-- ============================================================================
-- V27: Library Discount Codes + Invoice & Payment Discount Propagation
-- ============================================================================

CREATE TABLE IF NOT EXISTS discount_codes (
    id             BIGSERIAL      PRIMARY KEY,
    tenant_id      UUID           NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    code           VARCHAR(30)    NOT NULL,
    description    VARCHAR(200)   NOT NULL,
    discount_type  VARCHAR(10)    NOT NULL CHECK (discount_type IN ('FLAT', 'PCT')),
    discount_value NUMERIC(10,2)  NOT NULL DEFAULT 0 CHECK (discount_value >= 0),
    active         BOOLEAN        NOT NULL DEFAULT TRUE,
    created_by     BIGINT,
    updated_by     BIGINT,
    created_at     TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    updated_at     TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    UNIQUE(tenant_id, code),
    UNIQUE(tenant_id, id)
);

CREATE INDEX IF NOT EXISTS idx_discount_codes_tenant ON discount_codes(tenant_id);

ALTER TABLE discount_codes DROP CONSTRAINT IF EXISTS fk_audit_discount_codes_created_by_tenant;
ALTER TABLE discount_codes ADD CONSTRAINT fk_audit_discount_codes_created_by_tenant
    FOREIGN KEY (tenant_id, created_by) REFERENCES users(tenant_id, id) ON DELETE SET NULL (created_by);

ALTER TABLE discount_codes DROP CONSTRAINT IF EXISTS fk_audit_discount_codes_updated_by_tenant;
ALTER TABLE discount_codes ADD CONSTRAINT fk_audit_discount_codes_updated_by_tenant
    FOREIGN KEY (tenant_id, updated_by) REFERENCES users(tenant_id, id) ON DELETE SET NULL (updated_by);

ALTER TABLE invoices
    ADD COLUMN IF NOT EXISTS discount_code_id BIGINT,
    ADD COLUMN IF NOT EXISTS discount_code VARCHAR(30);

ALTER TABLE invoices DROP CONSTRAINT IF EXISTS fk_inv_discount_code_tenant;
ALTER TABLE invoices ADD CONSTRAINT fk_inv_discount_code_tenant
    FOREIGN KEY (tenant_id, discount_code_id) REFERENCES discount_codes(tenant_id, id) ON DELETE SET NULL (discount_code_id);

ALTER TABLE payments
    ADD COLUMN IF NOT EXISTS discount_code_id BIGINT,
    ADD COLUMN IF NOT EXISTS discount_code VARCHAR(30),
    ADD COLUMN IF NOT EXISTS discount_type VARCHAR(10) NOT NULL DEFAULT 'NONE',
    ADD COLUMN IF NOT EXISTS discount_value NUMERIC(10,2) NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS discount_amount NUMERIC(10,2) NOT NULL DEFAULT 0;

ALTER TABLE payments DROP CONSTRAINT IF EXISTS fk_pay_discount_code_tenant;
ALTER TABLE payments ADD CONSTRAINT fk_pay_discount_code_tenant
    FOREIGN KEY (tenant_id, discount_code_id) REFERENCES discount_codes(tenant_id, id) ON DELETE SET NULL (discount_code_id);

-- Allow $0.00 payment record only when a discount brings final net due to $0.00
ALTER TABLE payments DROP CONSTRAINT IF EXISTS payments_amount_check;
ALTER TABLE payments ADD CONSTRAINT payments_amount_check
    CHECK (amount > 0 OR (amount = 0 AND discount_amount > 0));
