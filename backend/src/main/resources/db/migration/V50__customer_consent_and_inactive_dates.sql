-- V50: Capture consent signed date and customer inactive date

ALTER TABLE customers
    ADD COLUMN IF NOT EXISTS consent_signed_date DATE,
    ADD COLUMN IF NOT EXISTS inactive_date DATE;
