-- ============================================================================
-- V23: Composite tenant-aware foreign keys & cross-tenant integrity checks
--
-- Preflights existing rows first (failing loudly with table + count if any
-- cross-tenant references exist), then adds UNIQUE (tenant_id, id) keys on
-- parent tables and replaces single-column FKs with composite (tenant_id, id)
-- foreign keys.
-- ============================================================================

-- ── 1. Preflight check for existing cross-tenant data ────────────────────────
DO $$
DECLARE
    bad_count BIGINT;
BEGIN
    SELECT COUNT(*) INTO bad_count
    FROM appointments a JOIN customers c ON c.id = a.customer_id
    WHERE a.tenant_id <> c.tenant_id;
    IF bad_count > 0 THEN RAISE EXCEPTION 'Preflight failed: % cross-tenant appointments.customer_id rows', bad_count; END IF;

    SELECT COUNT(*) INTO bad_count
    FROM appointments a JOIN resources r ON r.id = a.resource_id
    WHERE a.tenant_id <> r.tenant_id;
    IF bad_count > 0 THEN RAISE EXCEPTION 'Preflight failed: % cross-tenant appointments.resource_id rows', bad_count; END IF;

    SELECT COUNT(*) INTO bad_count
    FROM appointments a JOIN users u ON u.id = a.staff_resource_id
    WHERE a.tenant_id <> u.tenant_id;
    IF bad_count > 0 THEN RAISE EXCEPTION 'Preflight failed: % cross-tenant appointments.staff_resource_id rows', bad_count; END IF;

    SELECT COUNT(*) INTO bad_count
    FROM appointments a JOIN users u ON u.id = a.staff_id
    WHERE a.tenant_id <> u.tenant_id;
    IF bad_count > 0 THEN RAISE EXCEPTION 'Preflight failed: % cross-tenant appointments.staff_id rows', bad_count; END IF;

    SELECT COUNT(*) INTO bad_count
    FROM appointments a JOIN locations l ON l.id = a.location_id
    WHERE a.tenant_id <> l.tenant_id;
    IF bad_count > 0 THEN RAISE EXCEPTION 'Preflight failed: % cross-tenant appointments.location_id rows', bad_count; END IF;

    SELECT COUNT(*) INTO bad_count
    FROM appointments a JOIN visit_types vt ON vt.id = a.visit_type_id
    WHERE a.tenant_id <> vt.tenant_id;
    IF bad_count > 0 THEN RAISE EXCEPTION 'Preflight failed: % cross-tenant appointments.visit_type_id rows', bad_count; END IF;

    SELECT COUNT(*) INTO bad_count
    FROM appointments a JOIN visit_statuses vs ON vs.id = a.visit_status_id
    WHERE a.tenant_id <> vs.tenant_id;
    IF bad_count > 0 THEN RAISE EXCEPTION 'Preflight failed: % cross-tenant appointments.visit_status_id rows', bad_count; END IF;

    SELECT COUNT(*) INTO bad_count
    FROM appointments a JOIN invoices i ON i.id = a.invoice_id
    WHERE a.tenant_id <> i.tenant_id;
    IF bad_count > 0 THEN RAISE EXCEPTION 'Preflight failed: % cross-tenant appointments.invoice_id rows', bad_count; END IF;

    SELECT COUNT(*) INTO bad_count
    FROM invoices i JOIN customers c ON c.id = i.customer_id
    WHERE i.tenant_id <> c.tenant_id;
    IF bad_count > 0 THEN RAISE EXCEPTION 'Preflight failed: % cross-tenant invoices.customer_id rows', bad_count; END IF;

    SELECT COUNT(*) INTO bad_count
    FROM invoices i JOIN appointments a ON a.id = i.appointment_id
    WHERE i.tenant_id <> a.tenant_id;
    IF bad_count > 0 THEN RAISE EXCEPTION 'Preflight failed: % cross-tenant invoices.appointment_id rows', bad_count; END IF;

    SELECT COUNT(*) INTO bad_count
    FROM invoices i JOIN locations l ON l.id = i.location_id
    WHERE i.tenant_id <> l.tenant_id;
    IF bad_count > 0 THEN RAISE EXCEPTION 'Preflight failed: % cross-tenant invoices.location_id rows', bad_count; END IF;

    SELECT COUNT(*) INTO bad_count
    FROM payments p JOIN customers c ON c.id = p.customer_id
    WHERE p.tenant_id <> c.tenant_id;
    IF bad_count > 0 THEN RAISE EXCEPTION 'Preflight failed: % cross-tenant payments.customer_id rows', bad_count; END IF;

    SELECT COUNT(*) INTO bad_count
    FROM payments p JOIN appointments a ON a.id = p.appointment_id
    WHERE p.tenant_id <> a.tenant_id;
    IF bad_count > 0 THEN RAISE EXCEPTION 'Preflight failed: % cross-tenant payments.appointment_id rows', bad_count; END IF;

    SELECT COUNT(*) INTO bad_count
    FROM refunds r JOIN payments p ON p.id = r.payment_id
    WHERE r.tenant_id <> p.tenant_id;
    IF bad_count > 0 THEN RAISE EXCEPTION 'Preflight failed: % cross-tenant refunds.payment_id rows', bad_count; END IF;

    SELECT COUNT(*) INTO bad_count
    FROM resource_schedules rs JOIN locations l ON l.id = rs.location_id
    WHERE rs.tenant_id <> l.tenant_id;
    IF bad_count > 0 THEN RAISE EXCEPTION 'Preflight failed: % cross-tenant resource_schedules.location_id rows', bad_count; END IF;

    SELECT COUNT(*) INTO bad_count
    FROM resource_schedules rs
    WHERE (rs.entity_type = 'RESOURCE' AND NOT EXISTS (
               SELECT 1 FROM resources r WHERE r.id = rs.entity_id AND r.tenant_id = rs.tenant_id))
       OR (rs.entity_type = 'STAFF' AND NOT EXISTS (
               SELECT 1 FROM users u WHERE u.id = rs.entity_id AND u.tenant_id = rs.tenant_id));
    IF bad_count > 0 THEN RAISE EXCEPTION 'Preflight failed: % invalid/cross-tenant resource_schedules.entity_id rows', bad_count; END IF;

    SELECT COUNT(*) INTO bad_count
    FROM resources r JOIN locations l ON l.id = r.location_id
    WHERE r.tenant_id <> l.tenant_id;
    IF bad_count > 0 THEN RAISE EXCEPTION 'Preflight failed: % cross-tenant resources.location_id rows', bad_count; END IF;

    SELECT COUNT(*) INTO bad_count
    FROM visit_types vt JOIN charge_codes cc ON cc.id = vt.charge_code_id
    WHERE vt.tenant_id <> cc.tenant_id;
    IF bad_count > 0 THEN RAISE EXCEPTION 'Preflight failed: % cross-tenant visit_types.charge_code_id rows', bad_count; END IF;

    SELECT COUNT(*) INTO bad_count
    FROM users u JOIN locations l ON l.id = u.location_id
    WHERE u.tenant_id <> l.tenant_id;
    IF bad_count > 0 THEN RAISE EXCEPTION 'Preflight failed: % cross-tenant users.location_id rows', bad_count; END IF;

    SELECT COUNT(*) INTO bad_count
    FROM invoice_line_items li
    JOIN invoices i ON i.id = li.invoice_id
    JOIN charge_codes cc ON cc.id = li.charge_code_id
    WHERE i.tenant_id <> cc.tenant_id;
    IF bad_count > 0 THEN RAISE EXCEPTION 'Preflight failed: % cross-tenant invoice_line_items.charge_code_id rows', bad_count; END IF;

    SELECT COUNT(*) INTO bad_count
    FROM payment_invoice_links pil
    JOIN payments p ON p.id = pil.payment_id
    JOIN invoices i ON i.id = pil.invoice_id
    WHERE p.tenant_id <> i.tenant_id;
    IF bad_count > 0 THEN RAISE EXCEPTION 'Preflight failed: % cross-tenant payment_invoice_links rows', bad_count; END IF;

    SELECT COUNT(*) INTO bad_count
    FROM appointment_notes an JOIN appointments a ON a.id = an.appointment_id
    WHERE an.tenant_id <> a.tenant_id;
    IF bad_count > 0 THEN RAISE EXCEPTION 'Preflight failed: % cross-tenant appointment_notes rows', bad_count; END IF;

    SELECT COUNT(*) INTO bad_count
    FROM appt_charges ac JOIN appointments a ON a.id = ac.appointment_id
    WHERE ac.tenant_id <> a.tenant_id;
    IF bad_count > 0 THEN RAISE EXCEPTION 'Preflight failed: % cross-tenant appt_charges rows', bad_count; END IF;

    SELECT COUNT(*) INTO bad_count
    FROM customer_pictures cp JOIN customers c ON c.id = cp.customer_id
    WHERE cp.tenant_id <> c.tenant_id;
    IF bad_count > 0 THEN RAISE EXCEPTION 'Preflight failed: % cross-tenant customer_pictures rows', bad_count; END IF;
