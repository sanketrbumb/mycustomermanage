-- V45: Add Allergies/Reaction clinical field to appointment_notes

ALTER TABLE appointment_notes
    ADD COLUMN IF NOT EXISTS allergies_reaction TEXT;
