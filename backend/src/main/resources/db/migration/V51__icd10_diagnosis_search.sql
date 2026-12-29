-- Shared, read-only ICD-10 reference data. This is not tenant-owned data.
CREATE TABLE IF NOT EXISTS icd10_code_reference (
    code VARCHAR(12) PRIMARY KEY,
    display_code VARCHAR(12) NOT NULL,
    short_description TEXT NOT NULL,
    long_description TEXT NOT NULL,
    chapter_number SMALLINT NOT NULL,
    chapter_name VARCHAR(180) NOT NULL,
    chapter_range VARCHAR(100),
    category_code VARCHAR(5),
    nf_exclusion BOOLEAN NOT NULL DEFAULT FALSE,
    source_fiscal_year VARCHAR(8) NOT NULL,
    source_format_review BOOLEAN NOT NULL DEFAULT FALSE,
    search_vector TSVECTOR GENERATED ALWAYS AS (
        to_tsvector('english', coalesce(short_description,'') || ' ' || coalesce(long_description,''))
    ) STORED
);
CREATE INDEX IF NOT EXISTS idx_icd10_reference_search ON icd10_code_reference USING GIN(search_vector);
CREATE INDEX IF NOT EXISTS idx_icd10_reference_chapter ON icd10_code_reference(chapter_number);
CREATE INDEX IF NOT EXISTS idx_icd10_reference_short ON icd10_code_reference USING GIN(to_tsvector('english', short_description));

CREATE TABLE IF NOT EXISTS diagnosis_alias (
    id BIGSERIAL PRIMARY KEY,
    tenant_id UUID NULL,
    normalized_alias VARCHAR(180) NOT NULL,
    display_alias VARCHAR(180) NOT NULL,
    code VARCHAR(12) NOT NULL REFERENCES icd10_code_reference(code),
    alias_type VARCHAR(40) NOT NULL,
    match_scope VARCHAR(30) NOT NULL DEFAULT 'candidate_only',
    requires_context BOOLEAN NOT NULL DEFAULT TRUE,
    review_status VARCHAR(20) NOT NULL DEFAULT 'APPROVED',
    notes TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_diagnosis_alias_scope UNIQUE (tenant_id, normalized_alias, code)
);
CREATE INDEX IF NOT EXISTS idx_diagnosis_alias_lookup ON diagnosis_alias(normalized_alias);
CREATE UNIQUE INDEX IF NOT EXISTS uq_diagnosis_alias_global ON diagnosis_alias(normalized_alias, code) WHERE tenant_id IS NULL;
CREATE INDEX IF NOT EXISTS idx_diagnosis_alias_tenant ON diagnosis_alias(tenant_id);

-- A structured diagnosis is linked to the same appointment/patient/tenant as its note.
CREATE TABLE IF NOT EXISTS appointment_note_diagnoses (
    id BIGSERIAL PRIMARY KEY,
    tenant_id UUID NOT NULL,
    appointment_id BIGINT NOT NULL,
    appointment_note_id BIGINT NOT NULL REFERENCES appointment_notes(id) ON DELETE CASCADE,
    customer_id BIGINT NOT NULL,
    code VARCHAR(12) NOT NULL REFERENCES icd10_code_reference(code),
    description_snapshot TEXT NOT NULL,
    original_text VARCHAR(500),
    match_type VARCHAR(40) NOT NULL DEFAULT 'DESCRIPTION',
    source_fiscal_year VARCHAR(8) NOT NULL DEFAULT 'FY2027',
    selected_by BIGINT,
    selected_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_note_diagnosis UNIQUE (tenant_id, appointment_note_id, code)
);
CREATE INDEX IF NOT EXISTS idx_note_diagnosis_patient ON appointment_note_diagnoses(tenant_id, customer_id, selected_at DESC);
CREATE INDEX IF NOT EXISTS idx_note_diagnosis_appointment ON appointment_note_diagnoses(tenant_id, appointment_id);

