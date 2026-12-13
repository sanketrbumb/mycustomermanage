-- V37: Add Pending visit status and link reminder templates to appointment visit statuses

INSERT INTO visit_statuses (tenant_id, name, sort_order, is_terminal, is_chargeable, color_hex)
SELECT t.id, 'Pending', 1, FALSE, TRUE, '#ffffff'
FROM tenants t
WHERE NOT EXISTS (
    SELECT 1 FROM visit_statuses vs
    WHERE vs.tenant_id = t.id AND LOWER(vs.name) = 'pending'
)
ON CONFLICT (tenant_id, name) DO NOTHING;

ALTER TABLE reminder_templates
    ADD COLUMN IF NOT EXISTS visit_status_id BIGINT;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'fk_reminder_template_visit_status_tenant'
    ) THEN
        ALTER TABLE reminder_templates
            ADD CONSTRAINT fk_reminder_template_visit_status_tenant
            FOREIGN KEY (tenant_id, visit_status_id)
            REFERENCES visit_statuses(tenant_id, id);
    END IF;
END $$;
