-- V49: Tenant-scoped Insurances master list & Customer Subscriber Insurances

CREATE TABLE IF NOT EXISTS insurances (
    id          BIGSERIAL    PRIMARY KEY,
    tenant_id   UUID         NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    name        VARCHAR(160) NOT NULL,
    address1    VARCHAR(200),
    address2    VARCHAR(200),
    city        VARCHAR(100),
    state       VARCHAR(10),
    zip         VARCHAR(20),
    payer_id    VARCHAR(60),
    plan_type   VARCHAR(10)  NOT NULL CHECK (plan_type IN ('CI', 'MC', 'MB')),
    active      BOOLEAN      NOT NULL DEFAULT TRUE,
    created_by  BIGINT,
    updated_by  BIGINT,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_insurances_tenant_id_id UNIQUE (tenant_id, id),
    CONSTRAINT fk_insurances_created_by_tenant
        FOREIGN KEY (tenant_id, created_by) REFERENCES users(tenant_id, id) ON DELETE SET NULL (created_by),
    CONSTRAINT fk_insurances_updated_by_tenant
        FOREIGN KEY (tenant_id, updated_by) REFERENCES users(tenant_id, id) ON DELETE SET NULL (updated_by)
);

CREATE INDEX IF NOT EXISTS idx_insurances_tenant_name
    ON insurances(tenant_id, lower(name));

DROP TRIGGER IF EXISTS trg_insurances_updated_at ON insurances;
CREATE TRIGGER trg_insurances_updated_at
    BEFORE UPDATE ON insurances
    FOR EACH ROW EXECUTE FUNCTION set_updated_at_timestamp();

CREATE TABLE IF NOT EXISTS customer_insurances (
    id                  BIGSERIAL      PRIMARY KEY,
    tenant_id           UUID           NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    customer_id         BIGINT         NOT NULL,
    insurance_id        BIGINT         NOT NULL,
    subscriber_id       VARCHAR(80)    NOT NULL,
    group_id            VARCHAR(80),
    coverage_start_date DATE,
    coverage_end_date   DATE,
    copay               NUMERIC(10, 2) NOT NULL DEFAULT 0.00 CHECK (copay >= 0),
    active              BOOLEAN        NOT NULL DEFAULT TRUE,
    created_by          BIGINT,
    updated_by          BIGINT,
    created_at          TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    updated_at          TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_customer_insurances_customer_tenant
        FOREIGN KEY (tenant_id, customer_id) REFERENCES customers(tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_customer_insurances_insurance_tenant
        FOREIGN KEY (tenant_id, insurance_id) REFERENCES insurances(tenant_id, id) ON DELETE RESTRICT,
    CONSTRAINT fk_customer_insurances_created_by_tenant
        FOREIGN KEY (tenant_id, created_by) REFERENCES users(tenant_id, id) ON DELETE SET NULL (created_by),
    CONSTRAINT fk_customer_insurances_updated_by_tenant
        FOREIGN KEY (tenant_id, updated_by) REFERENCES users(tenant_id, id) ON DELETE SET NULL (updated_by)
);

CREATE INDEX IF NOT EXISTS idx_customer_insurances_tenant_customer
    ON customer_insurances(tenant_id, customer_id);

DROP TRIGGER IF EXISTS trg_customer_insurances_updated_at ON customer_insurances;
CREATE TRIGGER trg_customer_insurances_updated_at
    BEFORE UPDATE ON customer_insurances
    FOR EACH ROW EXECUTE FUNCTION set_updated_at_timestamp();
