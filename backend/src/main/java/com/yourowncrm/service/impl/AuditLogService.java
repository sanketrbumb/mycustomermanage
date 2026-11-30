package com.yourowncrm.service.impl;

import com.yourowncrm.dto.response.AuditLogResponse;
import com.yourowncrm.model.Appointment;
import com.yourowncrm.model.AuditLog;
import com.yourowncrm.model.ChargeCode;
import com.yourowncrm.model.Customer;
import com.yourowncrm.model.DiscountCode;
import com.yourowncrm.model.Invoice;
import com.yourowncrm.model.Payment;
import com.yourowncrm.model.Refund;
import com.yourowncrm.model.User;
import com.yourowncrm.model.enums.InvoiceStatus;
import com.yourowncrm.repository.AppointmentRepository;
import com.yourowncrm.repository.AuditLogRepository;
import com.yourowncrm.repository.ChargeCodeRepository;
import com.yourowncrm.repository.CustomerRepository;
import com.yourowncrm.repository.DiscountCodeRepository;
import com.yourowncrm.repository.InvoiceRepository;
import com.yourowncrm.repository.PaymentRepository;
import com.yourowncrm.repository.RefundRepository;
import com.yourowncrm.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.RoundingMode;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class AuditLogService {

    private final AuditLogRepository    auditLogRepo;
    private final UserRepository        userRepo;
    private final AppointmentRepository appointmentRepo;
    private final CustomerRepository    customerRepo;
    private final InvoiceRepository     invoiceRepo;
    private final PaymentRepository     paymentRepo;
    private final RefundRepository       refundRepo;
    private final ChargeCodeRepository   chargeCodeRepo;
    private final DiscountCodeRepository discountCodeRepo;

    @Autowired
    public AuditLogService(AuditLogRepository auditLogRepo,
                           UserRepository userRepo,
                           AppointmentRepository appointmentRepo,
                           CustomerRepository customerRepo,
                           InvoiceRepository invoiceRepo,
                           PaymentRepository paymentRepo,
                           RefundRepository refundRepo,
                           ChargeCodeRepository chargeCodeRepo,
                           DiscountCodeRepository discountCodeRepo) {
        this.auditLogRepo    = auditLogRepo;
        this.userRepo        = userRepo;
        this.appointmentRepo = appointmentRepo;
        this.customerRepo    = customerRepo;
        this.invoiceRepo     = invoiceRepo;
        this.paymentRepo     = paymentRepo;
        this.refundRepo      = refundRepo;
        this.chargeCodeRepo  = chargeCodeRepo;
        this.discountCodeRepo = discountCodeRepo;
    }

    @Transactional
    public void record(UUID tenantId, String action, String entityType, Long entityId,
                       Long userId, Map<String, Object> oldValue, Map<String, Object> newValue) {
        AuditLog entry = new AuditLog();
        entry.setTenantId(tenantId);
        entry.setAction(action);
        entry.setEntityType(entityType);
        entry.setEntityId(entityId);
        entry.setUserId(userId);
        entry.setOldValue(oldValue != null && !oldValue.isEmpty() ? oldValue : null);
        entry.setNewValue(newValue != null && !newValue.isEmpty() ? newValue : null);
        auditLogRepo.save(entry);
    }

    @Transactional(readOnly = true)
    public List<AuditLogResponse> getLogsForEntity(UUID tenantId, String entityType, Long entityId) {
        String normalizedType = entityType.toUpperCase(Locale.ROOT);
        List<AuditLog> rows = auditLogRepo
                .findByTenantIdAndEntityTypeAndEntityIdOrderByCreatedAtDescIdDesc(
                        tenantId, normalizedType, entityId);

        Map<Long, String> userNames = new HashMap<>();
        List<AuditLogResponse> results = rows.stream()
                .map(row -> toResponse(tenantId, row, userNames))
                .collect(Collectors.toCollection(ArrayList::new));

        if (results.isEmpty()) {
            appendLegacyFallback(tenantId, normalizedType, entityId, results, userNames);
        }
        return results;
    }

    @Transactional(readOnly = true)
    public List<AuditLogResponse> getLogsForEntityType(UUID tenantId, String entityType) {
        String normalizedType = entityType.toUpperCase(Locale.ROOT);
        List<AuditLog> rows = auditLogRepo
                .findByTenantIdAndEntityTypeOrderByCreatedAtDescIdDesc(tenantId, normalizedType);

        Map<Long, String> userNames = new HashMap<>();
        Map<Long, String> entityLabels = buildEntityLabelMap(tenantId, normalizedType);
        Set<Long> loggedEntityIds = new HashSet<>();

        List<AuditLogResponse> results = rows.stream()
                .map(row -> {
                    loggedEntityIds.add(row.getEntityId());
                    AuditLogResponse resp = toResponse(tenantId, row, userNames);
                    if (resp.getEntityLabel() == null) {
                        resp.setEntityLabel(entityLabels.get(row.getEntityId()));
                    }
                    return resp;
                })
                .collect(Collectors.toCollection(ArrayList::new));

        appendMissingLegacyTypeRows(tenantId, normalizedType, loggedEntityIds, results, userNames);

        results.sort(Comparator.comparing(
                AuditLogResponse::getCreatedAt,
                Comparator.nullsLast(Comparator.reverseOrder())));
        return results;
    }

    private Map<Long, String> buildEntityLabelMap(UUID tenantId, String entityType) {
        Map<Long, String> labels = new HashMap<>();
        switch (entityType) {
            case "INVOICE" -> invoiceRepo.findAllByTenantId(tenantId)
                    .forEach(i -> labels.put(i.getId(), i.getInvoiceNumber()));
            case "PAYMENT" -> paymentRepo.findAllByTenantId(tenantId)
                    .forEach(p -> labels.put(p.getId(), p.getPaymentNumber()));
            case "REFUND" -> refundRepo.findAllForTenant(tenantId)
                    .forEach(r -> labels.put(r.getId(), r.getRefundNumber()));
            case "CHARGE_CODE" -> chargeCodeRepo.findAllByTenantId(tenantId)
                    .forEach(cc -> labels.put(cc.getId(), cc.getCode()));
            case "DISCOUNT_CODE" -> discountCodeRepo.findAllByTenantId(tenantId)
                    .forEach(dc -> labels.put(dc.getId(), dc.getCode()));
            default -> {}
        }
        return labels;
    }

    private void appendMissingLegacyTypeRows(UUID tenantId, String entityType,
                                             Set<Long> loggedEntityIds,
                                             List<AuditLogResponse> out,
                                             Map<Long, String> userNames) {
        if ("INVOICE".equals(entityType)) {
            for (Invoice inv : invoiceRepo.findAllByTenantId(tenantId)) {
                if (!loggedEntityIds.contains(inv.getId())) {
                    synthesizeInvoiceRows(tenantId, inv, out, userNames);
                }
            }
        } else if ("PAYMENT".equals(entityType)) {
            for (Payment p : paymentRepo.findAllByTenantId(tenantId)) {
                if (!loggedEntityIds.contains(p.getId())) {
                    synthesizePaymentRows(tenantId, p, out, userNames);
                }
            }
        } else if ("REFUND".equals(entityType)) {
            for (Refund r : refundRepo.findAllForTenant(tenantId)) {
                if (!loggedEntityIds.contains(r.getId())) {
                    synthesizeRefundRows(tenantId, r, out, userNames);
                }
            }
        } else if ("CHARGE_CODE".equals(entityType)) {
            for (ChargeCode cc : chargeCodeRepo.findAllByTenantId(tenantId)) {
                if (!loggedEntityIds.contains(cc.getId())) {
                    synthesizeChargeCodeRows(tenantId, cc, out, userNames);
                }
            }
        } else if ("DISCOUNT_CODE".equals(entityType)) {
            for (DiscountCode dc : discountCodeRepo.findAllByTenantId(tenantId)) {
                if (!loggedEntityIds.contains(dc.getId())) {
                    synthesizeDiscountCodeRows(tenantId, dc, out, userNames);
                }
            }
        }
    }

    private void appendLegacyFallback(UUID tenantId, String entityType, Long entityId,
                                      List<AuditLogResponse> out, Map<Long, String> userNames) {
        if ("APPOINTMENT".equals(entityType)) {
            appointmentRepo.findByIdAndTenantId(entityId, tenantId).ifPresent(a -> {
                if (a.getDeletedAt() != null || a.getDeletedBy() != null) {
                    out.add(legacyRow("DELETED", entityType, entityId, null, a.getDeletedBy(),
                            a.getDeletedAt(), "Appointment cancelled/deleted", userNames));
                }
                if (a.getUpdatedBy() != null) {
                    out.add(legacyRow("UPDATED", entityType, entityId, null, a.getUpdatedBy(),
                            a.getUpdatedAt(), "Appointment updated", userNames));
                }
                Long createdById = a.getCreatedBy() != null ? a.getCreatedBy().getId() : null;
                out.add(legacyRow("CREATED", entityType, entityId, null, createdById,
                        a.getCreatedAt(), "Appointment created", userNames));
            });
        } else if ("CUSTOMER".equals(entityType)) {
            customerRepo.findByIdAndTenantId(entityId, tenantId).ifPresent(c -> {
                if (c.getDeletedAt() != null || c.getDeletedBy() != null) {
                    out.add(legacyRow("DELETED", entityType, entityId, null, c.getDeletedBy(),
                            c.getDeletedAt(), "Patient record deleted", userNames));
                }
                if (c.getUpdatedBy() != null) {
                    out.add(legacyRow("UPDATED", entityType, entityId, null, c.getUpdatedBy(),
                            c.getUpdatedAt(), "Patient demographics updated", userNames));
                }
                out.add(legacyRow("CREATED", entityType, entityId, null, c.getCreatedBy(),
                        c.getCreatedAt(), "Patient record created", userNames));
            });
        } else if ("INVOICE".equals(entityType)) {
            invoiceRepo.findByIdAndTenantId(entityId, tenantId)
                    .ifPresent(inv -> synthesizeInvoiceRows(tenantId, inv, out, userNames));
        } else if ("PAYMENT".equals(entityType)) {
            paymentRepo.findByIdAndTenantId(entityId, tenantId)
                    .ifPresent(p -> synthesizePaymentRows(tenantId, p, out, userNames));
        } else if ("REFUND".equals(entityType)) {
            refundRepo.findByIdAndTenantId(entityId, tenantId)
                    .ifPresent(r -> synthesizeRefundRows(tenantId, r, out, userNames));
        } else if ("CHARGE_CODE".equals(entityType)) {
            chargeCodeRepo.findByIdAndTenantId(entityId, tenantId)
                    .ifPresent(cc -> synthesizeChargeCodeRows(tenantId, cc, out, userNames));
        } else if ("DISCOUNT_CODE".equals(entityType)) {
            discountCodeRepo.findByIdAndTenantId(entityId, tenantId)
                    .ifPresent(dc -> synthesizeDiscountCodeRows(tenantId, dc, out, userNames));
        }
    }

    private void synthesizeDiscountCodeRows(UUID tenantId, DiscountCode dc, List<AuditLogResponse> out, Map<Long, String> userNames) {
        if (dc.getUpdatedBy() != null) {
            out.add(legacyRow("UPDATED", "DISCOUNT_CODE", dc.getId(), dc.getCode(), dc.getUpdatedBy(),
                    dc.getUpdatedAt(),
                    dc.getDescription() + " (" + dc.getDiscountType() + " " + formatMoney(dc.getDiscountValue()) + ")",
                    userNames, tenantId));
        }
        out.add(legacyRow("CREATED", "DISCOUNT_CODE", dc.getId(), dc.getCode(), dc.getCreatedBy(),
                dc.getCreatedAt(),
                dc.getDescription() + " (" + dc.getDiscountType() + " " + formatMoney(dc.getDiscountValue()) + ")",
                userNames, tenantId));
    }

    private void synthesizeChargeCodeRows(UUID tenantId, ChargeCode cc, List<AuditLogResponse> out, Map<Long, String> userNames) {
        if (cc.getUpdatedBy() != null) {
            out.add(legacyRow("UPDATED", "CHARGE_CODE", cc.getId(), cc.getCode(), cc.getUpdatedBy(),
                    cc.getUpdatedAt(),
                    cc.getDescription() + " ($" + formatMoney(cc.getUnitPrice()) + ")",
                    userNames, tenantId));
        }
        out.add(legacyRow("CREATED", "CHARGE_CODE", cc.getId(), cc.getCode(), cc.getCreatedBy(),
                cc.getCreatedAt(),
                cc.getDescription() + " (units: " + (cc.getUnit() != null ? cc.getUnit() : "1")
                        + ", charge: $" + formatMoney(cc.getUnitPrice()) + ")",
                userNames, tenantId));
    }

    private void synthesizeInvoiceRows(UUID tenantId, Invoice inv, List<AuditLogResponse> out, Map<Long, String> userNames) {
        String label = inv.getInvoiceNumber();
        if (inv.getStatus() == InvoiceStatus.VOID || inv.getVoidedAt() != null || inv.getVoidedBy() != null) {
            Long voidedById = inv.getVoidedBy() != null ? inv.getVoidedBy().getId() : null;
            out.add(legacyRow("DELETED", "INVOICE", inv.getId(), label, voidedById,
                    inv.getVoidedAt() != null ? inv.getVoidedAt() : inv.getUpdatedAt(),
                    "Invoice voided", userNames, tenantId));
        }
        if (inv.getUpdatedAt() != null && inv.getCreatedAt() != null
                && inv.getUpdatedAt().isAfter(inv.getCreatedAt().plusSeconds(1))
                && inv.getStatus() != InvoiceStatus.VOID) {
            out.add(legacyRow("UPDATED", "INVOICE", inv.getId(), label, null,
                    inv.getUpdatedAt(), "Invoice updated (net: $" + formatMoney(inv.getNetAmount()) + ")", userNames, tenantId));
        }
        Long createdById = inv.getCreatedBy() != null ? inv.getCreatedBy().getId() : null;
        out.add(legacyRow("CREATED", "INVOICE", inv.getId(), label, createdById,
                inv.getCreatedAt(), "Invoice created (net: $" + formatMoney(inv.getNetAmount()) + ")", userNames, tenantId));
    }

    private void synthesizePaymentRows(UUID tenantId, Payment p, List<AuditLogResponse> out, Map<Long, String> userNames) {
        Long createdById = p.getCreatedBy() != null ? p.getCreatedBy().getId() : null;
        out.add(legacyRow("CREATED", "PAYMENT", p.getId(), p.getPaymentNumber(), createdById,
                p.getCreatedAt(),
                "Payment posted ($" + formatMoney(p.getAmount()) + ", " + p.getMethod() + ")",
                userNames, tenantId));
    }

    private void synthesizeRefundRows(UUID tenantId, Refund r, List<AuditLogResponse> out, Map<Long, String> userNames) {
        Long createdById = r.getCreatedBy() != null ? r.getCreatedBy().getId() : null;
        out.add(legacyRow("CREATED", "REFUND", r.getId(), r.getRefundNumber(), createdById,
                r.getCreatedAt(),
                "Refund issued ($" + formatMoney(r.getAmount()) + ")",
                userNames, tenantId));
    }

    private AuditLogResponse legacyRow(String action, String entityType, Long entityId, String entityLabel,
                                       Long userId, Instant ts, String details,
                                       Map<Long, String> userNames) {
        return legacyRow(action, entityType, entityId, entityLabel, userId, ts, details, userNames, null);
    }

    private AuditLogResponse legacyRow(String action, String entityType, Long entityId, String entityLabel,
                                       Long userId, Instant ts, String details,
                                       Map<Long, String> userNames, UUID tenantId) {
        AuditLogResponse r = new AuditLogResponse();
        r.setAction(action);
        r.setEntityType(entityType);
        r.setEntityId(entityId);
        r.setEntityLabel(entityLabel);
        r.setUserId(userId);
        r.setUserName(resolveUserName(tenantId, userId, userNames));
        r.setDetails(details);
        r.setCreatedAt(ts);
        return r;
    }

    private String formatMoney(java.math.BigDecimal amount) {
        return amount != null ? amount.setScale(2, RoundingMode.HALF_UP).toPlainString() : "0.00";
    }

    private AuditLogResponse toResponse(UUID tenantId, AuditLog row, Map<Long, String> userNames) {
        AuditLogResponse r = new AuditLogResponse();
        r.setId(row.getId());
        r.setAction(row.getAction());
        r.setEntityType(row.getEntityType());
        r.setEntityId(row.getEntityId());
        r.setEntityLabel(extractLabel(row.getNewValue(), row.getOldValue()));
        r.setUserId(row.getUserId());
        r.setUserName(resolveUserName(tenantId, row.getUserId(), userNames));
        r.setOldValue(row.getOldValue());
        r.setNewValue(row.getNewValue());
        r.setDetails(formatDetails(row.getAction(), row.getOldValue(), row.getNewValue()));
        r.setCreatedAt(row.getCreatedAt());
        return r;
    }

    private String extractLabel(Map<String, Object> newVal, Map<String, Object> oldVal) {
        for (String key : List.of("invoiceNumber", "paymentNumber", "refundNumber", "code")) {
            if (newVal != null && newVal.get(key) != null) return String.valueOf(newVal.get(key));
            if (oldVal != null && oldVal.get(key) != null) return String.valueOf(oldVal.get(key));
        }
        return null;
    }

    private String resolveUserName(UUID tenantId, Long userId, Map<Long, String> cache) {
        if (userId == null) return "System";
        if (cache.containsKey(userId)) return cache.get(userId);
        Optional<User> opt = tenantId != null
                ? userRepo.findByIdAndTenantId(userId, tenantId)
                : userRepo.findById(userId);
        String name = opt
                .map(u -> (u.getFirstName() + " " + u.getLastName()).trim()
                        + (u.getUsername() != null ? " (" + u.getUsername() + ")" : ""))
                .orElse("User #" + userId);
        cache.put(userId, name);
        return name;
    }

    private String formatDetails(String action, Map<String, Object> oldVal, Map<String, Object> newVal) {
        if ("UPDATED".equals(action) && oldVal != null && newVal != null) {
            List<String> diffs = new ArrayList<>();
            for (String key : newVal.keySet()) {
                Object before = oldVal.get(key);
                Object after  = newVal.get(key);
                if (!Objects.equals(before, after)) {
                    diffs.add(key + ": " + valueOrDash(before) + " -> " + valueOrDash(after));
                }
            }
            if (!diffs.isEmpty()) return String.join("; ", diffs);
            return "Record saved (no field changes)";
        }
        if (newVal != null && !newVal.isEmpty()) {
            return newVal.entrySet().stream()
                    .filter(e -> e.getValue() != null && !String.valueOf(e.getValue()).isBlank())
                    .map(e -> e.getKey() + ": " + e.getValue())
                    .collect(Collectors.joining("; "));
        }
        return action;
    }

    private String valueOrDash(Object v) {
        if (v == null) return "—";
        String s = String.valueOf(v);
        return s.isBlank() ? "—" : s;
    }
}