END $$;

-- ── 2. Add tenant_id to child join tables so composite FKs can enforce tenancy ──
ALTER TABLE invoice_line_items ADD COLUMN IF NOT EXISTS tenant_id UUID;
UPDATE invoice_line_items li
SET tenant_id = i.tenant_id
FROM invoices i
WHERE i.id = li.invoice_id
  AND li.tenant_id IS NULL;
ALTER TABLE invoice_line_items ALTER COLUMN tenant_id SET NOT NULL;

ALTER TABLE payment_invoice_links ADD COLUMN IF NOT EXISTS tenant_id UUID;
UPDATE payment_invoice_links pil
SET tenant_id = p.tenant_id
FROM payments p
WHERE p.id = pil.payment_id
  AND pil.tenant_id IS NULL;
ALTER TABLE payment_invoice_links ALTER COLUMN tenant_id SET NOT NULL;

-- ── 3. Unique (tenant_id, id) constraints on parent tables ──────────────────
ALTER TABLE customers      ADD CONSTRAINT uq_customers_tenant_id      UNIQUE (tenant_id, id);
ALTER TABLE resources      ADD CONSTRAINT uq_resources_tenant_id      UNIQUE (tenant_id, id);
ALTER TABLE users          ADD CONSTRAINT uq_users_tenant_id          UNIQUE (tenant_id, id);
ALTER TABLE locations      ADD CONSTRAINT uq_locations_tenant_id      UNIQUE (tenant_id, id);
ALTER TABLE visit_types    ADD CONSTRAINT uq_visit_types_tenant_id    UNIQUE (tenant_id, id);
ALTER TABLE visit_statuses ADD CONSTRAINT uq_visit_statuses_tenant_id UNIQUE (tenant_id, id);
ALTER TABLE appointments   ADD CONSTRAINT uq_appointments_tenant_id   UNIQUE (tenant_id, id);
ALTER TABLE invoices       ADD CONSTRAINT uq_invoices_tenant_id       UNIQUE (tenant_id, id);
ALTER TABLE payments       ADD CONSTRAINT uq_payments_tenant_id       UNIQUE (tenant_id, id);
ALTER TABLE charge_codes   ADD CONSTRAINT uq_charge_codes_tenant_id   UNIQUE (tenant_id, id);

