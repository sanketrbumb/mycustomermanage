package com.yourowncrm.service.payment;

import com.stripe.exception.StripeException;
import com.stripe.model.PaymentIntent;
import com.stripe.model.terminal.Reader;
import com.stripe.model.terminal.ReaderCollection;
import com.stripe.net.RequestOptions;
import com.stripe.param.PaymentIntentCreateParams;
import com.stripe.param.terminal.ReaderListParams;
import com.stripe.param.terminal.ReaderProcessPaymentIntentParams;
import com.yourowncrm.dto.request.PaymentRequest;
import com.yourowncrm.exception.BusinessException;
import com.yourowncrm.model.Appointment;
import com.yourowncrm.model.Invoice;
import com.yourowncrm.model.Payment;
import com.yourowncrm.model.Tenant;
import com.yourowncrm.model.enums.InvoiceStatus;
import com.yourowncrm.model.enums.PaymentMethod;
import com.yourowncrm.model.enums.TenantFeatureKey;
import com.yourowncrm.repository.AppointmentRepository;
import com.yourowncrm.repository.InvoiceRepository;
import com.yourowncrm.repository.PaymentRepository;
import com.yourowncrm.repository.TenantRepository;
import com.yourowncrm.service.BillingService;
import com.yourowncrm.service.impl.TenantFeatureService;
import com.yourowncrm.service.impl.TenantStripeSettingsService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Stripe direct-account integration. Every API request uses the tenant's own
 * encrypted API key.
 */
@Service
public class StripeConnectService {
    private final TenantRepository tenants;
    private final InvoiceRepository invoices;
    private final AppointmentRepository appointments;
    private final PaymentRepository payments;
    private final TenantStripeSettingsService stripeSettings;
    private final BillingService billing;
    private final TenantFeatureService featureService;

    public record IntentDetails(
            Long invoiceId,
            List<Long> invoiceIds,
            Long appointmentId,
            BigDecimal amount,
            BigDecimal tipAmount,
            Long discountCodeId,
            String discountCode,
            String discountType,
            BigDecimal discountValue,
            String idempotencyKey) {
    }

    public StripeConnectService(
            TenantRepository tenants,
            InvoiceRepository invoices,
            AppointmentRepository appointments,
            PaymentRepository payments,
            TenantStripeSettingsService stripeSettings,
            BillingService billing,
            TenantFeatureService featureService) {
        this.tenants = tenants;
        this.invoices = invoices;
        this.appointments = appointments;
        this.payments = payments;
        this.stripeSettings = stripeSettings;
        this.billing = billing;
        this.featureService = featureService;
    }

