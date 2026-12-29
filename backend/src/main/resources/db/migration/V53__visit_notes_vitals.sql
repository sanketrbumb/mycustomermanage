-- V53: Add Patient Vitals fields to appointment_notes
ALTER TABLE appointment_notes
    ADD COLUMN IF NOT EXISTS height_in      NUMERIC(6,2),
    ADD COLUMN IF NOT EXISTS weight_lb      NUMERIC(6,2),
    ADD COLUMN IF NOT EXISTS temperature_f  NUMERIC(5,2),
    ADD COLUMN IF NOT EXISTS blood_pressure VARCHAR(32),
    ADD COLUMN IF NOT EXISTS so2            VARCHAR(16),
    ADD COLUMN IF NOT EXISTS bmi            NUMERIC(6,2);
