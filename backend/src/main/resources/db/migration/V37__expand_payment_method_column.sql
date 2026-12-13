-- Expand payment method to accommodate Stripe payment method enum values.
ALTER TABLE public.payments
    ALTER COLUMN method TYPE VARCHAR(30);