-- ── 4. Helper to drop single-column FK on a (table, column) before adding composite FK ──
CREATE OR REPLACE FUNCTION pg_temp.drop_fk_on_column(p_table TEXT, p_column TEXT)
RETURNS VOID LANGUAGE plpgsql AS $$
DECLARE
    fk_name TEXT;
BEGIN
    FOR fk_name IN
        SELECT c.conname
        FROM pg_constraint c
        JOIN pg_class t ON t.oid = c.conrelid
        JOIN pg_namespace n ON n.oid = t.relnamespace
        JOIN pg_attribute a ON a.attrelid = t.oid AND a.attnum = ANY(c.conkey)
        WHERE c.contype = 'f'
          AND n.nspname = current_schema()
          AND t.relname = p_table
          AND a.attname = p_column
    LOOP
        EXECUTE format('ALTER TABLE %I DROP CONSTRAINT IF EXISTS %I', p_table, fk_name);
    END LOOP;
END $$;

-- ── 5. Replace single-column FKs with composite (tenant_id, <fk>) FKs ────────
SELECT pg_temp.drop_fk_on_column('appointments', 'customer_id');
SELECT pg_temp.drop_fk_on_column('appointments', 'resource_id');
SELECT pg_temp.drop_fk_on_column('appointments', 'staff_resource_id');
SELECT pg_temp.drop_fk_on_column('appointments', 'staff_id');
SELECT pg_temp.drop_fk_on_column('appointments', 'location_id');
SELECT pg_temp.drop_fk_on_column('appointments', 'visit_type_id');
SELECT pg_temp.drop_fk_on_column('appointments', 'visit_status_id');
SELECT pg_temp.drop_fk_on_column('appointments', 'invoice_id');
SELECT pg_temp.drop_fk_on_column('appointments', 'created_by');
SELECT pg_temp.drop_fk_on_column('appointments', 'updated_by');
SELECT pg_temp.drop_fk_on_column('appointments', 'deleted_by');

