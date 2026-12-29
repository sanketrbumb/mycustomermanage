-- V54: Introduce 'Regular Notes' visit note type, reason_for_visit field, and chronic ICD-10 indicator

INSERT INTO visit_note_types (code, name, description, is_default, active, sort_order)
VALUES (
    'REGULAR',
    'Regular Notes',
    'Concise clinical visit note with Reason for Visit, Allergies, Vitals, Treatment, and Charges.',
    FALSE,
    TRUE,
    2
)
ON CONFLICT (code) DO UPDATE SET
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    active = TRUE;

ALTER TABLE appointment_notes
    ADD COLUMN IF NOT EXISTS reason_for_visit TEXT;

ALTER TABLE icd10_code_reference
    ADD COLUMN IF NOT EXISTS is_chronic BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE appointment_note_diagnoses
    ADD COLUMN IF NOT EXISTS is_chronic BOOLEAN NOT NULL DEFAULT FALSE;

-- Classify chronic ICD-10 conditions (explicit 'chronic' descriptions and major chronic disease categories)
UPDATE icd10_code_reference
SET is_chronic = TRUE
WHERE is_chronic = FALSE
  AND (
      (
          (long_description ~* '\mchronic\M' OR short_description ~* '\mchronic\M')
          AND long_description !~* '\m(non|not)[ -]?chronic\M'
      )
      OR code ~ '^(E0[123]|E0[89]|E1[013]|E66|E78|F0[123]|F20|F25|F31|F33|F411|G20|G30|G35|G40|G43|G6[0123]|I1[012356]|I25|I48|I50|I70|I73|J4[0-7]|J84|M0[56]|M1[056789]|M32|M797|M8[01]|N18|B20|C[0-9]{2}|D5[67])'
  );

UPDATE appointment_note_diagnoses d
SET is_chronic = c.is_chronic
FROM icd10_code_reference c
WHERE c.code = d.code
  AND d.is_chronic <> c.is_chronic;
