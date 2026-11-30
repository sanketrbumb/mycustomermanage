-- V24: close concurrency and production security gaps.
-- Number sequences are global so existing tenant-scoped unique constraints remain safe.
CREATE SEQUENCE IF NOT EXISTS crm_invoice_number_seq;
CREATE SEQUENCE IF NOT EXISTS crm_payment_number_seq;
CREATE SEQUENCE IF NOT EXISTS crm_refund_number_seq;

SELECT setval('crm_invoice_number_seq', GREATEST(COALESCE(MAX(NULLIF(substring(invoice_number from '[0-9]+$'), '')::BIGINT), 0), 1), COUNT(*) > 0)
FROM invoices;
SELECT setval('crm_payment_number_seq', GREATEST(COALESCE(MAX(NULLIF(substring(payment_number from '[0-9]+$'), '')::BIGINT), 0), 1), COUNT(*) > 0)
FROM payments;
SELECT setval('crm_refund_number_seq', GREATEST(COALESCE(MAX(NULLIF(substring(refund_number from '[0-9]+$'), '')::BIGINT), 0), 1), COUNT(*) > 0)
FROM refunds;

-- V23 replaced these original nullable FKs but omitted their ON DELETE behavior.
-- PostgreSQL 15+ column-list SET NULL preserves the non-null tenant_id column.
ALTER TABLE users DROP CONSTRAINT IF EXISTS fk_usr_location_tenant;
ALTER TABLE users ADD CONSTRAINT fk_usr_location_tenant
    FOREIGN KEY (tenant_id, location_id) REFERENCES locations(tenant_id, id)
    ON DELETE SET NULL (location_id);

ALTER TABLE resource_schedules DROP CONSTRAINT IF EXISTS fk_rs_location_tenant;
ALTER TABLE resource_schedules ADD CONSTRAINT fk_rs_location_tenant
    FOREIGN KEY (tenant_id, location_id) REFERENCES locations(tenant_id, id)
    ON DELETE SET NULL (location_id);

ALTER TABLE visit_types DROP CONSTRAINT IF EXISTS fk_vt_charge_code_tenant;
ALTER TABLE visit_types ADD CONSTRAINT fk_vt_charge_code_tenant
    FOREIGN KEY (tenant_id, charge_code_id) REFERENCES charge_codes(tenant_id, id)
    ON DELETE SET NULL (charge_code_id);

ALTER TABLE invoice_line_items DROP CONSTRAINT IF EXISTS fk_ili_charge_code_tenant;
ALTER TABLE invoice_line_items ADD CONSTRAINT fk_ili_charge_code_tenant
    FOREIGN KEY (tenant_id, charge_code_id) REFERENCES charge_codes(tenant_id, id)
    ON DELETE SET NULL (charge_code_id);

ALTER TABLE payments DROP CONSTRAINT IF EXISTS fk_pay_appointment_tenant;
ALTER TABLE payments ADD CONSTRAINT fk_pay_appointment_tenant
    FOREIGN KEY (tenant_id, appointment_id) REFERENCES appointments(tenant_id, id)
    ON DELETE SET NULL (appointment_id);

-- Make all user audit references tenant-aware, not just business foreign keys.
DO $$
DECLARE
    item RECORD;
    fk_name TEXT;
    bad_count BIGINT;
