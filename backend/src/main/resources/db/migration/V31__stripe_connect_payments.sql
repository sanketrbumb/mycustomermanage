-- Stripe Connect accounts and durable webhook deduplication.
-- Customer payments are direct charges on the tenant's connected account;
-- platform subscription billing remains in vendor_customer_id/vendor_subscription_id.
ALTER TABLE tenants
    ADD COLUMN stripe_account_id VARCHAR(100),
    ADD COLUMN stripe_charges_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN stripe_payouts_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN stripe_details_submitted BOOLEAN NOT NULL DEFAULT FALSE;

CREATE UNIQUE INDEX uq_tenants_stripe_account_id
    ON tenants(stripe_account_id) WHERE stripe_account_id IS NOT NULL;

CREATE TABLE stripe_webhook_events (
    id BIGSERIAL PRIMARY KEY,
    event_id VARCHAR(120) NOT NULL UNIQUE,
    event_type VARCHAR(120) NOT NULL,
    connected_account_id VARCHAR(100),
    processed_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Persist processor reference on payments. Existing manual payments remain unchanged.
ALTER TABLE payments
    ADD COLUMN processor VARCHAR(30),
    ADD COLUMN processor_payment_intent_id VARCHAR(100);

CREATE UNIQUE INDEX uq_payments_tenant_stripe_intent
    ON payments(tenant_id, processor_payment_intent_id)
    WHERE processor_payment_intent_id IS NOT NULL;
