-- FY2027 ICD-10-CM codes are valid for the fiscal-year interval shown below.
-- Future annual catalog imports should supply their own validity interval.
ALTER TABLE icd10_code_reference
    ADD COLUMN IF NOT EXISTS start_date DATE,
    ADD COLUMN IF NOT EXISTS expiry_date DATE;

UPDATE icd10_code_reference
SET start_date = DATE '2026-10-01',
    expiry_date = DATE '2027-09-30'
WHERE source_fiscal_year = 'FY2027'
  AND (start_date IS NULL OR expiry_date IS NULL);

ALTER TABLE icd10_code_reference
    ALTER COLUMN start_date SET NOT NULL,
    ALTER COLUMN expiry_date SET NOT NULL;

CREATE INDEX IF NOT EXISTS idx_icd10_reference_validity
    ON icd10_code_reference(start_date, expiry_date);

ALTER TABLE icd10_code_reference
    ADD CONSTRAINT ck_icd10_reference_validity_dates
    CHECK (expiry_date >= start_date);
