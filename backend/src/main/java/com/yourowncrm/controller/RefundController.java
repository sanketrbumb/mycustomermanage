package com.yourowncrm.controller;

import com.yourowncrm.dto.response.PaymentResponse;
import com.yourowncrm.dto.response.RefundResponse;
import com.yourowncrm.exception.BusinessException;
import com.yourowncrm.model.Payment;
import com.yourowncrm.model.Refund;
import com.yourowncrm.model.RefundInvoiceAllocation;
import com.yourowncrm.model.Invoice;
import com.yourowncrm.model.PaymentInvoiceLink;
import com.yourowncrm.model.enums.InvoiceStatus;
import com.yourowncrm.model.User;
import com.yourowncrm.repository.PaymentRepository;
import com.yourowncrm.repository.InvoiceRepository;
import com.yourowncrm.repository.RefundRepository;
import com.yourowncrm.repository.UserRepository;
import com.yourowncrm.security.JwtTokenProvider;
import com.yourowncrm.service.impl.AuditLogService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/refunds")
public class RefundController {

    private static final Logger log = LoggerFactory.getLogger(RefundController.class);

    private final RefundRepository  refundRepo;
    private final PaymentRepository paymentRepo;
    private final UserRepository    userRepo;
    private final InvoiceRepository invoiceRepo;
    private final JwtTokenProvider  jwtProvider;
    private final AuditLogService   auditLogService;

    @Autowired
    public RefundController(RefundRepository refundRepo,
                            PaymentRepository paymentRepo,
                            UserRepository userRepo,
                            InvoiceRepository invoiceRepo,
                            JwtTokenProvider jwtProvider,
                            AuditLogService auditLogService) {
        this.refundRepo      = refundRepo;
        this.paymentRepo     = paymentRepo;
        this.userRepo        = userRepo;
        this.invoiceRepo     = invoiceRepo;
        this.jwtProvider     = jwtProvider;
        this.auditLogService = auditLogService;
    }

    /** GET /api/refunds — list all refunds, optionally filtered by date range */
    @GetMapping
    @PreAuthorize("hasAuthority('BILLING_VIEW')")
    public List<RefundResponse> list(
            @RequestHeader("Authorization") String token,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to) {

        UUID tenantId = jwtProvider.getTenantId(token.substring(7));
        List<Refund> refunds;

        if (from != null && to != null) {
            refunds = refundRepo.findByDateRange(tenantId,
                    LocalDate.parse(from), LocalDate.parse(to));
        } else {
            refunds = refundRepo.findAllForTenant(tenantId);
        }
        return refunds.stream().map(this::toResponse).toList();
    }

    /** GET /api/refunds/payment/{paymentId} — refunds for a specific payment */
    @GetMapping("/payment/{paymentId}")
    @PreAuthorize("hasAuthority('BILLING_VIEW')")
    public List<RefundResponse> forPayment(
            @RequestHeader("Authorization") String token,
            @PathVariable Long paymentId) {

        UUID tenantId = jwtProvider.getTenantId(token.substring(7));
        return refundRepo.findAllForTenant(tenantId).stream()
                .filter(r -> r.getPayment().getId().equals(paymentId))
                .map(this::toResponse)
                .toList();
    }