BEGIN
    FOR item IN
        SELECT * FROM (VALUES
            ('customers', 'created_by'), ('customers', 'updated_by'), ('customers', 'deleted_by'),
            ('locations', 'created_by'), ('locations', 'updated_by'), ('locations', 'deleted_by'),
            ('charge_codes', 'created_by'),
            ('visit_statuses', 'created_by'), ('visit_statuses', 'updated_by'), ('visit_statuses', 'deleted_by'),
            ('payments', 'updated_by'), ('payments', 'deleted_by'),
            ('refunds', 'updated_by'), ('refunds', 'deleted_by'),
            ('audit_logs', 'user_id')
        ) AS x(table_name, column_name)
    LOOP
        EXECUTE format(
            'SELECT COUNT(*) FROM %I child JOIN users u ON u.id = child.%I WHERE child.%I IS NOT NULL AND child.tenant_id <> u.tenant_id',
            item.table_name, item.column_name, item.column_name
        ) INTO bad_count;
        IF bad_count > 0 THEN
            RAISE EXCEPTION 'Tenant audit preflight failed: %.% has % cross-tenant references',
                item.table_name, item.column_name, bad_count;
        END IF;

        FOR fk_name IN
            SELECT DISTINCT con.conname
            FROM pg_constraint con
            JOIN pg_class rel ON rel.oid = con.conrelid
            JOIN pg_attribute att ON att.attrelid = rel.oid AND att.attnum = ANY(con.conkey)
            WHERE con.contype = 'f'
              AND rel.relname = item.table_name
              AND att.attname = item.column_name
        LOOP
            EXECUTE format('ALTER TABLE %I DROP CONSTRAINT %I', item.table_name, fk_name);
        END LOOP;

        EXECUTE format(
            'ALTER TABLE %I ADD CONSTRAINT %I FOREIGN KEY (tenant_id, %I) REFERENCES users(tenant_id, id)',
            item.table_name,
            left('fk_audit_' || item.table_name || '_' || item.column_name || '_tenant', 63),
            item.column_name
        );
    END LOOP;
END $$;

CREATE TABLE IF NOT EXISTS revoked_tokens (
    id UUID PRIMARY KEY,
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_revoked_tokens_expires_at ON revoked_tokens(expires_at);

-- Appointment quick-pay is intentionally a single-payment record. Detect legacy
-- duplicates before enforcing that invariant.
DO $$
DECLARE duplicate_count BIGINT;
BEGIN
    SELECT COUNT(*) INTO duplicate_count
    FROM (
        SELECT tenant_id, appointment_id
        FROM payments
        WHERE appointment_id IS NOT NULL
        GROUP BY tenant_id, appointment_id
        HAVING COUNT(*) > 1
    ) duplicates;
    IF duplicate_count > 0 THEN
        RAISE EXCEPTION 'Cannot enforce one payment per appointment: % duplicate appointment groups exist; reconcile them first', duplicate_count;
    END IF;
END $$;
CREATE UNIQUE INDEX IF NOT EXISTS uq_payments_tenant_appointment
    ON payments(tenant_id, appointment_id)
    WHERE appointment_id IS NOT NULL;

-- Guard line-item and discount arithmetic at the database boundary too.
DO $$
DECLARE invalid_count BIGINT;
BEGIN
    SELECT COUNT(*) INTO invalid_count FROM invoice_line_items
    WHERE quantity <= 0 OR unit_price < 0;
    IF invalid_count > 0 THEN
        RAISE EXCEPTION 'Cannot add invoice line checks: % invalid line items exist', invalid_count;
    END IF;
    SELECT COUNT(*) INTO invalid_count FROM invoices
    WHERE discount_value < 0 OR (discount_type = 'PCT' AND discount_value > 100)
       OR (discount_type = 'NONE' AND discount_value <> 0);
    IF invalid_count > 0 THEN
        RAISE EXCEPTION 'Cannot add invoice discount checks: % invalid invoices exist', invalid_count;
    END IF;
END $$;
ALTER TABLE invoice_line_items
    ADD CONSTRAINT chk_invoice_line_quantity_positive CHECK (quantity > 0),
    ADD CONSTRAINT chk_invoice_line_unit_price_nonnegative CHECK (unit_price >= 0);
ALTER TABLE invoices
    ADD CONSTRAINT chk_invoice_discount_value_nonnegative CHECK (discount_value >= 0),
    ADD CONSTRAINT chk_invoice_discount_pct_max CHECK (discount_type <> 'PCT' OR discount_value <= 100),
    ADD CONSTRAINT chk_invoice_discount_none_zero CHECK (discount_type <> 'NONE' OR discount_value = 0);
