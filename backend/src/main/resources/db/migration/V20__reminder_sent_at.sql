-- V20: Add reminder_sent_at timestamp tracking to appointments table

ALTER TABLE appointments ADD COLUMN IF NOT EXISTS reminder_sent_at TIMESTAMPTZ;