    @Transactional
    public Map<String, Object> updateEnabled(UUID tenantId, Long userId, boolean enabled) {
        return stripeSettings.setEnabled(tenantId, userId, enabled);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> status(UUID tenantId) {
        return stripeSettings.status(tenantId);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listTerminalReaders(UUID tenantId) {
        requireReadyTenant(tenantId);
        TenantStripeSettingsService.Credentials credentials = stripeSettings.credentials(tenantId);
        try {
            ReaderCollection collection = Reader.list(
                    ReaderListParams.builder().setLimit(20L).build(),
                    RequestOptions.builder().setApiKey(credentials.secretKey()).build());
            List<Map<String, Object>> out = new ArrayList<>();
            for (Reader r : collection.getData()) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("id", r.getId());
                item.put("label", r.getLabel() != null && !r.getLabel().isBlank() ? r.getLabel() : r.getId());
                item.put("serialNumber", r.getSerialNumber());
                item.put("status", r.getStatus());
                item.put("deviceType", r.getDeviceType());
                out.add(item);
            }
            return out;
        } catch (StripeException e) {
            throw new BusinessException("Unable to load Stripe Terminal readers: " + e.getMessage());
        }
    }

    @Transactional
    public Map<String, Object> createOnlinePaymentIntent(UUID tenantId, Long invoiceId) {
        return createOnlinePaymentIntent(tenantId,
                new IntentDetails(invoiceId, null, null, null, null, null, null, null, null, null));
    }

    @Transactional
    public Map<String, Object> createOnlinePaymentIntent(UUID tenantId, IntentDetails details) {
        BigDecimal tip = resolveAndValidateTip(tenantId, details.tipAmount());
        Tenant tenant = requireReadyTenant(tenantId);
        ensureUsd(tenant);
        PaymentTarget target = resolvePaymentTarget(tenantId, details, tip);
        BigDecimal chargeAmount = resolveChargeAmount(details.amount(), target.maxAmount(), tip);
        TenantStripeSettingsService.Credentials credentials = stripeSettings.credentials(tenantId);

        try {
            PaymentIntentCreateParams.Builder params = buildIntentParams(
                    tenantId, target, chargeAmount, tip, PaymentMethod.STRIPE_ONLINE.name(), details);
            params.setAutomaticPaymentMethods(
                    PaymentIntentCreateParams.AutomaticPaymentMethods.builder().setEnabled(true).build());
            PaymentIntent pi = PaymentIntent.create(
                    params.build(),
                    RequestOptions.builder()
                            .setApiKey(credentials.secretKey())
                            .setIdempotencyKey(providerIdempotencyKey(tenantId, "online", details.idempotencyKey()))
                            .build());
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("paymentIntentId", pi.getId());
            result.put("clientSecret", pi.getClientSecret());
            result.put("amount", chargeAmount);
            result.put("currency", "usd");
            result.put("publishableKey", credentials.publishableKey());
            result.put("stripeAccountId", tenant.getStripeAccountId());
            return result;
        } catch (StripeException e) {
            throw new BusinessException("Unable to start online payment: " + e.getMessage());
        }
    }

    @Transactional
    public Map<String, Object> startTerminalPayment(UUID tenantId, Long invoiceId, String readerId) {
        return startTerminalPayment(tenantId, readerId,
                new IntentDetails(invoiceId, null, null, null, null, null, null, null, null, null));
    }

    @Transactional
    public Map<String, Object> startTerminalPayment(UUID tenantId, String readerId, IntentDetails details) {
        if (readerId == null || readerId.isBlank()) {
            throw new BusinessException("Select or enter a Stripe Terminal reader ID.");
        }
        BigDecimal tip = resolveAndValidateTip(tenantId, details.tipAmount());
        Tenant tenant = requireReadyTenant(tenantId);
        ensureUsd(tenant);
        PaymentTarget target = resolvePaymentTarget(tenantId, details, tip);
        BigDecimal chargeAmount = resolveChargeAmount(details.amount(), target.maxAmount(), tip);
        TenantStripeSettingsService.Credentials credentials = stripeSettings.credentials(tenantId);

        String cleanReader = readerId.trim();
        try {
            RequestOptions opts = RequestOptions.builder()
                    .setApiKey(credentials.secretKey())
                    .setIdempotencyKey(providerIdempotencyKey(tenantId, "terminal", details.idempotencyKey()))
                    .build();
            PaymentIntentCreateParams.Builder params = buildIntentParams(
                    tenantId, target, chargeAmount, tip, PaymentMethod.STRIPE_TERMINAL.name(), details);
            params.addPaymentMethodType("card_present")
                    .setCaptureMethod(PaymentIntentCreateParams.CaptureMethod.AUTOMATIC);

            PaymentIntent pi = PaymentIntent.create(params.build(), opts);
            Reader reader = Reader.retrieve(cleanReader,
                    RequestOptions.builder().setApiKey(credentials.secretKey()).build());
            Reader action = reader.processPaymentIntent(
                    ReaderProcessPaymentIntentParams.builder().setPaymentIntent(pi.getId()).build(),
                    RequestOptions.builder().setApiKey(credentials.secretKey()).build());

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("paymentIntentId", pi.getId());
            result.put("readerId", cleanReader);
            result.put("readerActionStatus",
                    action.getAction() == null ? "processing" : action.getAction().getStatus());
            result.put("amount", chargeAmount);
            result.put("currency", "usd");
            return result;
        } catch (StripeException e) {
            throw new BusinessException("Unable to start Terminal payment: " + e.getMessage());
        }
    }

    @Transactional
    public Map<String, Object> verifyAndRecordPayment(UUID tenantId, Long userId, String paymentIntentId) {
        if (paymentIntentId == null || paymentIntentId.isBlank()) {
            throw new BusinessException("Stripe PaymentIntent ID is required for verification.");
        }
        requireReadyTenant(tenantId);
        TenantStripeSettingsService.Credentials credentials = stripeSettings.credentials(tenantId);

        final PaymentIntent pi;
        try {
            pi = PaymentIntent.retrieve(
                    paymentIntentId.trim(),
                    RequestOptions.builder().setApiKey(credentials.secretKey()).build());
        } catch (StripeException e) {
            throw new BusinessException("Unable to verify payment with Stripe: " + e.getMessage());
        }

        String tenantMeta = pi.getMetadata() == null ? null : pi.getMetadata().get("tenantId");
        if (!tenantId.toString().equals(tenantMeta)) {
            throw new BusinessException("Stripe PaymentIntent does not belong to this business.");
        }

        if ("succeeded".equalsIgnoreCase(pi.getStatus())) {
            Payment recorded = recordSucceededIntent(tenantId, userId, pi);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("verified", true);
            out.put("status", "succeeded");
            out.put("transactionId", pi.getId());
            out.put("paymentId", recorded.getId());
            out.put("paymentNumber", recorded.getPaymentNumber());
            out.put("amount", recorded.getAmount());
            return out;
        }

        String failureMsg = pi.getLastPaymentError() != null ? pi.getLastPaymentError().getMessage() : null;
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("verified", false);
        out.put("status", pi.getStatus());
        out.put("transactionId", pi.getId());
        if (failureMsg != null)
            out.put("failureMessage", failureMsg);
        return out;
    }

    @Transactional
    public Payment recordSucceededIntent(UUID tenantId, Long userId, PaymentIntent pi) {
        Optional<Payment> existing = payments.findByTenantIdAndProcessorPaymentIntentId(tenantId, pi.getId());
        if (existing.isPresent()) {
            return existing.get();
        }
        Optional<Payment> existingByRef = payments.findByTenantIdAndReference(tenantId, pi.getId());
        if (existingByRef.isPresent()) {
            return existingByRef.get();
        }

        Map<String, String> meta = pi.getMetadata() == null ? Map.of() : pi.getMetadata();
        if (!tenantId.toString().equals(meta.get("tenantId"))) {
            throw new BusinessException("Stripe PaymentIntent metadata does not match tenant.");
        }

        List<Long> invoiceIds = parseInvoiceIds(meta);
        Long appointmentId = meta.get("appointmentId") != null && !meta.get("appointmentId").isBlank()
                ? Long.valueOf(meta.get("appointmentId").trim())
                : null;
        if (invoiceIds.isEmpty() && appointmentId == null) {
            throw new BusinessException("Stripe PaymentIntent metadata is missing invoice or appointment references.");
        }

        Long customerId = Long.valueOf(meta.get("customerId"));
        for (Long invId : invoiceIds) {
            Invoice inv = invoices.findByIdAndTenantIdForUpdate(invId, tenantId)
                    .orElseThrow(() -> new BusinessException("Invoice for Stripe payment was not found."));
            if (!inv.getCustomer().getId().equals(customerId)) {
                throw new BusinessException("Stripe payment customer does not match invoice customer.");
            }
        }
        if (appointmentId != null) {
            Appointment appt = appointments.findByIdAndTenantId(appointmentId, tenantId)
                    .orElseThrow(() -> new BusinessException("Appointment for Stripe payment was not found."));
            if (!appt.getCustomer().getId().equals(customerId)) {
                throw new BusinessException("Stripe payment customer does not match appointment customer.");
            }
        }

        long rawCents = pi.getAmountReceived() != null && pi.getAmountReceived() > 0
                ? pi.getAmountReceived()
                : (pi.getAmount() == null ? 0L : pi.getAmount());
        BigDecimal amount = BigDecimal.valueOf(rawCents).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
        if (amount.signum() <= 0 || !"usd".equalsIgnoreCase(pi.getCurrency())) {
            throw new BusinessException("Stripe returned an invalid payment amount or currency.");
        }

        PaymentMethod method = PaymentMethod.STRIPE_TERMINAL.name().equalsIgnoreCase(meta.get("paymentMethod"))
                ? PaymentMethod.STRIPE_TERMINAL
                : PaymentMethod.STRIPE_ONLINE;

        PaymentRequest req = new PaymentRequest();
        req.setCustomerId(customerId);
        req.setInvoiceIds(invoiceIds);
        req.setAppointmentId(appointmentId);
        req.setMethod(method);
        req.setAmount(amount);
        req.setTipAmount(parseTipMetadata(meta));
        req.setPaymentDate(LocalDate.now());
        req.setReference(pi.getId());
        req.setNotes(method == PaymentMethod.STRIPE_TERMINAL
                ? "Stripe Terminal payment " + pi.getId()
                : "Stripe Online payment " + pi.getId());
        applyDiscountMetadata(req, meta);
        req.markStripeVerified();

        billing.postPayment(tenantId, req, userId);

        Payment recorded = payments.findByTenantIdAndReference(tenantId, pi.getId())
                .orElseThrow(() -> new BusinessException("CRM payment record was not created."));
        recorded.setProcessor("STRIPE_DIRECT");
        recorded.setProcessorPaymentIntentId(pi.getId());
        return payments.save(recorded);
    }

    private record PaymentTarget(
            String key,
            Long customerId,
            List<Invoice> invoices,
            Appointment appointment,
            BigDecimal maxAmount,
            String description) {
    }

    private PaymentTarget resolvePaymentTarget(UUID tenantId, IntentDetails details, BigDecimal tip) {
        boolean hasInvoices = (details.invoiceIds() != null && !details.invoiceIds().isEmpty())
                || details.invoiceId() != null;
        if (hasInvoices) {
            List<Invoice> targetInvoices = resolveTargetInvoices(tenantId, details.invoiceId(), details.invoiceIds());
            Appointment appt = details.appointmentId() != null
                    ? appointments.findByIdAndTenantId(details.appointmentId(), tenantId).orElse(null)
                    : null;
            String invNumbers = targetInvoices.stream().map(Invoice::getInvoiceNumber)
                    .collect(Collectors.joining(", "));
            String key = targetInvoices.stream().map(i -> i.getId().toString()).collect(Collectors.joining(","));
            return new PaymentTarget(key, targetInvoices.get(0).getCustomer().getId(),
                    targetInvoices, appt, sumOutstanding(targetInvoices).add(tip), "Invoice " + invNumbers);
        }
        if (details.appointmentId() != null) {
            Appointment appt = appointments.findByIdAndTenantId(details.appointmentId(), tenantId)
                    .orElseThrow(() -> new BusinessException("Appointment was not found."));
            BigDecimal charge = appt.getChargeAmount() != null
                    ? appt.getChargeAmount().setScale(2, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO;
            BigDecimal totalMax = charge.add(tip);
            if (totalMax.signum() <= 0) {
                throw new BusinessException("Appointment has no charge amount to collect.");
            }
            return new PaymentTarget("appt-" + appt.getId(), appt.getCustomer().getId(),
                    List.of(), appt, totalMax, "Appointment on " + appt.getApptDate());
        }
        throw new BusinessException("Select at least one invoice or appointment to pay.");
    }

    private String providerIdempotencyKey(UUID tenantId, String mode, String clientKey) {
        try {
            String canonical = UUID.fromString(clientKey == null ? "" : clientKey.trim()).toString();
            return "crm-" + tenantId + "-" + mode + "-" + canonical;
        } catch (IllegalArgumentException ex) {
            throw new BusinessException("A valid payment attempt idempotency key is required. Please retry from the payment screen.");
        }
    }

    private PaymentIntentCreateParams.Builder buildIntentParams(
            UUID tenantId,
            PaymentTarget target,
            BigDecimal chargeAmount,
            BigDecimal tip,
            String paymentMethod,
            IntentDetails details) {
        PaymentIntentCreateParams.Builder b = PaymentIntentCreateParams.builder()
                .setAmount(toCents(chargeAmount))
                .setCurrency("usd")
                .setDescription(target.description())
                .putMetadata("tenantId", tenantId.toString())
                .putMetadata("customerId", target.customerId().toString())
                .putMetadata("paymentMethod", paymentMethod);

        if (tip.compareTo(BigDecimal.ZERO) > 0) {
            b.putMetadata("tipAmount", tip.toPlainString());
        }

        if (!target.invoices().isEmpty()) {
            String invNumbers = target.invoices().stream().map(Invoice::getInvoiceNumber)
                    .collect(Collectors.joining(", "));
            String invIds = target.invoices().stream().map(i -> i.getId().toString()).collect(Collectors.joining(","));
            b.putMetadata("invoiceId", target.invoices().get(0).getId().toString())
                    .putMetadata("invoiceIds", invIds)
                    .putMetadata("invoiceNumber", invNumbers);
        }
        if (target.appointment() != null) {
            b.putMetadata("appointmentId", target.appointment().getId().toString());
        }

        if (details.discountType() != null && !"NONE".equalsIgnoreCase(details.discountType())) {
            b.putMetadata("discountType", details.discountType());
            if (details.discountCodeId() != null)
                b.putMetadata("discountCodeId", details.discountCodeId().toString());
            if (details.discountCode() != null)
                b.putMetadata("discountCode", details.discountCode());
            if (details.discountValue() != null)
                b.putMetadata("discountValue", details.discountValue().toPlainString());
        }
        return b;
    }

    private List<Invoice> resolveTargetInvoices(UUID tenantId, Long singleInvoiceId, List<Long> invoiceIds) {
        List<Long> ids = new ArrayList<>();
        if (invoiceIds != null && !invoiceIds.isEmpty()) {
            ids.addAll(invoiceIds);
        } else if (singleInvoiceId != null) {
            ids.add(singleInvoiceId);
        }
        if (ids.isEmpty()) {
            throw new BusinessException("Select at least one invoice to pay.");
        }
        List<Invoice> result = new ArrayList<>();
        Long customerId = null;
        for (Long id : ids) {
            Invoice inv = invoices.findByIdAndTenantIdForUpdate(id, tenantId)
                    .orElseThrow(() -> new BusinessException("Invoice was not found."));
            validatePayableInvoice(inv);
            if (customerId == null) {
                customerId = inv.getCustomer().getId();
            } else if (!customerId.equals(inv.getCustomer().getId())) {
                throw new BusinessException("Selected invoices must belong to the same customer.");
            }
            result.add(inv);
        }
        if (sumOutstanding(result).signum() <= 0) {
            throw new BusinessException("Selected invoice(s) have no outstanding balance.");
        }
        return result;
    }

    private BigDecimal sumOutstanding(List<Invoice> list) {
        return list.stream()
                .map(this::outstanding)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal resolveChargeAmount(BigDecimal requested, BigDecimal totalOutstanding, BigDecimal tip) {
        if (requested == null)
            return totalOutstanding;
        BigDecimal scaled = requested.setScale(2, RoundingMode.HALF_UP);
        if (scaled.signum() <= 0) {
            throw new BusinessException("Stripe payment amount must be greater than $0.00.");
        }
        if (scaled.compareTo(tip) < 0) {
            throw new BusinessException("Stripe payment amount must be at least the tip amount.");
        }
        if (scaled.compareTo(totalOutstanding) > 0) {
            throw new BusinessException("Payment amount cannot exceed outstanding invoice balance.");
        }
        return scaled;
    }

    private BigDecimal resolveAndValidateTip(UUID tenantId, BigDecimal rawTip) {
        if (rawTip == null)
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        if (rawTip.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException("Tip amount cannot be negative.");
        }
        BigDecimal tip = rawTip.setScale(2, RoundingMode.HALF_UP);
        if (tip.compareTo(BigDecimal.ZERO) > 0 && featureService != null) {
            featureService.requireEnabled(
                    tenantId,
                    TenantFeatureKey.ADD_TIPS,
                    "Add Tips feature is not enabled for this tenant.");
        }
        return tip;
    }

    private BigDecimal parseTipMetadata(Map<String, String> meta) {
        String raw = meta.get("tipAmount");
        if (raw == null || raw.isBlank())
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        return new BigDecimal(raw.trim()).setScale(2, RoundingMode.HALF_UP);
    }

    private List<Long> parseInvoiceIds(Map<String, String> meta) {
        String multi = meta.get("invoiceIds");
        if (multi != null && !multi.isBlank()) {
            return Arrays.stream(multi.split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .map(Long::valueOf)
                    .collect(Collectors.toList());
        }
        String single = meta.get("invoiceId");
        return single != null && !single.isBlank() ? List.of(Long.valueOf(single.trim())) : List.of();
    }

    private void applyDiscountMetadata(PaymentRequest req, Map<String, String> meta) {
        String dType = meta.get("discountType");
        if (dType == null || dType.isBlank() || "NONE".equalsIgnoreCase(dType))
            return;
        req.setDiscountType(dType);
        if (meta.get("discountCodeId") != null && !meta.get("discountCodeId").isBlank()) {
            req.setDiscountCodeId(Long.valueOf(meta.get("discountCodeId")));
        }
        if (meta.get("discountCode") != null) {
            req.setDiscountCode(meta.get("discountCode"));
        }
        if (meta.get("discountValue") != null && !meta.get("discountValue").isBlank()) {
            req.setDiscountValue(new BigDecimal(meta.get("discountValue")));
        }
    }

    private Tenant requireReadyTenant(UUID id) {
        Tenant tenant = tenants.findById(id).orElseThrow(() -> new BusinessException("Tenant was not found."));
        if (!tenant.isStripeEnabled()) {
            throw new BusinessException("Stripe payments are disabled for this business. Enable them in Settings.");
        }
        stripeSettings.credentials(id);
        return tenant;
    }

    private BigDecimal outstanding(Invoice i) {
        return i.getNetAmount().subtract(i.getPaidAmount()).setScale(2, RoundingMode.HALF_UP);
    }

    private void ensureUsd(Tenant t) {
        if (!"USD".equalsIgnoreCase(t.getCurrencyCode() == null ? "USD" : t.getCurrencyCode())) {
            throw new BusinessException("Stripe payments currently support USD only.");
        }
    }

    private void validatePayableInvoice(Invoice i) {
        if (i.getStatus() == InvoiceStatus.VOID || i.getStatus() == InvoiceStatus.DRAFT) {
            throw new BusinessException("Only issued invoices with an outstanding balance can be paid.");
        }
    }

    private long toCents(BigDecimal amount) {
        return amount.multiply(new BigDecimal("100")).setScale(0, RoundingMode.HALF_UP).longValueExact();
    }
}