ALTER TABLE appointments
    ADD CONSTRAINT fk_appt_customer_tenant       FOREIGN KEY (tenant_id, customer_id)       REFERENCES customers(tenant_id, id),
    ADD CONSTRAINT fk_appt_resource_tenant       FOREIGN KEY (tenant_id, resource_id)       REFERENCES resources(tenant_id, id),
    ADD CONSTRAINT fk_appt_staff_res_tenant      FOREIGN KEY (tenant_id, staff_resource_id) REFERENCES users(tenant_id, id),
    ADD CONSTRAINT fk_appt_staff_tenant          FOREIGN KEY (tenant_id, staff_id)          REFERENCES users(tenant_id, id),
    ADD CONSTRAINT fk_appt_location_tenant       FOREIGN KEY (tenant_id, location_id)       REFERENCES locations(tenant_id, id),
    ADD CONSTRAINT fk_appt_visit_type_tenant     FOREIGN KEY (tenant_id, visit_type_id)     REFERENCES visit_types(tenant_id, id),
    ADD CONSTRAINT fk_appt_visit_status_tenant   FOREIGN KEY (tenant_id, visit_status_id)   REFERENCES visit_statuses(tenant_id, id),
    ADD CONSTRAINT fk_appt_invoice_tenant        FOREIGN KEY (tenant_id, invoice_id)        REFERENCES invoices(tenant_id, id),
    ADD CONSTRAINT fk_appt_created_by_tenant     FOREIGN KEY (tenant_id, created_by)        REFERENCES users(tenant_id, id),
    ADD CONSTRAINT fk_appt_updated_by_tenant     FOREIGN KEY (tenant_id, updated_by)        REFERENCES users(tenant_id, id),
    ADD CONSTRAINT fk_appt_deleted_by_tenant     FOREIGN KEY (tenant_id, deleted_by)        REFERENCES users(tenant_id, id);

SELECT pg_temp.drop_fk_on_column('invoices', 'customer_id');
SELECT pg_temp.drop_fk_on_column('invoices', 'appointment_id');
SELECT pg_temp.drop_fk_on_column('invoices', 'location_id');
SELECT pg_temp.drop_fk_on_column('invoices', 'voided_by');
SELECT pg_temp.drop_fk_on_column('invoices', 'created_by');
SELECT pg_temp.drop_fk_on_column('invoices', 'updated_by');
SELECT pg_temp.drop_fk_on_column('invoices', 'deleted_by');

ALTER TABLE invoices
    ADD CONSTRAINT fk_inv_customer_tenant        FOREIGN KEY (tenant_id, customer_id)       REFERENCES customers(tenant_id, id),
    ADD CONSTRAINT fk_inv_appointment_tenant     FOREIGN KEY (tenant_id, appointment_id)    REFERENCES appointments(tenant_id, id),
    ADD CONSTRAINT fk_inv_location_tenant        FOREIGN KEY (tenant_id, location_id)       REFERENCES locations(tenant_id, id),
    ADD CONSTRAINT fk_inv_voided_by_tenant       FOREIGN KEY (tenant_id, voided_by)         REFERENCES users(tenant_id, id),
    ADD CONSTRAINT fk_inv_created_by_tenant      FOREIGN KEY (tenant_id, created_by)        REFERENCES users(tenant_id, id),
    ADD CONSTRAINT fk_inv_updated_by_tenant      FOREIGN KEY (tenant_id, updated_by)        REFERENCES users(tenant_id, id),
    ADD CONSTRAINT fk_inv_deleted_by_tenant      FOREIGN KEY (tenant_id, deleted_by)        REFERENCES users(tenant_id, id);

SELECT pg_temp.drop_fk_on_column('invoice_line_items', 'invoice_id');
SELECT pg_temp.drop_fk_on_column('invoice_line_items', 'charge_code_id');

