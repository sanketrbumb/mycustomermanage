# YourOwnCRM ICD-10 diagnosis search

## What was added

- `V51__icd10_diagnosis_search.sql`: shared FY2027 ICD-10 catalog, alias table and tenant-bound appointment-note diagnosis table.
- `V52__icd10_code_validity_dates.sql`: adds `start_date` and `expiry_date` to the shared catalog. FY2027 entries are valid from 2026-10-01 through 2027-09-30.
- `src/main/resources/icd10/icd10_fy2027_classified.csv`: 74,114 FY2027 code records derived from the supplied workbook and chapter taxonomy.
- `DiagnosisCatalogImporter`: imports the CSV into PostgreSQL after Flyway runs. It skips re-import when 70,000+ FY2027 rows are already present. Disable with `APP_DIAGNOSIS_CATALOG_IMPORT_ENABLED=false` if you manage the catalog externally.
- `DiagnosisSearchService`: exact alias first, then Elasticsearch if configured, otherwise PostgreSQL full-text/description fallback. All search paths filter by the appointment visit date and the code validity interval.
- `DiagnosisController`: search and appointment-note diagnosis read/write APIs. Tenant ID and user ID come from the JWT; appointment and patient ownership are checked server-side.
- Angular visit-notes page: diagnosis autocomplete, candidate selection, structured diagnoses list and save/load with the visit note.

## PostgreSQL

Flyway applies V51 and V52 automatically. On first application startup, the catalog importer loads the bundled CSV into `icd10_code_reference`, then seeds the initial conditional aliases (HTN, hypertension and high blood pressure -> I10). This first startup will take longer while 74k reference rows are inserted.

The global code catalog is shared/read-only. Its `start_date` and `expiry_date` columns define the inclusive date interval during which a code is valid. FY2027 records use 2026-10-01 through 2027-09-30. Search requires `appointmentId`; the backend retrieves the appointment date within the authenticated tenant and filters all alias, Elasticsearch and PostgreSQL results against that date. Diagnosis selections are stored in `appointment_note_diagnoses` with tenant, appointment, note and patient IDs. The API does not trust tenant IDs sent by the browser.

## Elasticsearch (recommended for production search)

The application uses Elasticsearch when `APP_DIAGNOSIS_ELASTICSEARCH_URL` is configured. It retains PostgreSQL full-text search as a fallback if Elasticsearch is not configured or temporarily unavailable.

1. Start a compatible Elasticsearch 8.x cluster reachable by the backend.
2. Load the FY2027 catalog and create the `icd10-cm-current` read alias:

```bash
export ELASTICSEARCH_URL=http://localhost:9200
python3 backend/scripts/load-icd10-elasticsearch.py
```

3. Configure the backend:

```bash
APP_DIAGNOSIS_ELASTICSEARCH_URL=http://localhost:9200
APP_DIAGNOSIS_ELASTICSEARCH_INDEX=icd10-cm-current
```

For a production refresh, use a new versioned index name (for example `icd10-cm-fy2027-r2`) via `ICD10_INDEX`, load and validate it, then move the alias. Avoid deleting the currently aliased index during a live refresh.

The alias dictionary currently lives in PostgreSQL, not in Elasticsearch. This makes exact alias matching easy to curate and keeps tenant-specific aliases scoped. Add reviewed alias records to `diagnosis_alias`; do not infer or auto-create medical aliases from free text.

## APIs

- `GET /api/diagnoses/search?q=HTN&appointmentId=123&limit=10` (the backend obtains the visit date from the tenant-owned appointment; expired/not-yet-valid codes are excluded).
- `GET /api/appointments/{appointmentId}/diagnoses`
- `PUT /api/appointments/{appointmentId}/diagnoses`

The visit notes page calls these APIs automatically. The Assessment section displays selected ICD-10 diagnoses in a table, followed by a separate free-text assessment field. It saves the note first, then charges and selected diagnoses. A provider must explicitly select a candidate; search never writes a diagnosis by itself.

## Important coding limitations

The attached PDF is the FY2026 Official Guidelines, while the attached code workbook is FY2027. The PDF supplies chapter organization and general coding rules, not the full FY2027 Alphabetic Index or Tabular List. This module is a search and candidate-selection aid, not a certified autonomous coding engine. Before production coding/billing use, reconcile the catalog against the official FY2027 Alphabetic Index and Tabular List and add code-level inclusion/exclusion/sequencing metadata. Alias mappings such as HTN -> I10 are marked conditional and require provider review.
