-- Each tenant explicitly opts in to accepting payments through its Stripe Connect account.
ALTER TABLE tenants
    ADD COLUMN stripe_enabled BOOLEAN NOT NULL DEFAULT FALSE;