ALTER TABLE invoice_line_items
    ADD CONSTRAINT fk_ili_invoice_tenant         FOREIGN KEY (tenant_id, invoice_id)        REFERENCES invoices(tenant_id, id) ON DELETE CASCADE,
    ADD CONSTRAINT fk_ili_charge_code_tenant     FOREIGN KEY (tenant_id, charge_code_id)    REFERENCES charge_codes(tenant_id, id);

SELECT pg_temp.drop_fk_on_column('payments', 'customer_id');
SELECT pg_temp.drop_fk_on_column('payments', 'appointment_id');
SELECT pg_temp.drop_fk_on_column('payments', 'created_by');

ALTER TABLE payments
    ADD CONSTRAINT fk_pay_customer_tenant        FOREIGN KEY (tenant_id, customer_id)       REFERENCES customers(tenant_id, id),
    ADD CONSTRAINT fk_pay_appointment_tenant     FOREIGN KEY (tenant_id, appointment_id)    REFERENCES appointments(tenant_id, id),
    ADD CONSTRAINT fk_pay_created_by_tenant      FOREIGN KEY (tenant_id, created_by)        REFERENCES users(tenant_id, id);

SELECT pg_temp.drop_fk_on_column('payment_invoice_links', 'payment_id');
SELECT pg_temp.drop_fk_on_column('payment_invoice_links', 'invoice_id');

ALTER TABLE payment_invoice_links
    ADD CONSTRAINT fk_pil_payment_tenant         FOREIGN KEY (tenant_id, payment_id)        REFERENCES payments(tenant_id, id) ON DELETE CASCADE,
    ADD CONSTRAINT fk_pil_invoice_tenant         FOREIGN KEY (tenant_id, invoice_id)        REFERENCES invoices(tenant_id, id);

SELECT pg_temp.drop_fk_on_column('refunds', 'payment_id');
SELECT pg_temp.drop_fk_on_column('refunds', 'created_by');

ALTER TABLE refunds
    ADD CONSTRAINT fk_ref_payment_tenant         FOREIGN KEY (tenant_id, payment_id)        REFERENCES payments(tenant_id, id),
    ADD CONSTRAINT fk_ref_created_by_tenant      FOREIGN KEY (tenant_id, created_by)        REFERENCES users(tenant_id, id);

SELECT pg_temp.drop_fk_on_column('resource_schedules', 'location_id');
SELECT pg_temp.drop_fk_on_column('resource_schedules', 'created_by');

ALTER TABLE resource_schedules
    ADD CONSTRAINT fk_rs_location_tenant         FOREIGN KEY (tenant_id, location_id)       REFERENCES locations(tenant_id, id),
    ADD CONSTRAINT fk_rs_created_by_tenant       FOREIGN KEY (tenant_id, created_by)        REFERENCES users(tenant_id, id);

SELECT pg_temp.drop_fk_on_column('resources', 'location_id');
SELECT pg_temp.drop_fk_on_column('resources', 'created_by');
SELECT pg_temp.drop_fk_on_column('resources', 'updated_by');
SELECT pg_temp.drop_fk_on_column('resources', 'deleted_by');

ALTER TABLE resources
    ADD CONSTRAINT fk_res_location_tenant        FOREIGN KEY (tenant_id, location_id)       REFERENCES locations(tenant_id, id) ON DELETE CASCADE,
    ADD CONSTRAINT fk_res_created_by_tenant      FOREIGN KEY (tenant_id, created_by)        REFERENCES users(tenant_id, id),
    ADD CONSTRAINT fk_res_updated_by_tenant      FOREIGN KEY (tenant_id, updated_by)        REFERENCES users(tenant_id, id),
    ADD CONSTRAINT fk_res_deleted_by_tenant      FOREIGN KEY (tenant_id, deleted_by)        REFERENCES users(tenant_id, id);

SELECT pg_temp.drop_fk_on_column('visit_types', 'charge_code_id');
SELECT pg_temp.drop_fk_on_column('visit_types', 'created_by');
SELECT pg_temp.drop_fk_on_column('visit_types', 'updated_by');
SELECT pg_temp.drop_fk_on_column('visit_types', 'deleted_by');

