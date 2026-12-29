package com.yourowncrm.diagnosis;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class DiagnosisDtos {
    private DiagnosisDtos() {}

    public record DiagnosisResult(String code, String displayCode, String shortDescription,
            String longDescription, Integer chapterNumber, String chapterName,
            String matchType, boolean requiresContextReview, String matchReason,
            LocalDate startDate, LocalDate expiryDate, boolean chronic) {}

    public record SearchResponse(String query, List<DiagnosisResult> results,
            boolean requiresUserSelection, String catalogFiscalYear) {}

    public record SelectedDiagnosisRequest(String code, String originalText, String matchType) {}

    public record AliasRequest(String alias, String code, String aliasType, boolean requiresContext, String notes) {}

    public record AliasView(Long id, String alias, String code, String displayCode, String shortDescription,
            String aliasType, boolean requiresContext, String reviewStatus) {}

    public record SelectedDiagnosis(Long id, String code, String displayCode,
            String shortDescription, String longDescription, String originalText,
            String matchType, Instant selectedAt, boolean chronic) {}
}
