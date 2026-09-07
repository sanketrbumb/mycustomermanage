-- V19: Add timing fields for appointment reminder lead time scheduling

ALTER TABLE reminder_templates ADD COLUMN IF NOT EXISTS timing_value INTEGER NOT NULL DEFAULT 24;
ALTER TABLE reminder_templates ADD COLUMN IF NOT EXISTS timing_unit VARCHAR(10) NOT NULL DEFAULT 'HOURS';
