-- Preserve which invoice balances a refund reverses so a voided refund can be restored safely.
ALTER TABLE refunds ADD CONSTRAINT uq_refunds_tenant_id UNIQUE (tenant_id, id);

CREATE TABLE refund_invoice_allocations (
    id BIGSERIAL PRIMARY KEY,
    tenant_id UUID NOT NULL,
    refund_id BIGINT NOT NULL,
    invoice_id BIGINT NOT NULL,
    amount_reversed NUMERIC(10,2) NOT NULL CHECK (amount_reversed > 0),
    CONSTRAINT uq_refund_invoice_allocation UNIQUE (refund_id, invoice_id),
    CONSTRAINT fk_ria_refund_tenant FOREIGN KEY (tenant_id, refund_id)
        REFERENCES refunds(tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_ria_invoice_tenant FOREIGN KEY (tenant_id, invoice_id)
        REFERENCES invoices(tenant_id, id)
);
CREATE INDEX idx_refund_invoice_allocations_invoice
    ON refund_invoice_allocations(tenant_id, invoice_id);
