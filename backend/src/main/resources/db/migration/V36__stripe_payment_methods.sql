-- Separate Stripe payment methods from external Credit/Debit Card payments.
ALTER TYPE payment_method ADD VALUE IF NOT EXISTS 'STRIPE_ONLINE';
ALTER TYPE payment_method ADD VALUE IF NOT EXISTS 'STRIPE_TERMINAL';