    /** POST /api/refunds — issue a new refund against a payment */
    @PostMapping
    @PreAuthorize("hasAuthority('REFUND_ISSUE')")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public RefundResponse issue(
            @RequestHeader("Authorization") String token,
            @Valid @RequestBody RefundRequest req) {

        UUID tenantId = jwtProvider.getTenantId(token.substring(7));
        Long userId   = jwtProvider.getUserId(token.substring(7));

        Payment payment = paymentRepo.findByIdAndTenantIdForUpdate(req.getPaymentId(), tenantId)
                .orElseThrow(() -> new BusinessException("Payment not found: " + req.getPaymentId()));

        // Validate: refund cannot exceed original payment minus already-refunded
        BigDecimal alreadyRefunded = refundRepo.totalRefundedForPayment(tenantId, req.getPaymentId());
        BigDecimal maxRefundable   = payment.getAmount().subtract(alreadyRefunded);

        if (req.getAmount().compareTo(maxRefundable) > 0) {
            throw new BusinessException(
                "Refund amount " + req.getAmount() + " exceeds refundable balance " + maxRefundable
                + " (original: " + payment.getAmount() + ", already refunded: " + alreadyRefunded + ")"
            );
        }
        if (req.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("Refund amount must be greater than zero.");
        }

        // Unallocated funds are refunded first. Any remainder reverses prior
        // invoice allocations, with an audit row so voiding the refund can restore them.
        BigDecimal currentlyApplied = payment.getInvoiceLinks().stream()
                .map(PaymentInvoiceLink::getAmountApplied)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal unallocated = payment.getAmount().subtract(alreadyRefunded).subtract(currentlyApplied)
                .max(BigDecimal.ZERO);
        BigDecimal amountToReverseFromInvoices = req.getAmount().subtract(unallocated).max(BigDecimal.ZERO);

        List<PaymentInvoiceLink> links = payment.getInvoiceLinks().stream()
                .sorted(java.util.Comparator.comparing(link -> link.getInvoice().getId()))
                .toList();
        Map<Long, Invoice> lockedInvoices = new java.util.LinkedHashMap<>();
        if (amountToReverseFromInvoices.compareTo(BigDecimal.ZERO) > 0) {
            for (PaymentInvoiceLink link : links) {
                Long invoiceId = link.getInvoice().getId();
                if (!lockedInvoices.containsKey(invoiceId)) {
                    Invoice invoice = invoiceRepo.findByIdAndTenantIdForUpdate(invoiceId, tenantId)
                            .orElseThrow(() -> new BusinessException("Invoice not found for refund allocation: " + invoiceId));
                    lockedInvoices.put(invoiceId, invoice);
                }
            }
        }

        String refundNumber = String.format("REF-%05d", refundRepo.nextRefundNumber());
        Refund refund = new Refund();
        refund.setTenantId(tenantId);
        refund.setRefundNumber(refundNumber);
        refund.setPayment(payment);
        refund.setAmount(req.getAmount());
        refund.setReason(req.getReason());
        refund.setNotes(req.getNotes());
        refund.setRefundDate(req.getRefundDate() != null ? req.getRefundDate() : LocalDate.now());
        userRepo.findByIdAndTenantId(userId, tenantId).ifPresent(refund::setCreatedBy);

        BigDecimal remainingToReverse = amountToReverseFromInvoices;
        for (PaymentInvoiceLink link : links) {
            if (remainingToReverse.compareTo(BigDecimal.ZERO) <= 0) break;
            Invoice invoice = lockedInvoices.get(link.getInvoice().getId());
            BigDecimal reversed = link.getAmountApplied().min(remainingToReverse);
            if (reversed.compareTo(BigDecimal.ZERO) <= 0) continue;

            if (reversed.compareTo(invoice.getPaidAmount()) > 0) {
                throw new BusinessException("Payment allocation exceeds the invoice's recorded paid amount; reconcile the invoice before refunding.");
            }
            invoice.setPaidAmount(invoice.getPaidAmount().subtract(reversed));
            refreshInvoiceStatus(invoice);
            invoiceRepo.save(invoice);

            refund.getInvoiceAllocations().add(new RefundInvoiceAllocation(tenantId, refund, invoice, reversed));
            BigDecimal linkRemainder = link.getAmountApplied().subtract(reversed);
            if (linkRemainder.compareTo(BigDecimal.ZERO) <= 0) {
                payment.getInvoiceLinks().remove(link);
            } else {
                link.setAmountApplied(linkRemainder);
            }
            remainingToReverse = remainingToReverse.subtract(reversed);
        }
        if (remainingToReverse.compareTo(BigDecimal.ZERO) > 0) {
            throw new BusinessException("Refund allocation exceeds the amount currently applied to invoices.");
        }

        Refund saved = refundRepo.save(refund);
        paymentRepo.save(payment);
        if (auditLogService != null) {
            auditLogService.record(tenantId, "CREATED", "REFUND", saved.getId(), userId, null, snapshotRefund(saved));
        }
        log.info("Refund {} issued for payment {} (amount: {})", refundNumber, payment.getPaymentNumber(), req.getAmount());
        return toResponse(saved);
    }

