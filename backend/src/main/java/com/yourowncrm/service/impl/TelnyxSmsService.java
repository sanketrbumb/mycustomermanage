package com.yourowncrm.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.yourowncrm.model.TenantSmsSetting;
import com.yourowncrm.repository.TenantSmsSettingRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

@Service
public class TelnyxSmsService {
    public record SendResult(String messageId, int segments) { }
    public static class SmsQuotaExceededException extends RuntimeException {
        public SmsQuotaExceededException(String message) { super(message); }
    }
    private static final int MONTHLY_SMS_LIMIT = 500;
    private final TenantSmsSettingRepository settingsRepository;
    private final JdbcTemplate jdbc;
    private final RestClient restClient;
    @Value("${telnyx.api-key:}") private String apiKey;

    public TelnyxSmsService(TenantSmsSettingRepository settingsRepository, JdbcTemplate jdbc,
                            RestClient.Builder builder) {
        this.settingsRepository = settingsRepository;
        this.jdbc = jdbc;
        this.restClient = builder.baseUrl("https://api.telnyx.com/v2").build();
    }

    @Transactional(noRollbackFor = RuntimeException.class)
    public SendResult send(UUID tenantId, String to, String text) {
        if (tenantId == null) throw new IllegalArgumentException("Tenant is required");
        if (apiKey == null || apiKey.isBlank()) throw new IllegalStateException("Central Telnyx API key is not configured on the server");
        TenantSmsSetting setting = settingsRepository.findById(tenantId)
                .orElseThrow(() -> new IllegalStateException("SMS is not configured for this business"));
        if (!setting.isSmsEnabled()) throw new IllegalStateException("SMS notifications are disabled for this business");
        if (setting.getSenderNumber() == null || setting.getSenderNumber().isBlank())
            throw new IllegalStateException("A Telnyx sender number has not been assigned to this business");
        if (to == null || !to.matches("\\+[1-9]\\d{7,14}")) throw new IllegalArgumentException("Customer phone number must be in E.164 format");
        if (text == null || text.isBlank()) throw new IllegalArgumentException("SMS message cannot be empty");

        int segments = countSegments(text);
        LocalDate month = LocalDate.now(ZoneOffset.UTC).withDayOfMonth(1);
        jdbc.update("INSERT INTO tenant_sms_usage (tenant_id, usage_month, segments_used, created_at, updated_at) VALUES (?, ?, 0, NOW(), NOW()) ON CONFLICT (tenant_id, usage_month) DO NOTHING", tenantId, month);
        Integer newUsage = jdbc.query("UPDATE tenant_sms_usage SET segments_used = segments_used + ?, updated_at = NOW() WHERE tenant_id = ? AND usage_month = ? AND segments_used + ? <= ? RETURNING segments_used",
                ps -> { ps.setInt(1, segments); ps.setObject(2, tenantId); ps.setObject(3, month); ps.setInt(4, segments); ps.setInt(5, MONTHLY_SMS_LIMIT); },
                rs -> rs.next() ? rs.getInt(1) : null);
        if (newUsage == null) throw new SmsQuotaExceededException("This business has reached its monthly SMS allowance of " + MONTHLY_SMS_LIMIT + " message segments");

        try {
            JsonNode response = restClient.post().uri("/messages")
                    .header("Authorization", "Bearer " + apiKey)
                    .body(Map.of("from", setting.getSenderNumber(), "to", to, "text", text))
                    .retrieve().body(JsonNode.class);
            String id = response == null ? null : response.path("data").path("id").asText(null);
            return new SendResult(id, segments);
        } catch (RuntimeException ex) {
            // Do not charge the tenant's included allowance for a request Telnyx rejected.
            jdbc.update("UPDATE tenant_sms_usage SET segments_used = GREATEST(0, segments_used - ?), updated_at = NOW() WHERE tenant_id = ? AND usage_month = ?", segments, tenantId, month);
            throw ex;
        }
    }

    private int countSegments(String message) {
        // GSM-7 basic alphabet: 160 chars in one segment, 153 in concatenated segments.
        // Extension-table characters consume two septets. Non-GSM text uses UCS-2 (70/67).
        String gsmBasic = "@£$¥èéùìòÇ\nØø\rÅåΔ_ΦΓΛΩΠΨΣΘΞÆæßÉ !\"#¤%&'()*+,-./0123456789:;<=>?¡ABCDEFGHIJKLMNOPQRSTUVWXYZÄÖÑÜ§¿abcdefghijklmnopqrstuvwxyzäöñüà";
        String gsmExt = "^{}\\[~]|€";
        boolean gsm = true;
        int septets = 0;
        for (int i = 0; i < message.length(); i++) {
            char c = message.charAt(i);
            if (gsmBasic.indexOf(c) >= 0) septets++;
            else if (gsmExt.indexOf(c) >= 0) septets += 2;
            else { gsm = false; break; }
        }
        if (gsm) return septets <= 160 ? 1 : (int) Math.ceil(septets / 153.0);
        int chars = message.length();
        return chars <= 70 ? 1 : (int) Math.ceil(chars / 67.0);
    }
}
