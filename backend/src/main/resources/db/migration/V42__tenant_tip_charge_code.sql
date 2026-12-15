-- V42: Configure tenant-level Charge Code for Tips in Payment Settings

ALTER TABLE tenants
    ADD COLUMN IF NOT EXISTS tip_charge_code_id BIGINT;

ALTER TABLE tenants DROP CONSTRAINT IF EXISTS fk_tenants_tip_charge_code_tenant;
ALTER TABLE tenants
    ADD CONSTRAINT fk_tenants_tip_charge_code_tenant
    FOREIGN KEY (id, tip_charge_code_id) REFERENCES charge_codes(tenant_id, id)
    ON DELETE SET NULL (tip_charge_code_id);
