package com.yourowncrm.diagnosis;

import com.fasterxml.jackson.databind.JsonNode;
import com.yourowncrm.diagnosis.DiagnosisDtos.DiagnosisResult;
import com.yourowncrm.diagnosis.DiagnosisDtos.SearchResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class DiagnosisSearchService {
    private final JdbcTemplate jdbc;
    private final RestClient elasticsearch;
    private final String indexName;

    public DiagnosisSearchService(JdbcTemplate jdbc, RestClient.Builder builder,
            @Value("${app.diagnosis.elasticsearch-url:}") String elasticsearchUrl,
            @Value("${app.diagnosis.elasticsearch-index:icd10-cm-current}") String indexName) {
        this.jdbc = jdbc;
        this.elasticsearch = elasticsearchUrl == null || elasticsearchUrl.isBlank()
                ? null : builder.baseUrl(elasticsearchUrl).build();
        this.indexName = indexName;
    }

    public SearchResponse search(String rawQuery, int requestedLimit, java.util.UUID tenantId, LocalDate visitDate) {
        String query = normalize(rawQuery);
        int limit = Math.max(1, Math.min(requestedLimit, 20));
        if (query.isBlank()) return new SearchResponse(query, List.of(), true, "FY2027");

        LinkedHashMap<String, DiagnosisResult> results = new LinkedHashMap<>();
        addAll(results, findAliases(query, tenantId, visitDate), limit);

        List<DiagnosisResult> descriptionHits = searchElasticsearch(query, limit, visitDate);
        if (descriptionHits == null || descriptionHits.isEmpty()) descriptionHits = searchPostgres(query, limit, visitDate);
        addAll(results, descriptionHits, limit);

        return new SearchResponse(rawQuery == null ? "" : rawQuery.trim(),
                List.copyOf(results.values()), true, "FY2027");
    }

    private List<DiagnosisResult> findAliases(String q, java.util.UUID tenantId, LocalDate visitDate) {
        String sql = """
            SELECT c.code, c.display_code, c.short_description, c.long_description,
                   c.chapter_number, c.chapter_name, a.requires_context, a.display_alias, c.start_date, c.expiry_date, c.is_chronic
            FROM diagnosis_alias a
            JOIN icd10_code_reference c ON c.code=a.code
            WHERE a.normalized_alias=? AND a.review_status='APPROVED'
              AND (a.tenant_id IS NULL OR a.tenant_id=?)
              AND c.start_date <= ? AND (c.expiry_date IS NULL OR c.expiry_date >= ?)
            ORDER BY CASE WHEN a.tenant_id IS NULL THEN 1 ELSE 0 END, a.id
            LIMIT 10
            """;
        return jdbc.query(sql, (rs, row) -> new DiagnosisResult(
                rs.getString("code"), rs.getString("display_code"), rs.getString("short_description"),
                rs.getString("long_description"), rs.getInt("chapter_number"), rs.getString("chapter_name"),
                "ALIAS", rs.getBoolean("requires_context"),
                "Alias match: " + rs.getString("display_alias"), rs.getDate("start_date").toLocalDate(),
                rs.getDate("expiry_date") == null ? null : rs.getDate("expiry_date").toLocalDate(),
                rs.getBoolean("is_chronic")), q, tenantId, visitDate, visitDate);
    }

    private List<DiagnosisResult> searchElasticsearch(String q, int limit, LocalDate visitDate) {
        if (elasticsearch == null) return null;
        try {
            String codeQuery = q.replace(".", "").replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
            Map<String, Object> body = Map.of(
                "size", limit,
                "query", Map.of("bool", Map.of("filter", List.of(
                    Map.of("range", Map.of("start_date", Map.of("lte", visitDate.toString()))),
                    Map.of("range", Map.of("expiry_date", Map.of("gte", visitDate.toString())))
                ), "should", List.of(
                    Map.of("term", Map.of("code", Map.of("value", codeQuery, "boost", 12))),
                    Map.of("match_phrase", Map.of("short_description", Map.of("query", q, "boost", 7))),
                    Map.of("match_phrase", Map.of("long_description", Map.of("query", q, "boost", 5))),
                    Map.of("multi_match", Map.of("query", q,
                        "fields", List.of("short_description^4", "long_description^3", "search_text"),
                        "type", "best_fields", "fuzziness", "AUTO"))
                ), "minimum_should_match", 1))
            );
            JsonNode response = elasticsearch.post().uri("/{index}/_search", indexName)
                    .body(body).retrieve().body(JsonNode.class);
            JsonNode hits = response == null ? null : response.path("hits").path("hits");
            if (hits == null || !hits.isArray()) return List.of();
            List<DiagnosisResult> out = new ArrayList<>();
            for (JsonNode hit : hits) {
                JsonNode s = hit.path("_source");
                out.add(new DiagnosisResult(s.path("code").asText(), s.path("display_code").asText(),
                    s.path("short_description").asText(), s.path("long_description").asText(),
                    s.path("chapter_number").asInt(), s.path("chapter_name").asText(),
                    "DESCRIPTION", false, "Elasticsearch description match",
                    LocalDate.parse(s.path("start_date").asText()), LocalDate.parse(s.path("expiry_date").asText()),
                    s.path("is_chronic").asBoolean(false) || isChronicCode(s.path("code").asText(), s.path("short_description").asText(), s.path("long_description").asText())));
            }
            return out;
        } catch (Exception ex) {
            // Keep the CRM available if Elasticsearch is temporarily unavailable; PostgreSQL is the fallback.
            return null;
        }
    }

    private List<DiagnosisResult> searchPostgres(String q, int limit, LocalDate visitDate) {
        String codeQuery = q.replace(".", "").replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
        String sql = """
            SELECT code, display_code, short_description, long_description, chapter_number, chapter_name, start_date, expiry_date, is_chronic
            FROM icd10_code_reference
            WHERE start_date <= ? AND (expiry_date IS NULL OR expiry_date >= ?)
              AND (code=?
               OR search_vector @@ plainto_tsquery('english', ?)
               OR lower(short_description) LIKE lower(?)
               OR lower(long_description) LIKE lower(?))
            ORDER BY CASE WHEN code=? THEN 0
                          WHEN lower(short_description)=lower(?) THEN 1
                          WHEN lower(long_description)=lower(?) THEN 2 ELSE 3 END,
                     ts_rank(search_vector, plainto_tsquery('english', ?)) DESC,
                     code
            LIMIT ?
            """;
        String like = "%" + q + "%";
        return jdbc.query(sql, (rs, row) -> new DiagnosisResult(
                rs.getString("code"), rs.getString("display_code"), rs.getString("short_description"),
                rs.getString("long_description"), rs.getInt("chapter_number"), rs.getString("chapter_name"),
                "DESCRIPTION", false, "Code or description match", rs.getDate("start_date").toLocalDate(),
                rs.getDate("expiry_date") == null ? null : rs.getDate("expiry_date").toLocalDate(),
                rs.getBoolean("is_chronic")),
                visitDate, visitDate, codeQuery, q, like, like, codeQuery, q, q, q, limit);
    }

    public static boolean isChronicCode(String code, String shortDesc, String longDesc) {
        String c = code == null ? "" : code.replace(".", "").trim().toUpperCase(Locale.ROOT);
        String text = ((shortDesc == null ? "" : shortDesc) + " " + (longDesc == null ? "" : longDesc))
                .toLowerCase(Locale.ROOT);
        if (text.contains("chronic") && !text.contains("nonchronic") && !text.contains("non-chronic") && !text.contains("not chronic")) {
            return true;
        }
        return c.matches("^(E0[123]|E0[89]|E1[013]|E66|E78|F0[123]|F20|F25|F31|F33|F411|G20|G30|G35|G40|G43|G6[0123]|I1[012356]|I25|I48|I50|I70|I73|J4[0-7]|J84|M0[56]|M1[056789]|M32|M797|M8[01]|N18|B20|C[0-9]{2}|D5[67]).*");
    }

    private void addAll(LinkedHashMap<String, DiagnosisResult> target, List<DiagnosisResult> values, int limit) {
        for (DiagnosisResult value : values) {
            target.putIfAbsent(value.code(), value);
            if (target.size() >= limit) break;
        }
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }
}
