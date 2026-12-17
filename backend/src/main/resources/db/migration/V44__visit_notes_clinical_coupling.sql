-- V44: Clinical Visit Notes restructuring & tight (tenant_id, appointment_id, customer_id) coupling

ALTER TABLE appointment_notes
    ADD COLUMN IF NOT EXISTS customer_id      BIGINT,
    ADD COLUMN IF NOT EXISTS history          TEXT,
    ADD COLUMN IF NOT EXISTS additional_notes TEXT;

UPDATE appointment_notes an
SET customer_id = a.customer_id
FROM appointments a
WHERE a.id = an.appointment_id
  AND a.tenant_id = an.tenant_id
  AND an.customer_id IS NULL;

-- Preserve any historical SOAP text into the new History / Additional Notes fields
UPDATE appointment_notes
SET history = COALESCE(history, subjective),
    additional_notes = COALESCE(
        additional_notes,
        CASE
            WHEN plan IS NOT NULL AND btrim(plan) <> '' AND products_used IS NOT NULL AND btrim(products_used) <> ''
                THEN plan || E'\n' || products_used
            WHEN plan IS NOT NULL AND btrim(plan) <> ''
                THEN plan
            ELSE products_used
        END
    );

ALTER TABLE appointment_notes
    ALTER COLUMN customer_id SET NOT NULL;

ALTER TABLE appt_charges
    ADD COLUMN IF NOT EXISTS customer_id BIGINT;

UPDATE appt_charges ac
SET customer_id = a.customer_id
FROM appointments a
WHERE a.id = ac.appointment_id
  AND a.tenant_id = ac.tenant_id
  AND ac.customer_id IS NULL;

ALTER TABLE appt_charges
    ALTER COLUMN customer_id SET NOT NULL;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'uq_appointments_tenant_id_customer'
          AND conrelid = 'appointments'::regclass
    ) THEN
        ALTER TABLE appointments
            ADD CONSTRAINT uq_appointments_tenant_id_customer
            UNIQUE (tenant_id, id, customer_id);
    END IF;
END$$;

ALTER TABLE appointment_notes DROP CONSTRAINT IF EXISTS fk_an_customer_tenant;
ALTER TABLE appointment_notes
    ADD CONSTRAINT fk_an_customer_tenant
    FOREIGN KEY (tenant_id, customer_id) REFERENCES customers(tenant_id, id);

ALTER TABLE appointment_notes DROP CONSTRAINT IF EXISTS fk_an_appointment_customer_tenant;
ALTER TABLE appointment_notes
    ADD CONSTRAINT fk_an_appointment_customer_tenant
    FOREIGN KEY (tenant_id, appointment_id, customer_id)
    REFERENCES appointments(tenant_id, id, customer_id) ON DELETE CASCADE;

ALTER TABLE appt_charges DROP CONSTRAINT IF EXISTS fk_ac_customer_tenant;
ALTER TABLE appt_charges
    ADD CONSTRAINT fk_ac_customer_tenant
    FOREIGN KEY (tenant_id, customer_id) REFERENCES customers(tenant_id, id);

ALTER TABLE appt_charges DROP CONSTRAINT IF EXISTS fk_ac_appointment_customer_tenant;
ALTER TABLE appt_charges
    ADD CONSTRAINT fk_ac_appointment_customer_tenant
    FOREIGN KEY (tenant_id, appointment_id, customer_id)
    REFERENCES appointments(tenant_id, id, customer_id) ON DELETE CASCADE;

CREATE INDEX IF NOT EXISTS idx_appt_notes_tenant_customer
    ON appointment_notes(tenant_id, customer_id);

CREATE INDEX IF NOT EXISTS idx_appt_charges_tenant_customer
    ON appt_charges(tenant_id, customer_id);
