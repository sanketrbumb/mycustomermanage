package com.yourowncrm.controller;

import com.yourowncrm.security.JwtTokenProvider;
import com.yourowncrm.service.impl.AuditLogService;
import com.yourowncrm.service.impl.TenantStripeSettingsService;
import com.yourowncrm.service.payment.StripeConnectService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/stripe")
public class StripeConnectController {
    private final StripeConnectService stripe;
    private final TenantStripeSettingsService stripeSettings;
    private final JwtTokenProvider jwt;
    private final AuditLogService auditLogs;

    public StripeConnectController(StripeConnectService stripe, TenantStripeSettingsService stripeSettings,
            JwtTokenProvider jwt, AuditLogService auditLogs) {
        this.stripe = stripe;
        this.stripeSettings = stripeSettings;
        this.jwt = jwt;
        this.auditLogs = auditLogs;
    }

    @GetMapping("/connect/status")
    @PreAuthorize("hasAuthority('BILLING_VIEW') or hasAuthority('SETTINGS_VIEW')")
    public Map<String, Object> status(@RequestHeader("Authorization") String auth) {
        return stripe.status(tenant(auth));
    }

    @PutMapping("/connect/settings")
    @PreAuthorize("hasAuthority('SETTINGS_VIEW')")
    public Map<String, Object> updateSettings(@RequestHeader("Authorization") String auth,
            @RequestBody StripeSettingsRequest req) {
        return stripe.updateEnabled(tenant(auth), user(auth), req.enabled());
    }

    @PostMapping("/connect/credentials")
    @PreAuthorize("hasAuthority('SETTINGS_VIEW')")
    public Map<String, Object> saveCredentials(@RequestHeader("Authorization") String auth,
            @RequestBody StripeCredentialsRequest req) {
        UUID tenantId = tenant(auth);
        Long userId = user(auth);
        try {
            return stripeSettings.saveAndAuthenticate(tenantId, userId, req.publishableKey(), req.secretKey(),
                    req.webhookSecret());
        } catch (RuntimeException ex) {
            auditLogs.record(tenantId, "STRIPE_CREDENTIAL_AUTH_FAILED", "STRIPE_CREDENTIALS", null, userId, null,
                    Map.of("result", "FAILED"));
            throw ex;
        }
    }

    @GetMapping("/connect/activity")
    @PreAuthorize("hasAuthority('SETTINGS_VIEW')")
    public Object activity(@RequestHeader("Authorization") String auth) {
        return auditLogs.getLogsForEntityType(tenant(auth), "STRIPE_CREDENTIALS");
    }

    @GetMapping("/terminal/readers")
    @PreAuthorize("hasAuthority('PAYMENT_COLLECT') or hasAuthority('PAYMENT_COLLECT_OWN')")
    public List<Map<String, Object>> terminalReaders(@RequestHeader("Authorization") String auth) {
        return stripe.listTerminalReaders(tenant(auth));
    }

    @PostMapping("/payments/online-intent")
    @PreAuthorize("hasAuthority('PAYMENT_COLLECT') or hasAuthority('PAYMENT_COLLECT_OWN')")
    public Map<String, Object> onlineIntent(@RequestHeader("Authorization") String auth,
            @RequestBody InvoicePaymentRequest req) {
        return stripe.createOnlinePaymentIntent(tenant(auth),
                toDetails(req.invoiceId(), req.invoiceIds(), req.appointmentId(),
                        req.amount(), req.tipAmount(), req.discountCodeId(), req.discountCode(), req.discountType(),
                        req.discountValue()));
    }

    @PostMapping("/payments/terminal")
    @PreAuthorize("hasAuthority('PAYMENT_COLLECT') or hasAuthority('PAYMENT_COLLECT_OWN')")
    public Map<String, Object> terminal(@RequestHeader("Authorization") String auth,
            @RequestBody TerminalPaymentRequest req) {
        return stripe.startTerminalPayment(tenant(auth), req.readerId(), toDetails(req.invoiceId(), req.invoiceIds(),
                req.appointmentId(), req.amount(), req.tipAmount(), req.discountCodeId(), req.discountCode(),
                req.discountType(),
                req.discountValue()));
    }

    @PostMapping("/payments/verify")
    @PreAuthorize("hasAuthority('PAYMENT_COLLECT') or hasAuthority('PAYMENT_COLLECT_OWN')")
    public Map<String, Object> verify(@RequestHeader("Authorization") String auth,
            @RequestBody VerifyPaymentRequest req) {
        return stripe.verifyAndRecordPayment(tenant(auth), user(auth), req.paymentIntentId());
    }

    private StripeConnectService.IntentDetails toDetails(
            Long invoiceId, List<Long> invoiceIds, Long appointmentId, BigDecimal amount, BigDecimal tipAmount,
            Long discountCodeId, String discountCode, String discountType, BigDecimal discountValue) {
        return new StripeConnectService.IntentDetails(invoiceId, invoiceIds, appointmentId, amount, tipAmount,
                discountCodeId, discountCode, discountType, discountValue);
    }

    private UUID tenant(String h) {
        return jwt.getTenantId(h.substring(7));
    }

    private Long user(String h) {
        return jwt.getUserId(h.substring(7));
    }

    public record StripeSettingsRequest(boolean enabled) {
    }

    public record StripeCredentialsRequest(String publishableKey, String secretKey, String webhookSecret) {
    }

    public record InvoicePaymentRequest(Long invoiceId, List<Long> invoiceIds, Long appointmentId, BigDecimal amount,
            BigDecimal tipAmount, Long discountCodeId, String discountCode, String discountType,
            BigDecimal discountValue) {
    }

    public record TerminalPaymentRequest(Long invoiceId, List<Long> invoiceIds, Long appointmentId, String readerId,
            BigDecimal amount, BigDecimal tipAmount,
            Long discountCodeId, String discountCode, String discountType, BigDecimal discountValue) {
    }

    public record VerifyPaymentRequest(String paymentIntentId) {
    }
}
