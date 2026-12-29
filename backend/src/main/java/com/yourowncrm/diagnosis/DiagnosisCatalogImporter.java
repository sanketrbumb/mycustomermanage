package com.yourowncrm.diagnosis;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.Month;
import java.util.ArrayList;
import java.util.List;

@Component
public class DiagnosisCatalogImporter implements CommandLineRunner {
    private final JdbcTemplate jdbc;
    private final ResourceLoader resourceLoader;
    private final boolean enabled;

    public DiagnosisCatalogImporter(JdbcTemplate jdbc, ResourceLoader resourceLoader,
            @Value("${app.diagnosis.catalog-import.enabled:true}") boolean enabled) {
        this.jdbc = jdbc;
        this.resourceLoader = resourceLoader;
        this.enabled = enabled;
    }

    @Override
    @Transactional
    public void run(String... args) throws Exception {
        if (!enabled) return;
        Integer existing = jdbc.queryForObject(
                "SELECT count(*) FROM icd10_code_reference WHERE source_fiscal_year='FY2027'", Integer.class);
        if (existing != null && existing >= 70000) {
            seedAliases();
            return;
        }

        Resource resource = resourceLoader.getResource("classpath:icd10/icd10_fy2027_classified.csv");
        if (!resource.exists()) {
            throw new IllegalStateException("ICD-10 FY2027 catalog resource is missing.");
        }
        String sql = """
            INSERT INTO icd10_code_reference
              (code, display_code, short_description, long_description, chapter_number,
               chapter_name, chapter_range, category_code, nf_exclusion, source_fiscal_year, source_format_review, start_date, expiry_date, is_chronic)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT (code) DO UPDATE SET
              display_code=EXCLUDED.display_code,
              short_description=EXCLUDED.short_description,
              long_description=EXCLUDED.long_description,
              chapter_number=EXCLUDED.chapter_number,
              chapter_name=EXCLUDED.chapter_name,
              chapter_range=EXCLUDED.chapter_range,
              category_code=EXCLUDED.category_code,
              nf_exclusion=EXCLUDED.nf_exclusion,
              source_fiscal_year=EXCLUDED.source_fiscal_year,
              source_format_review=EXCLUDED.source_format_review,
              start_date=EXCLUDED.start_date,
              expiry_date=EXCLUDED.expiry_date,
              is_chronic=EXCLUDED.is_chronic
            """;
        try (InputStreamReader reader = new InputStreamReader(resource.getInputStream(), StandardCharsets.UTF_8);
             CSVParser parser = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).build().parse(reader)) {
            List<Object[]> batch = new ArrayList<>(1000);
            for (CSVRecord r : parser) {
                batch.add(new Object[]{r.get("code"), r.get("display_code"), r.get("short_description"),
                        r.get("long_description"), Integer.valueOf(r.get("chapter_number")), r.get("chapter_name"),
                        r.get("chapter_range"), blankToNull(r.get("category_code")),
                        Boolean.parseBoolean(r.get("nf_exclusion")), r.get("source_fiscal_year"),
                        Boolean.parseBoolean(r.get("source_format_review")),
                        fiscalYearStart(r.get("source_fiscal_year")), fiscalYearEnd(r.get("source_fiscal_year")),
                        DiagnosisSearchService.isChronicCode(r.get("code"), r.get("short_description"), r.get("long_description"))});
                if (batch.size() == 1000) {
                    jdbc.batchUpdate(sql, batch);
                    batch.clear();
                }
            }
            if (!batch.isEmpty()) jdbc.batchUpdate(sql, batch);
        }
        seedAliases();
    }

    private LocalDate fiscalYearStart(String fiscalYear) {
        int year = Integer.parseInt(fiscalYear.replace("FY", ""));
        return LocalDate.of(year - 1, Month.OCTOBER, 1);
    }

    private LocalDate fiscalYearEnd(String fiscalYear) {
        int year = Integer.parseInt(fiscalYear.replace("FY", ""));
        return LocalDate.of(year, Month.SEPTEMBER, 30);
    }

    private String blankToNull(String value) { return value == null || value.isBlank() ? null : value; }

    private void seedAliases() {
        jdbc.update("""
            INSERT INTO diagnosis_alias (tenant_id, normalized_alias, display_alias, code, alias_type,
                match_scope, requires_context, notes)
            SELECT NULL, v.alias, v.display_alias, v.code, v.alias_type, 'candidate_only', TRUE, v.notes
            FROM (VALUES
              ('htn','HTN','I10','ABBREVIATION','Common shorthand. Confirm documented type and associated conditions; do not assume essential hypertension when secondary, pulmonary, pregnancy-related, or hypertensive heart/kidney disease is documented.'),
              ('hypertension','Hypertension','I10','CLINICAL_SYNONYM','Conditional candidate only; evaluate documented type and associated conditions.'),
              ('high blood pressure','High blood pressure','I10','LAY_SYNONYM','Conditional candidate only; documented diagnosis must support I10.')
            ) AS v(alias, display_alias, code, alias_type, notes)
            WHERE EXISTS (SELECT 1 FROM icd10_code_reference c WHERE c.code=v.code)
            ON CONFLICT DO NOTHING
            """);
    }
}