    /** DELETE /api/refunds/{id} — void a refund (admin only) */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('REFUND_ISSUE')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void voidRefund(
            @RequestHeader("Authorization") String token,
            @PathVariable Long id) {
        UUID tenantId = jwtProvider.getTenantId(token.substring(7));
        Long userId   = jwtProvider.getUserId(token.substring(7));
        Refund refund = refundRepo.findByIdAndTenantIdForUpdate(id, tenantId)
                .orElseThrow(() -> new BusinessException("Refund not found: " + id));
        Payment payment = paymentRepo.findByIdAndTenantIdForUpdate(refund.getPayment().getId(), tenantId)
                .orElseThrow(() -> new BusinessException("Payment not found for refund: " + id));

        List<RefundInvoiceAllocation> allocations = refund.getInvoiceAllocations().stream()
                .sorted(java.util.Comparator.comparing(a -> a.getInvoice().getId()))
                .toList();
        for (RefundInvoiceAllocation allocation : allocations) {
            Invoice invoice = invoiceRepo.findByIdAndTenantIdForUpdate(
                    allocation.getInvoice().getId(), tenantId)
                    .orElseThrow(() -> new BusinessException("Invoice not found while voiding refund: " + id));
            BigDecimal restoredPaid = invoice.getPaidAmount().add(allocation.getAmountReversed());
            if (restoredPaid.compareTo(invoice.getNetAmount()) > 0) {
                throw new BusinessException("Cannot void this refund because the invoice balance has since changed. Reconcile payments first.");
            }
            invoice.setPaidAmount(restoredPaid);
            refreshInvoiceStatus(invoice);
            invoiceRepo.save(invoice);

            PaymentInvoiceLink existingLink = payment.getInvoiceLinks().stream()
                    .filter(link -> link.getInvoice().getId().equals(invoice.getId()))
                    .findFirst().orElse(null);
            if (existingLink == null) {
                PaymentInvoiceLink restored = new PaymentInvoiceLink();
                restored.setTenantId(tenantId);
                restored.setPayment(payment);
                restored.setInvoice(invoice);
                restored.setAmountApplied(allocation.getAmountReversed());
                payment.getInvoiceLinks().add(restored);
            } else {
                existingLink.setAmountApplied(existingLink.getAmountApplied().add(allocation.getAmountReversed()));
            }
        }

        Map<String, Object> deletedSnapshot = snapshotRefund(refund);
        deletedSnapshot.put("event", "Refund voided");
        paymentRepo.save(payment);
        refundRepo.delete(refund);
        if (auditLogService != null) {
            auditLogService.record(tenantId, "DELETED", "REFUND", id, userId, null, deletedSnapshot);
        }
        log.info("Refund {} voided", refund.getRefundNumber());
    }

    private Map<String, Object> snapshotRefund(Refund r) {
        Map<String, Object> m = new LinkedHashMap<>();
        if (r.getRefundNumber() != null) m.put("refundNumber", r.getRefundNumber());
        if (r.getPayment() != null) {
            if (r.getPayment().getPaymentNumber() != null) m.put("paymentNumber", r.getPayment().getPaymentNumber());
            if (r.getPayment().getCustomer() != null) {
                m.put("customer", r.getPayment().getCustomer().getFirstName() + " " + r.getPayment().getCustomer().getLastName());
            }
        }
        if (r.getAmount() != null) m.put("amount", r.getAmount().setScale(2, RoundingMode.HALF_UP).toPlainString());
        if (r.getRefundDate() != null) m.put("refundDate", r.getRefundDate().toString());
        if (r.getReason() != null && !r.getReason().isBlank()) m.put("reason", r.getReason());
        if (r.getNotes() != null && !r.getNotes().isBlank()) m.put("notes", r.getNotes());
        return m;
    }

    private void refreshInvoiceStatus(Invoice invoice) {
        if (invoice.getStatus() == InvoiceStatus.VOID) return;
        if (invoice.getPaidAmount().compareTo(invoice.getNetAmount()) >= 0) {
            invoice.setStatus(InvoiceStatus.PAID);
        } else if (invoice.getPaidAmount().compareTo(BigDecimal.ZERO) > 0) {
            invoice.setStatus(InvoiceStatus.PARTIAL);
        } else {
            invoice.setStatus(InvoiceStatus.ISSUED);
        }
    }


    private RefundResponse toResponse(Refund r) {
        RefundResponse res = new RefundResponse();
        res.id                    = r.getId();
        res.refundNumber          = r.getRefundNumber();
        res.paymentId             = r.getPayment().getId();
        res.paymentNumber         = r.getPayment().getPaymentNumber();
        res.customerId            = r.getPayment().getCustomer().getId();
        res.customerFullName      = r.getPayment().getCustomer().getFirstName()
                                  + " " + r.getPayment().getCustomer().getLastName();
        res.amount                = r.getAmount();
        res.originalPaymentAmount = r.getPayment().getAmount();
        res.totalRefunded         = refundRepo.totalRefundedForPayment(r.getTenantId(), r.getPayment().getId());
        res.reason                = r.getReason();
        res.notes                 = r.getNotes();
        res.refundDate            = r.getRefundDate();
        res.createdByName         = r.getCreatedBy() != null
                ? r.getCreatedBy().getFirstName() + " " + r.getCreatedBy().getLastName()
                : null;
        return res;
    }

    /** Request body for issuing a refund */
    public static class RefundRequest {
        @NotNull public Long paymentId;
        @NotNull @DecimalMin("0.01") @jakarta.validation.constraints.Digits(integer = 8, fraction = 2) public BigDecimal amount;
        public String reason;
        public String notes;
        public LocalDate refundDate;

        public Long        getPaymentId()  { return paymentId; }
        public BigDecimal  getAmount()     { return amount; }
        public String      getReason()     { return reason; }
        public String      getNotes()      { return notes; }
        public LocalDate   getRefundDate() { return refundDate; }
    }
}