ALTER TABLE visit_types
    ADD CONSTRAINT fk_vt_charge_code_tenant      FOREIGN KEY (tenant_id, charge_code_id)    REFERENCES charge_codes(tenant_id, id),
    ADD CONSTRAINT fk_vt_created_by_tenant       FOREIGN KEY (tenant_id, created_by)        REFERENCES users(tenant_id, id),
    ADD CONSTRAINT fk_vt_updated_by_tenant       FOREIGN KEY (tenant_id, updated_by)        REFERENCES users(tenant_id, id),
    ADD CONSTRAINT fk_vt_deleted_by_tenant       FOREIGN KEY (tenant_id, deleted_by)        REFERENCES users(tenant_id, id);

SELECT pg_temp.drop_fk_on_column('users', 'location_id');
SELECT pg_temp.drop_fk_on_column('users', 'created_by');
SELECT pg_temp.drop_fk_on_column('users', 'updated_by');
SELECT pg_temp.drop_fk_on_column('users', 'deleted_by');

ALTER TABLE users
    ADD CONSTRAINT fk_usr_location_tenant        FOREIGN KEY (tenant_id, location_id)       REFERENCES locations(tenant_id, id),
    ADD CONSTRAINT fk_usr_created_by_tenant      FOREIGN KEY (tenant_id, created_by)        REFERENCES users(tenant_id, id),
    ADD CONSTRAINT fk_usr_updated_by_tenant      FOREIGN KEY (tenant_id, updated_by)        REFERENCES users(tenant_id, id),
    ADD CONSTRAINT fk_usr_deleted_by_tenant      FOREIGN KEY (tenant_id, deleted_by)        REFERENCES users(tenant_id, id);

SELECT pg_temp.drop_fk_on_column('appointment_notes', 'appointment_id');
SELECT pg_temp.drop_fk_on_column('appointment_notes', 'created_by');
SELECT pg_temp.drop_fk_on_column('appointment_notes', 'updated_by');

ALTER TABLE appointment_notes
    ADD CONSTRAINT fk_an_appointment_tenant      FOREIGN KEY (tenant_id, appointment_id)    REFERENCES appointments(tenant_id, id) ON DELETE CASCADE,
    ADD CONSTRAINT fk_an_created_by_tenant       FOREIGN KEY (tenant_id, created_by)        REFERENCES users(tenant_id, id),
    ADD CONSTRAINT fk_an_updated_by_tenant       FOREIGN KEY (tenant_id, updated_by)        REFERENCES users(tenant_id, id);

SELECT pg_temp.drop_fk_on_column('appt_charges', 'appointment_id');

ALTER TABLE appt_charges
    ADD CONSTRAINT fk_ac_appointment_tenant      FOREIGN KEY (tenant_id, appointment_id)    REFERENCES appointments(tenant_id, id) ON DELETE CASCADE;

SELECT pg_temp.drop_fk_on_column('customer_pictures', 'customer_id');

ALTER TABLE customer_pictures
    ADD CONSTRAINT fk_cp_customer_tenant         FOREIGN KEY (tenant_id, customer_id)       REFERENCES customers(tenant_id, id) ON DELETE CASCADE;

-- ── 6. Trigger enforcement for polymorphic resource_schedules.entity_id ──────
CREATE OR REPLACE FUNCTION validate_resource_schedule_tenant()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.entity_type = 'RESOURCE' THEN
        IF NOT EXISTS (
            SELECT 1 FROM resources r
            WHERE r.id = NEW.entity_id AND r.tenant_id = NEW.tenant_id
        ) THEN
            RAISE EXCEPTION 'Resource % does not belong to tenant %', NEW.entity_id, NEW.tenant_id;
        END IF;
    ELSIF NEW.entity_type = 'STAFF' THEN
        IF NOT EXISTS (
            SELECT 1 FROM users u
            WHERE u.id = NEW.entity_id AND u.tenant_id = NEW.tenant_id
        ) THEN
            RAISE EXCEPTION 'Staff user % does not belong to tenant %', NEW.entity_id, NEW.tenant_id;
        END IF;
    END IF;
    RETURN NEW;
END $$;

DROP TRIGGER IF EXISTS trg_validate_resource_schedule_tenant ON resource_schedules;
CREATE TRIGGER trg_validate_resource_schedule_tenant
    BEFORE INSERT OR UPDATE ON resource_schedules
    FOR EACH ROW EXECUTE FUNCTION validate_resource_schedule_tenant();
