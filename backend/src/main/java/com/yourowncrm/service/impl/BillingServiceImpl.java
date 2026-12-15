package com.yourowncrm.service.impl;

import com.yourowncrm.dto.request.InvoiceRequest;
import com.yourowncrm.dto.request.PaymentRequest;
import com.yourowncrm.dto.response.InvoiceResponse;
import com.yourowncrm.dto.response.ReportSummary;
import com.yourowncrm.exception.BusinessException;
import com.yourowncrm.exception.ResourceNotFoundException;
import com.yourowncrm.model.*;
import com.yourowncrm.model.enums.InvoiceStatus;
import com.yourowncrm.model.enums.PaymentMethod;
import com.yourowncrm.model.enums.TenantFeatureKey;
import com.yourowncrm.repository.*;
import com.yourowncrm.repository.ApptChargeRepository;
import com.yourowncrm.service.BillingService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;
import java.util.logging.Logger;
import java.util.stream.Collectors;

@Service
public class BillingServiceImpl implements BillingService {

    private static final Logger log = Logger.getLogger(BillingServiceImpl.class.getName());

    private final InvoiceRepository invoiceRepo;
    private final AppointmentRepository apptRepo;
    private final CustomerRepository customerRepo;
    private final LocationRepository locationRepo;
    private final UserRepository userRepo;
    private final PaymentRepository paymentRepo;
    private final ChargeCodeRepository chargeCodeRepo;
    private final ApptChargeRepository apptChargeRepo;
    private final RefundRepository refundRepo;
    private final AuditLogService auditLogService;
    private final DiscountCodeRepository discountCodeRepo;
    private final TenantFeatureService tenantFeatureService;

    @Autowired
    public BillingServiceImpl(InvoiceRepository invoiceRepo,
            AppointmentRepository apptRepo,
            CustomerRepository customerRepo,
            LocationRepository locationRepo,
            UserRepository userRepo,
            PaymentRepository paymentRepo,
            ChargeCodeRepository chargeCodeRepo,
            ApptChargeRepository apptChargeRepo,
            RefundRepository refundRepo,
            AuditLogService auditLogService,
            DiscountCodeRepository discountCodeRepo,
            TenantFeatureService tenantFeatureService) {
        this.invoiceRepo = invoiceRepo;
        this.apptRepo = apptRepo;
        this.customerRepo = customerRepo;
        this.locationRepo = locationRepo;
        this.userRepo = userRepo;
        this.paymentRepo = paymentRepo;
        this.chargeCodeRepo = chargeCodeRepo;
        this.apptChargeRepo = apptChargeRepo;
        this.refundRepo = refundRepo;
        this.auditLogService = auditLogService;
        this.discountCodeRepo = discountCodeRepo;
        this.tenantFeatureService = tenantFeatureService;
    }

    // ── INVOICE GENERATION ──────────────────────────────────────────────────

    @Override
    @Transactional
    public InvoiceResponse generateInvoiceFromAppointment(UUID tenantId, Long appointmentId, Long userId) {
        Appointment appt = apptRepo.findByIdAndTenantIdForUpdate(appointmentId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Appointment", appointmentId));

        if (appt.getInvoice() != null) {
            return toResponse(appt.getInvoice());
        }

        // ── Build line items from appt_charges (VISIT_TYPE + ADDITIONAL) ──────
        List<ApptCharge> charges = apptChargeRepo
                .findByTenantIdAndAppointmentIdOrderBySortOrderAsc(tenantId, appointmentId);

        List<InvoiceRequest.LineItemRequest> lineItems;
        if (!charges.isEmpty()) {
            lineItems = new ArrayList<>(charges.stream().map(c -> {
                InvoiceRequest.LineItemRequest l = new InvoiceRequest.LineItemRequest();
                l.setDescription(c.getDescription());
                l.setChargeCode(c.getChargeCode());
                l.setQuantity(c.getQuantity());
                l.setUnitPrice(c.getUnitPrice());
                return l;
            }).toList());
        } else {
            // Fallback for appointments that pre-date the appt_charges table
            BigDecimal price = Optional.ofNullable(appt.getChargeAmount())
                    .filter(a -> a.compareTo(BigDecimal.ZERO) > 0)
                    .orElse(appt.getVisitType() != null ? appt.getVisitType().getDefaultPrice() : BigDecimal.ZERO);
            InvoiceRequest.LineItemRequest line = new InvoiceRequest.LineItemRequest();
            line.setDescription(appt.getVisitType() != null ? appt.getVisitType().getName() : "Service");
            line.setChargeCode(appt.getVisitType() != null && appt.getVisitType().getChargeCode() != null
                    ? appt.getVisitType().getChargeCode().getCode()
                    : null);
            line.setQuantity(BigDecimal.ONE);
            line.setUnitPrice(price);
            lineItems = new ArrayList<>(List.of(line));
        }

        InvoiceRequest req = new InvoiceRequest();
        req.setCustomerId(appt.getCustomer().getId());
        req.setAppointmentId(appointmentId);
        req.setLocationId(appt.getLocation() != null ? appt.getLocation().getId() : null);
        req.setLineItems(lineItems);
        req.setDiscountType("NONE");
        req.setDiscountValue(BigDecimal.ZERO);

        paymentRepo.findByTenantIdAndAppointmentIdForUpdate(tenantId, appointmentId).ifPresent(pay -> {
            if (pay.getDiscountType() != null && !"NONE".equals(pay.getDiscountType())
                    && pay.getDiscountValue() != null && pay.getDiscountValue().compareTo(BigDecimal.ZERO) > 0) {
                req.setDiscountCodeId(pay.getDiscountCodeId());
                req.setDiscountCode(pay.getDiscountCode());
                req.setDiscountType(pay.getDiscountType());
                req.setDiscountValue(pay.getDiscountValue());
            }
            if (pay.getTipAmount() != null && pay.getTipAmount().compareTo(BigDecimal.ZERO) > 0) {
                ChargeCode tipCc = resolveConfiguredTipChargeCode(tenantId);
                InvoiceRequest.LineItemRequest tipLine = new InvoiceRequest.LineItemRequest();
                tipLine.setDescription("Tips");
                tipLine.setChargeCodeId(tipCc != null ? tipCc.getId() : null);
                tipLine.setChargeCode(tipCc != null ? tipCc.getCode() : "TIP");
                tipLine.setQuantity(BigDecimal.ONE);
                tipLine.setUnitPrice(pay.getTipAmount().setScale(2, RoundingMode.HALF_UP));
                tipLine.setTip(true);
                lineItems.add(tipLine);
            }
        });

        InvoiceResponse created = createInvoice(tenantId, req, userId);

        // ── Back-link invoice on the appointment ──────────────────────────────
        apptRepo.findByIdAndTenantId(appointmentId, tenantId)
                .ifPresent(a -> invoiceRepo.findByIdAndTenantId(created.getId(), tenantId).ifPresent(inv -> {
                    a.setInvoice(inv);
                    apptRepo.save(a);
                }));

        // ── Auto-apply any outstanding payment for this appointment ───────────
        // A payment is "outstanding" when it was collected before the invoice existed
        // (no invoice links yet). Apply up to the invoice balance.
        paymentRepo.findByTenantIdAndAppointmentIdForUpdate(tenantId, appointmentId).ifPresent(pay -> {
            if (!pay.getCustomer().getId().equals(appt.getCustomer().getId())) {
                throw new BusinessException("Appointment payment customer does not match appointment customer.");
            }
            if (pay.getInvoiceLinks().isEmpty()) {
                invoiceRepo.findByIdAndTenantIdForUpdate(created.getId(), tenantId).ifPresent(inv -> {
                    BigDecimal balance = inv.getNetAmount().subtract(inv.getPaidAmount());
                    BigDecimal refunded = Optional.ofNullable(refundRepo.totalRefundedForPayment(tenantId, pay.getId()))
                            .orElse(BigDecimal.ZERO);
                    BigDecimal unallocated = pay.getAmount().subtract(refunded).max(BigDecimal.ZERO);
                    BigDecimal applying = unallocated.min(balance);
                    if (applying.compareTo(BigDecimal.ZERO) > 0) {
                        PaymentInvoiceLink link = new PaymentInvoiceLink();
                        link.setTenantId(tenantId);
                        link.setPayment(pay);
                        link.setInvoice(inv);
                        link.setAmountApplied(applying);
                        pay.getInvoiceLinks().add(link);

                        BigDecimal newPaid = inv.getPaidAmount()
                                .add(applying).setScale(2, RoundingMode.HALF_UP);
                        inv.setPaidAmount(newPaid);
                        inv.setStatus(newPaid.compareTo(inv.getNetAmount()) >= 0
                                ? InvoiceStatus.PAID
                                : InvoiceStatus.PARTIAL);
                        invoiceRepo.save(inv);
                        paymentRepo.save(pay);
                        log.info("Auto-applied outstanding payment " + pay.getPaymentNumber()
                                + " (" + applying + ") to invoice " + inv.getInvoiceNumber());
                    }
                });
            }
        });

        return toResponse(findInvoiceOrThrow(tenantId, created.getId()));
    }

    @Override
    @Transactional
    public InvoiceResponse createInvoice(UUID tenantId, InvoiceRequest req, Long userId) {
        Customer customer = customerRepo.findByIdAndTenantId(req.getCustomerId(), tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer", req.getCustomerId()));
        if (!customer.isActive())
            throw new BusinessException("Customer is inactive. Reactivate before creating invoices.");

        Invoice invoice = new Invoice();
        invoice.setTenantId(tenantId);
        invoice.setInvoiceNumber(generateInvoiceNumber(tenantId));
        invoice.setCustomer(customer);
        invoice.setInvoiceDate(LocalDate.now());
        invoice.setDueDate(req.getDueDate());
        ResolvedDiscount disc = resolveDiscount(tenantId, req.getDiscountCodeId(), req.getDiscountCode(),
                req.getDiscountType(), req.getDiscountValue());
        invoice.setDiscountCodeId(disc.codeId());
        invoice.setDiscountCode(disc.code());
        invoice.setDiscountType(disc.type());
        invoice.setDiscountValue(disc.value());
        invoice.setNotes(req.getNotes());
        invoice.setStatus(InvoiceStatus.ISSUED);
        userRepo.findByIdAndTenantId(userId, tenantId).ifPresent(invoice::setCreatedBy);

        Appointment linkedAppointment = null;
        if (req.getAppointmentId() != null) {
            linkedAppointment = apptRepo.findByIdAndTenantIdForUpdate(req.getAppointmentId(), tenantId)
                    .orElseThrow(() -> new ResourceNotFoundException("Appointment", req.getAppointmentId()));
            if (linkedAppointment.getInvoice() != null) {
                throw new BusinessException("This appointment already has an invoice.");
            }
            if (linkedAppointment.getCustomer() == null
                    || !linkedAppointment.getCustomer().getId().equals(customer.getId())) {
                throw new BusinessException("The invoice customer must match the appointment customer.");
            }
            invoice.setAppointment(linkedAppointment);
        }
        if (req.getLocationId() != null) {
            Location selectedLocation = locationRepo.findByIdAndTenantId(req.getLocationId(), tenantId)
                    .orElseThrow(() -> new ResourceNotFoundException("Location", req.getLocationId()));
            if (linkedAppointment != null && linkedAppointment.getLocation() != null
                    && !linkedAppointment.getLocation().getId().equals(selectedLocation.getId())) {
                throw new BusinessException("The invoice location must match the appointment location.");
            }
            invoice.setLocation(selectedLocation);
        } else if (linkedAppointment != null) {
            invoice.setLocation(linkedAppointment.getLocation());
        }

        BigDecimal requestedTip = sumRequestedTip(req.getLineItems());
        requireTipsFeatureIfPositive(tenantId, requestedTip);

        List<InvoiceLineItem> items = buildLineItems(tenantId, req.getLineItems(), invoice);
        invoice.getLineItems().addAll(items);
        recalculateTotals(invoice);

        invoice = invoiceRepo.save(invoice);
        if (linkedAppointment != null) {
            linkedAppointment.setInvoice(invoice);
            apptRepo.save(linkedAppointment);
        }
        recordAudit(tenantId, "CREATED", "INVOICE", invoice.getId(), userId, null, snapshotInvoice(invoice));
        log.info("Invoice " + invoice.getInvoiceNumber() + " created for tenant " + tenantId);
        return toResponse(invoice);
    }

    @Override
    @Transactional
    public InvoiceResponse updateInvoice(UUID tenantId, Long invoiceId, InvoiceRequest req, Long userId) {
        Invoice invoice = invoiceRepo.findByIdAndTenantIdForUpdate(invoiceId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Invoice", invoiceId));
        if (invoice.getStatus() == InvoiceStatus.VOID)
            throw new BusinessException("Cannot edit a voided invoice");

        BigDecimal existingTip = invoice.getLineItems().stream()
                .filter(InvoiceLineItem::isTip)
                .map(InvoiceLineItem::getTotalPrice)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal requestedTip = sumRequestedTip(req.getLineItems());
        if (requestedTip.compareTo(existingTip) > 0) {
            requireTipsFeatureIfPositive(tenantId, requestedTip);
        }

        Map<String, Object> oldSnapshot = snapshotInvoice(invoice);

        invoice.getLineItems().clear();
        invoice.getLineItems().addAll(buildLineItems(tenantId, req.getLineItems(), invoice));
        ResolvedDiscount disc = resolveDiscount(tenantId, req.getDiscountCodeId(), req.getDiscountCode(),
                req.getDiscountType(), req.getDiscountValue());
        invoice.setDiscountCodeId(disc.codeId());
        invoice.setDiscountCode(disc.code());
        invoice.setDiscountType(disc.type());
        invoice.setDiscountValue(disc.value());
        invoice.setNotes(req.getNotes());
        recalculateTotals(invoice);
        if (invoice.getNetAmount().compareTo(invoice.getPaidAmount()) < 0) {
            throw new BusinessException("The revised invoice total cannot be less than payments already applied.");
        }
        refreshInvoicePaymentStatus(invoice);
        Invoice saved = invoiceRepo.save(invoice);
        recordDiffAudit(tenantId, "INVOICE", saved.getId(), userId, oldSnapshot, snapshotInvoice(saved));
        return toResponse(saved);
    }

    @Override
    @Transactional
    public InvoiceResponse voidInvoice(UUID tenantId, Long invoiceId, Long userId) {
        Invoice invoice = invoiceRepo.findByIdAndTenantIdForUpdate(invoiceId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Invoice", invoiceId));
        if (invoice.getPaidAmount().compareTo(BigDecimal.ZERO) > 0)
            throw new BusinessException("Cannot void an invoice with payments applied. Issue a refund first.");
        String oldStatus = invoice.getStatus() != null ? invoice.getStatus().name() : "";
        invoice.setStatus(InvoiceStatus.VOID);
        invoice.setVoidedAt(java.time.Instant.now());
        userRepo.findByIdAndTenantId(userId, tenantId).ifPresent(invoice::setVoidedBy);
        Invoice saved = invoiceRepo.save(invoice);
        Map<String, Object> newVal = new LinkedHashMap<>();
        newVal.put("invoiceNumber", saved.getInvoiceNumber());
        newVal.put("status", InvoiceStatus.VOID.name());
        newVal.put("event", "Invoice voided");
        recordAudit(tenantId, "DELETED", "INVOICE", saved.getId(), userId,
                Map.of("status", oldStatus), newVal);
        return toResponse(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public InvoiceResponse getInvoice(UUID tenantId, Long id) {
        return toResponse(findInvoiceOrThrow(tenantId, id));
    }

    @Override
    @Transactional(readOnly = true)
    public List<InvoiceResponse> getInvoices(UUID tenantId, LocalDate from, LocalDate to) {
        return invoiceRepo.findByDateRange(tenantId, from, to)
                .stream().map(this::toResponse).toList();
    }

    // ── PAYMENT POSTING ─────────────────────────────────────────────────────

    @Override
    @Transactional
    public void postPayment(UUID tenantId, PaymentRequest req, Long userId) {
        if ((req.getMethod() == PaymentMethod.STRIPE_ONLINE || req.getMethod() == PaymentMethod.STRIPE_TERMINAL)
                && !req.isStripeVerified()) {
            throw new BusinessException(
                    "Stripe payments must be verified directly with Stripe and cannot be recorded manually.");
        }
        ResolvedDiscount payDiscount = resolveDiscount(
                tenantId, req.getDiscountCodeId(), req.getDiscountCode(),
                req.getDiscountType(), req.getDiscountValue());
        boolean hasDiscount = !"NONE".equals(payDiscount.type())
                && payDiscount.value().compareTo(BigDecimal.ZERO) > 0;
        BigDecimal tipAmount = normalizeTipAmount(req.getTipAmount());
        requireTipsFeatureIfPositive(tenantId, tipAmount);
        if (req.getAmount() == null || req.getAmount().compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException("Payment amount cannot be negative.");
        }
        if (req.getAmount().compareTo(tipAmount) < 0) {
            throw new BusinessException("Payment amount cannot be less than the tip amount.");
        }
        if (req.getAmount().compareTo(BigDecimal.ZERO) == 0 && !hasDiscount) {
            throw new BusinessException("Payment amount must be greater than zero.");
        }
        Customer customer = customerRepo.findByIdAndTenantId(req.getCustomerId(), tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer", req.getCustomerId()));
        if (!customer.isActive())
            throw new BusinessException("Customer is inactive. Reactivate before posting payments.");

        Appointment appointment = null;
        if (req.getAppointmentId() != null) {
            appointment = apptRepo.findByIdAndTenantIdForUpdate(req.getAppointmentId(), tenantId)
                    .orElseThrow(() -> new ResourceNotFoundException("Appointment", req.getAppointmentId()));
            if (appointment.getCustomer() == null || !appointment.getCustomer().getId().equals(customer.getId())) {
                throw new BusinessException("Payment customer must match the appointment customer.");
            }
            if ((req.getInvoiceIds() == null || req.getInvoiceIds().isEmpty()) && appointment.getInvoice() != null) {
                req.setInvoiceIds(List.of(appointment.getInvoice().getId()));
            }
        }

        Payment existing = appointment == null ? null
                : paymentRepo
                        .findByTenantIdAndAppointmentIdForUpdate(tenantId, req.getAppointmentId()).orElse(null);

        List<Long> requestedIds = req.getInvoiceIds() == null ? new ArrayList<>()
                : new ArrayList<>(req.getInvoiceIds());
        if (existing != null && requestedIds.isEmpty()) {
            existing.getInvoiceLinks().forEach(link -> requestedIds.add(link.getInvoice().getId()));
        }
        if (new HashSet<>(requestedIds).size() != requestedIds.size()) {
            throw new BusinessException("An invoice may only be allocated once per payment.");
        }
        List<Long> idsToLock = new ArrayList<>(requestedIds);
        if (existing != null) {
            existing.getInvoiceLinks().forEach(link -> idsToLock.add(link.getInvoice().getId()));
        }
        List<Long> sortedIdsToLock = idsToLock.stream().distinct().sorted().toList(); // stable lock order prevents
                                                                                      // deadlocks

        Map<Long, Invoice> lockedInvoices = new HashMap<>();
        for (Long id : sortedIdsToLock) {
            Invoice invoice = invoiceRepo.findByIdAndTenantIdForUpdate(id, tenantId)
                    .orElseThrow(() -> new ResourceNotFoundException("Invoice", id));
            if (!invoice.getCustomer().getId().equals(customer.getId())) {
                throw new BusinessException("Payment and invoice must belong to the same customer.");
            }
            lockedInvoices.put(id, invoice);
        }
        List<Invoice> invoices = requestedIds.stream().map(lockedInvoices::get).toList();
        for (Invoice invoice : invoices) {
            if (invoice.getStatus() == InvoiceStatus.VOID)
                throw new BusinessException("Cannot post payment to voided invoice: " + invoice.getInvoiceNumber());
        }

        Payment payment = existing;
        boolean isUpdate = payment != null;
        BigDecimal oldTip = isUpdate && payment.getTipAmount() != null
                ? payment.getTipAmount().setScale(2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        Map<String, Object> oldPaymentSnapshot = isUpdate ? snapshotPayment(payment) : null;
        if (payment == null) {
            payment = new Payment();
            payment.setTenantId(tenantId);
            payment.setPaymentNumber(generatePaymentNumber(tenantId));
            payment.setCustomer(customer);
            payment.setAppointment(appointment);
            userRepo.findByIdAndTenantId(userId, tenantId).ifPresent(payment::setCreatedBy);
        } else {
            if (!payment.getCustomer().getId().equals(customer.getId())) {
                throw new BusinessException("Existing appointment payment belongs to a different customer.");
            }
            BigDecimal alreadyRefunded = Optional.ofNullable(
                    refundRepo.totalRefundedForPayment(tenantId, payment.getId())).orElse(BigDecimal.ZERO);
            if (alreadyRefunded.compareTo(BigDecimal.ZERO) > 0) {
                throw new BusinessException(
                        "A payment with an issued refund cannot be edited. Record a separate payment instead.");
            }
            // Remove the old allocations from invoice balances before applying the edited
            // payment.
            for (PaymentInvoiceLink oldLink : new ArrayList<>(payment.getInvoiceLinks())) {
                Invoice oldInvoice = lockedInvoices.get(oldLink.getInvoice().getId());
                BigDecimal adjusted = oldInvoice.getPaidAmount().subtract(oldLink.getAmountApplied())
                        .max(BigDecimal.ZERO);
                oldInvoice.setPaidAmount(adjusted);
                refreshInvoicePaymentStatus(oldInvoice);
                invoiceRepo.save(oldInvoice);
            }
            payment.getInvoiceLinks().clear();
        }

        BigDecimal tipDelta = isUpdate ? tipAmount.subtract(oldTip) : tipAmount;
        if (!invoices.isEmpty() && tipDelta.compareTo(BigDecimal.ZERO) != 0) {
            adjustInvoiceTipLine(tenantId, invoices.get(0), tipDelta);
        }

        BigDecimal appliedDiscountAmount = BigDecimal.ZERO;
        if (hasDiscount) {
            if (!invoices.isEmpty()) {
                appliedDiscountAmount = applyDiscountToInvoices(tenantId, userId, invoices, payDiscount);
            } else if (appointment != null) {
                BigDecimal baseCharge = appointment.getChargeAmount() != null
                        ? appointment.getChargeAmount()
                        : BigDecimal.ZERO;
                appliedDiscountAmount = computeDiscountAmount(baseCharge, payDiscount.type(), payDiscount.value());
            } else {
                appliedDiscountAmount = payDiscount.value().setScale(2, RoundingMode.HALF_UP);
            }
        }
        if (req.getAmount().compareTo(BigDecimal.ZERO) == 0 && appliedDiscountAmount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("Payment amount must be greater than zero.");
        }

        payment.setMethod(req.getMethod());
        payment.setAmount(req.getAmount().setScale(2, RoundingMode.HALF_UP));
        payment.setTipAmount(tipAmount);
        payment.setPaymentDate(req.getPaymentDate() != null ? req.getPaymentDate() : LocalDate.now());
        payment.setDiscountCodeId(payDiscount.codeId());
        payment.setDiscountCode(payDiscount.code());
        payment.setDiscountType(payDiscount.type());
        payment.setDiscountValue(payDiscount.value());
        payment.setDiscountAmount(appliedDiscountAmount);
        payment.setReference(req.getReference());
        payment.setNotes(req.getNotes());

        BigDecimal remaining = req.getAmount();
        Map<Long, BigDecimal> allocations = req.getAllocation();
        if (allocations != null && !requestedIds.containsAll(allocations.keySet())) {
            throw new BusinessException("An allocation was supplied for an invoice not included in invoiceIds.");
        }
        for (Invoice invoice : invoices) {
            BigDecimal balance = invoice.getNetAmount().subtract(invoice.getPaidAmount()).max(BigDecimal.ZERO);
            BigDecimal requested = allocations == null ? null : allocations.get(invoice.getId());
            if (requested != null) {
                if (requested.compareTo(BigDecimal.ZERO) <= 0)
                    throw new BusinessException("Allocation amounts must be positive.");
                if (requested.compareTo(balance) > 0)
                    throw new BusinessException(
                            "Allocation exceeds the remaining balance for " + invoice.getInvoiceNumber());
                if (requested.compareTo(remaining) > 0)
                    throw new BusinessException("Total allocated amount exceeds payment amount.");
            }
            BigDecimal applying = requested != null ? requested : remaining.min(balance);
            if (applying.compareTo(BigDecimal.ZERO) <= 0)
                continue;

            PaymentInvoiceLink link = new PaymentInvoiceLink();
            link.setTenantId(tenantId);
            link.setPayment(payment);
            link.setInvoice(invoice);
            link.setAmountApplied(applying);
            payment.getInvoiceLinks().add(link);

            invoice.setPaidAmount(invoice.getPaidAmount().add(applying).setScale(2, RoundingMode.HALF_UP));
            refreshInvoicePaymentStatus(invoice);
            invoiceRepo.save(invoice);
            remaining = remaining.subtract(applying);
        }
        payment = paymentRepo.save(payment);
        if (isUpdate) {
            recordDiffAudit(tenantId, "PAYMENT", payment.getId(), userId, oldPaymentSnapshot, snapshotPayment(payment));
        } else {
            recordAudit(tenantId, "CREATED", "PAYMENT", payment.getId(), userId, null, snapshotPayment(payment));
        }
        log.info("Payment " + payment.getPaymentNumber() + " posted/updated for tenant " + tenantId);
    }

    private void recordAudit(UUID tenantId, String action, String entityType, Long entityId, Long userId,
            Map<String, Object> oldValue, Map<String, Object> newValue) {
        if (auditLogService != null) {
            auditLogService.record(tenantId, action, entityType, entityId, userId, oldValue, newValue);
        }
    }

    private void recordDiffAudit(UUID tenantId, String entityType, Long entityId, Long userId,
            Map<String, Object> oldSnapshot, Map<String, Object> newSnapshot) {
        Map<String, Object> oldDiff = new LinkedHashMap<>();
        Map<String, Object> newDiff = new LinkedHashMap<>();
        Set<String> keys = new LinkedHashSet<>(oldSnapshot.keySet());
        keys.addAll(newSnapshot.keySet());
        for (String key : keys) {
            Object before = oldSnapshot.get(key);
            Object after = newSnapshot.get(key);
            if (!Objects.equals(before, after)) {
                oldDiff.put(key, before);
                newDiff.put(key, after);
            }
        }
        if (!oldDiff.isEmpty()) {
            recordAudit(tenantId, "UPDATED", entityType, entityId, userId, oldDiff, newDiff);
        }
    }

    private Map<String, Object> snapshotInvoice(Invoice inv) {
        Map<String, Object> m = new LinkedHashMap<>();
        if (inv.getInvoiceNumber() != null)
            m.put("invoiceNumber", inv.getInvoiceNumber());
        if (inv.getCustomer() != null) {
            m.put("customer", inv.getCustomer().getFirstName() + " " + inv.getCustomer().getLastName());
        }
        if (inv.getStatus() != null)
            m.put("status", inv.getStatus().name());
        if (inv.getGrossAmount() != null)
            m.put("grossAmount", inv.getGrossAmount().setScale(2, RoundingMode.HALF_UP).toPlainString());
        if (inv.getDiscountCode() != null && !inv.getDiscountCode().isBlank()) {
            m.put("discountCode", inv.getDiscountCode());
        }
        if (inv.getDiscountType() != null)
            m.put("discountType", inv.getDiscountType());
        if (inv.getDiscountValue() != null)
            m.put("discountValue", inv.getDiscountValue().setScale(2, RoundingMode.HALF_UP).toPlainString());
        if (inv.getNetAmount() != null)
            m.put("netAmount", inv.getNetAmount().setScale(2, RoundingMode.HALF_UP).toPlainString());
        if (inv.getDueDate() != null)
            m.put("dueDate", inv.getDueDate().toString());
        if (inv.getLineItems() != null && !inv.getLineItems().isEmpty()) {
            String lines = inv.getLineItems().stream()
                    .map(li -> li.getDescription() + " x" + li.getQuantity().stripTrailingZeros().toPlainString()
                            + " ($" + li.getUnitPrice().setScale(2, RoundingMode.HALF_UP).toPlainString() + ")")
                    .collect(Collectors.joining(", "));
            m.put("items", lines);
        }
        if (inv.getNotes() != null && !inv.getNotes().isBlank())
            m.put("notes", inv.getNotes());
        return m;
    }

    private Map<String, Object> snapshotPayment(Payment p) {
        Map<String, Object> m = new LinkedHashMap<>();
        if (p.getPaymentNumber() != null)
            m.put("paymentNumber", p.getPaymentNumber());
        if (p.getCustomer() != null) {
            m.put("customer", p.getCustomer().getFirstName() + " " + p.getCustomer().getLastName());
        }
        if (p.getAmount() != null)
            m.put("amount", p.getAmount().setScale(2, RoundingMode.HALF_UP).toPlainString());
        if (p.getTipAmount() != null && p.getTipAmount().compareTo(BigDecimal.ZERO) > 0) {
            m.put("tipAmount", p.getTipAmount().setScale(2, RoundingMode.HALF_UP).toPlainString());
        }
        if (p.getMethod() != null)
            m.put("method", p.getMethod().name());
        if (p.getPaymentDate() != null)
            m.put("paymentDate", p.getPaymentDate().toString());
        if (p.getReference() != null && !p.getReference().isBlank())
            m.put("reference", p.getReference());
        if (p.getDiscountCode() != null && !p.getDiscountCode().isBlank())
            m.put("discountCode", p.getDiscountCode());
        if (p.getDiscountAmount() != null && p.getDiscountAmount().compareTo(BigDecimal.ZERO) > 0) {
            m.put("discountAmount", p.getDiscountAmount().setScale(2, RoundingMode.HALF_UP).toPlainString());
        }
        if (p.getInvoiceLinks() != null && !p.getInvoiceLinks().isEmpty()) {
            String invNums = p.getInvoiceLinks().stream()
                    .map(l -> l.getInvoice().getInvoiceNumber())
                    .collect(Collectors.joining(", "));
            m.put("invoices", invNums);
        }
        if (p.getNotes() != null && !p.getNotes().isBlank())
            m.put("notes", p.getNotes());
        return m;
    }

    private void refreshInvoicePaymentStatus(Invoice invoice) {
        if (invoice.getStatus() == InvoiceStatus.VOID)
            return;
        if (invoice.getPaidAmount().compareTo(invoice.getNetAmount()) >= 0) {
            invoice.setStatus(InvoiceStatus.PAID);
        } else if (invoice.getPaidAmount().compareTo(BigDecimal.ZERO) > 0) {
            invoice.setStatus(InvoiceStatus.PARTIAL);
        } else {
            invoice.setStatus(InvoiceStatus.ISSUED);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<com.yourowncrm.dto.response.PaymentResponse> getPayments(
            UUID tenantId, Long invoiceId, LocalDate from, LocalDate to) {

        List<com.yourowncrm.model.Payment> payments;

        if (invoiceId != null) {
            payments = paymentRepo.findByInvoiceId(tenantId, invoiceId);
        } else if (from != null || to != null) {
            LocalDate effectiveFrom = from != null ? from : LocalDate.of(1900, 1, 1);
            LocalDate effectiveTo = to != null ? to : LocalDate.of(2999, 12, 31);
            payments = paymentRepo.findByDateRange(tenantId, effectiveFrom, effectiveTo);
        } else {
            payments = paymentRepo.findByTenantIdOrderByPaymentDateDesc(tenantId);
        }

        return payments.stream().map(p -> {
            com.yourowncrm.dto.response.PaymentResponse r = new com.yourowncrm.dto.response.PaymentResponse();
            r.id = p.getId();
            r.paymentNumber = p.getPaymentNumber();
            r.customerId = p.getCustomer().getId();
            r.customerFullName = p.getCustomer().getFirstName() + " " + p.getCustomer().getLastName();
            r.amount = p.getAmount();
            r.tipAmount = p.getTipAmount() != null ? p.getTipAmount() : BigDecimal.ZERO;
            r.discountAmount = p.getDiscountAmount();
            r.discountCode = p.getDiscountCode();
            r.method = p.getMethod() != null ? p.getMethod().name() : null;
            r.reference = p.getReference();
            r.paymentDate = p.getPaymentDate();
            r.notes = p.getNotes();
            r.invoiceNumbers = p.getInvoiceLinks().stream()
                    .map(l -> l.getInvoice().getInvoiceNumber())
                    .toList();
            if (p.getAppointment() != null) {
                Appointment appt = p.getAppointment();
                r.appointmentId = appt.getId();
                r.chargeAmount = appt.getChargeAmount();
                if (appt.getResource() != null) {
                    r.resourceName = appt.getResource().getName();
                }
                Location loc = appt.getLocation() != null
                        ? appt.getLocation()
                        : (appt.getResource() != null ? appt.getResource().getLocation() : null);
                if (loc != null) {
                    r.locationName = loc.getName();
                    r.locationAddress = formatLocationAddress(loc);
                }
            }
            if (r.chargeAmount == null && !p.getInvoiceLinks().isEmpty()) {
                r.chargeAmount = p.getInvoiceLinks().stream()
                        .map(l -> l.getInvoice().getGrossAmount())
                        .filter(Objects::nonNull)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
            }
            if (p.getCreatedBy() != null) {
                r.postedBy = p.getCreatedBy().getFirstName() + " " + p.getCreatedBy().getLastName();
            }
            return r;
        }).toList();
    }

    private String formatLocationAddress(Location loc) {
        List<String> parts = new ArrayList<>();
        if (loc.getAddress1() != null && !loc.getAddress1().isBlank())
            parts.add(loc.getAddress1().trim());
        String cityStateZip = java.util.stream.Stream.of(
                loc.getCity(),
                java.util.stream.Stream.of(loc.getState(), loc.getZip())
                        .filter(s -> s != null && !s.isBlank())
                        .collect(Collectors.joining(" ")))
                .filter(s -> s != null && !s.isBlank()).collect(Collectors.joining(", "));
        if (!cityStateZip.isBlank())
            parts.add(cityStateZip);
        return String.join(", ", parts);
    }

    // ── REPORTING ────────────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public ReportSummary getDailyReport(UUID tenantId, LocalDate date) {
        return buildReport(tenantId, date, date, "DAILY", date.toString());
    }

    @Override
    @Transactional(readOnly = true)
    public ReportSummary getMonthlyReport(UUID tenantId, int year, int month) {
        LocalDate from = LocalDate.of(year, month, 1);
        LocalDate to = from.withDayOfMonth(from.lengthOfMonth());
        return buildReport(tenantId, from, to, "MONTHLY", String.format("%d-%02d", year, month));
    }

    @Override
    @Transactional(readOnly = true)
    public ReportSummary getYtdReport(UUID tenantId, int year) {
        LocalDate from = LocalDate.of(year, 1, 1);
        LocalDate to = LocalDate.of(year, 12, 31).isAfter(LocalDate.now())
                ? LocalDate.now()
                : LocalDate.of(year, 12, 31);
        return buildReport(tenantId, from, to, "YTD", String.valueOf(year));
    }

    private ReportSummary buildReport(UUID tenantId, LocalDate from, LocalDate to,
            String period, String label) {
        List<Appointment> appts = apptRepo.findByDateRange(tenantId, from, to);
        List<Invoice> invoices = invoiceRepo.findByDateRange(tenantId, from, to);
        List<Payment> payments = paymentRepo.findByDateRange(tenantId, from, to);

        int total = appts.size();
        int completed = (int) appts.stream()
                .filter(a -> a.getVisitStatus().isTerminal() && a.getVisitStatus().isChargeable()).count();
        int cancelled = (int) appts.stream()
                .filter(a -> "Cancelled".equalsIgnoreCase(a.getVisitStatus().getName())).count();

        BigDecimal gross = invoices.stream()
                .map(Invoice::getGrossAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal tipsBilled = invoices.stream()
                .filter(i -> i.getStatus() != InvoiceStatus.VOID)
                .flatMap(i -> i.getLineItems().stream())
                .filter(InvoiceLineItem::isTip)
                .map(InvoiceLineItem::getTotalPrice)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal totalTips = payments.stream()
                .map(Payment::getTipAmount)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal paymentsCollected = payments.stream()
                .map(Payment::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal refundsIssued = refundRepo.findByDateRange(tenantId, from, to).stream()
                .map(Refund::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal collected = paymentsCollected.subtract(refundsIssued);
        BigDecimal serviceCollected = collected.subtract(totalTips).max(BigDecimal.ZERO).setScale(2,
                RoundingMode.HALF_UP);
        BigDecimal outstanding = invoices.stream()
                .filter(i -> i.getStatus() != InvoiceStatus.VOID)
                .map(i -> i.getNetAmount().subtract(i.getPaidAmount()))
                .filter(b -> b.compareTo(BigDecimal.ZERO) > 0)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        Map<String, BigDecimal> byType = appts.stream()
                .filter(a -> a.getVisitType() != null)
                .collect(Collectors.groupingBy(
                        a -> a.getVisitType().getName(),
                        Collectors.reducing(BigDecimal.ZERO, Appointment::getChargeAmount, BigDecimal::add)));

        Map<String, Integer> byStatus = appts.stream()
                .collect(Collectors.groupingBy(
                        a -> a.getVisitStatus().getName(),
                        Collectors.summingInt(a -> 1)));

        List<ReportSummary.ResourceUtilization> utilization = new ArrayList<>();
        appts.stream()
                .filter(a -> a.getResource() != null)
                .collect(Collectors.groupingBy(a -> a.getResource().getId()))
                .forEach((rId, list) -> {
                    ReportSummary.ResourceUtilization u = new ReportSummary.ResourceUtilization();
                    u.setEntityId(rId);
                    u.setEntityName(list.get(0).getResource().getName());
                    u.setEntityType("RESOURCE");
                    u.setTotalMinutes(list.stream().mapToInt(Appointment::getDurationMin).sum());
                    u.setAppointmentCount(list.size());
                    utilization.add(u);
                });

        ReportSummary summary = new ReportSummary();
        summary.setPeriod(period);
        summary.setLabel(label);
        summary.setTotalAppointments(total);
        summary.setCompletedAppointments(completed);
        summary.setCancelledAppointments(cancelled);
        summary.setGrossBilled(gross);
        summary.setTotalCollected(collected);
        summary.setTotalTips(totalTips);
        summary.setTipsBilled(tipsBilled);
        summary.setServiceCollected(serviceCollected);
        summary.setOutstanding(outstanding);
        summary.setCompletionRate(total > 0 ? (double) completed / total * 100 : 0);
        summary.setRevenueByVisitType(byType);
        summary.setAppointmentsByStatus(byStatus);
        summary.setResourceUtilization(utilization);
        return summary;
    }

    // ── PRIVATE HELPERS ──────────────────────────────────────────────────────

    private String generateInvoiceNumber(UUID tenantId) {
        return String.format("INV-%04d", invoiceRepo.nextInvoiceNumber());
    }

    private String generatePaymentNumber(UUID tenantId) {
        return String.format("PAY-%04d", paymentRepo.nextPaymentNumber());
    }

    private List<InvoiceLineItem> buildLineItems(
            UUID tenantId, List<InvoiceRequest.LineItemRequest> requests, Invoice invoice) {
        if (requests == null || requests.isEmpty()) {
            throw new BusinessException("An invoice must contain at least one line item.");
        }
        List<InvoiceLineItem> items = new ArrayList<>();
        BigDecimal consolidatedTip = BigDecimal.ZERO;
        String tipDescription = "Tips";
        ChargeCode tipChargeCodeEntity = resolveConfiguredTipChargeCode(tenantId);
        String tipChargeCode = tipChargeCodeEntity != null ? tipChargeCodeEntity.getCode() : "TIP";

        for (int i = 0; i < requests.size(); i++) {
            InvoiceRequest.LineItemRequest req = requests.get(i);
            if (req.getQuantity() == null || req.getQuantity().compareTo(BigDecimal.ZERO) <= 0) {
                throw new BusinessException("Invoice line item quantity must be greater than zero.");
            }
            if (req.getUnitPrice() == null || req.getUnitPrice().compareTo(BigDecimal.ZERO) < 0) {
                throw new BusinessException("Invoice line item unit price cannot be negative or null.");
            }
            if (req.isTip()) {
                BigDecimal lineTip = req.getUnitPrice().multiply(req.getQuantity()).setScale(2, RoundingMode.HALF_UP);
                if (lineTip.compareTo(BigDecimal.ZERO) > 0) {
                    consolidatedTip = consolidatedTip.add(lineTip);
                    if (req.getDescription() != null && !req.getDescription().isBlank()) {
                        tipDescription = req.getDescription().trim();
                    }
                    if (req.getChargeCodeId() != null) {
                        tipChargeCodeEntity = chargeCodeRepo.findByIdAndTenantId(req.getChargeCodeId(), tenantId)
                                .orElseThrow(() -> new ResourceNotFoundException("ChargeCode", req.getChargeCodeId()));
                        tipChargeCode = tipChargeCodeEntity.getCode();
                    } else if (tipChargeCodeEntity == null
                            && req.getChargeCode() != null && !req.getChargeCode().isBlank()) {
                        tipChargeCode = req.getChargeCode().trim();
                    }
                }
                continue;
            }
            InvoiceLineItem item = new InvoiceLineItem();
            item.setTenantId(tenantId);
            item.setInvoice(invoice);
            item.setDescription(req.getDescription());
            item.setChargeCodeStr(req.getChargeCode());
            item.setQuantity(req.getQuantity());
            item.setUnitPrice(req.getUnitPrice());
            item.setTip(false);
            item.setSortOrder((short) items.size());
            if (req.getChargeCodeId() != null) {
                item.setChargeCode(chargeCodeRepo.findByIdAndTenantId(req.getChargeCodeId(), tenantId)
                        .orElseThrow(() -> new ResourceNotFoundException("ChargeCode", req.getChargeCodeId())));
            }
            items.add(item);
        }
        if (consolidatedTip.compareTo(BigDecimal.ZERO) > 0) {
            InvoiceLineItem tipItem = new InvoiceLineItem();
            tipItem.setTenantId(tenantId);
            tipItem.setInvoice(invoice);
            tipItem.setDescription(tipDescription);
            tipItem.setChargeCode(tipChargeCodeEntity);
            tipItem.setChargeCodeStr(tipChargeCode);
            tipItem.setQuantity(BigDecimal.ONE);
            tipItem.setUnitPrice(consolidatedTip.setScale(2, RoundingMode.HALF_UP));
            tipItem.setTip(true);
            tipItem.setSortOrder((short) items.size());
            items.add(tipItem);
        }
        if (items.isEmpty()) {
            throw new BusinessException("An invoice must contain at least one non-zero line item.");
        }
        return items;
    }

    private void validateDiscount(String type, BigDecimal value) {
        if (value == null || value.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException("Discount value cannot be negative.");
        }
        if (!Set.of("NONE", "PCT", "FLAT").contains(type)) {
            throw new BusinessException("Discount type must be NONE, PCT or FLAT.");
        }
        if ("PCT".equals(type) && value.compareTo(new BigDecimal("100")) > 0) {
            throw new BusinessException("Percentage discount cannot exceed 100%.");
        }
        if ("NONE".equals(type) && value.compareTo(BigDecimal.ZERO) != 0) {
            throw new BusinessException("Discount value must be zero when discount type is NONE.");
        }
    }

    private void recalculateTotals(Invoice invoice) {
        BigDecimal gross = invoice.getLineItems().stream()
                .map(InvoiceLineItem::getTotalPrice)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
        invoice.setGrossAmount(gross);

        BigDecimal discountableSubtotal = discountableSubtotal(invoice);
        BigDecimal discount = computeDiscountAmount(discountableSubtotal, invoice.getDiscountType(),
                invoice.getDiscountValue());
        invoice.setNetAmount(gross.subtract(discount).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP));
    }

    private BigDecimal discountableSubtotal(Invoice invoice) {
        return invoice.getLineItems().stream()
                .filter(li -> !li.isTip())
                .map(InvoiceLineItem::getTotalPrice)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal normalizeTipAmount(BigDecimal rawTip) {
        if (rawTip == null)
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        if (rawTip.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException("Tip amount cannot be negative.");
        }
        return rawTip.setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal sumRequestedTip(List<InvoiceRequest.LineItemRequest> items) {
        if (items == null || items.isEmpty())
            return BigDecimal.ZERO;
        return items.stream()
                .filter(InvoiceRequest.LineItemRequest::isTip)
                .map(li -> {
                    BigDecimal qty = li.getQuantity() != null ? li.getQuantity() : BigDecimal.ONE;
                    BigDecimal price = li.getUnitPrice() != null ? li.getUnitPrice() : BigDecimal.ZERO;
                    return price.multiply(qty);
                })
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
    }

    private void requireTipsFeatureIfPositive(UUID tenantId, BigDecimal tipAmount) {
        if (tipAmount != null && tipAmount.compareTo(BigDecimal.ZERO) > 0 && tenantFeatureService != null) {
            tenantFeatureService.requireEnabled(
                    tenantId,
                    TenantFeatureKey.ADD_TIPS,
                    "Add Tips feature is not enabled for this tenant.");
        }
    }

    private ChargeCode resolveConfiguredTipChargeCode(UUID tenantId) {
        if (tenantFeatureService == null) {
            return null;
        }
        Optional<ChargeCode> opt = tenantFeatureService.resolveTipChargeCode(tenantId);
        return opt != null ? opt.orElse(null) : null;
    }

    private void adjustInvoiceTipLine(UUID tenantId, Invoice invoice, BigDecimal delta) {
        if (delta == null || delta.compareTo(BigDecimal.ZERO) == 0)
            return;

        List<InvoiceLineItem> existingTips = invoice.getLineItems().stream()
                .filter(InvoiceLineItem::isTip)
                .toList();
        BigDecimal currentTip = existingTips.stream()
                .map(InvoiceLineItem::getTotalPrice)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal nextTip = currentTip.add(delta).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);

        if (nextTip.compareTo(BigDecimal.ZERO) == 0) {
            invoice.getLineItems().removeIf(InvoiceLineItem::isTip);
        } else {
            ChargeCode tipCc = resolveConfiguredTipChargeCode(tenantId);
            String tipCode = tipCc != null ? tipCc.getCode() : "TIP";
            if (!existingTips.isEmpty()) {
                InvoiceLineItem primary = existingTips.get(0);
                primary.setDescription("Tips");
                primary.setChargeCode(tipCc);
                primary.setChargeCodeStr(tipCode);
                primary.setQuantity(BigDecimal.ONE);
                primary.setUnitPrice(nextTip);
                for (int i = 1; i < existingTips.size(); i++) {
                    invoice.getLineItems().remove(existingTips.get(i));
                }
            } else {
                InvoiceLineItem tipItem = new InvoiceLineItem();
                tipItem.setTenantId(tenantId);
                tipItem.setInvoice(invoice);
                tipItem.setDescription("Tips");
                tipItem.setChargeCode(tipCc);
                tipItem.setChargeCodeStr(tipCode);
                tipItem.setQuantity(BigDecimal.ONE);
                tipItem.setUnitPrice(nextTip);
                tipItem.setTip(true);
                tipItem.setSortOrder((short) invoice.getLineItems().size());
                invoice.getLineItems().add(tipItem);
            }
        }

        recalculateTotals(invoice);
        refreshInvoicePaymentStatus(invoice);
        invoiceRepo.save(invoice);
    }

    private BigDecimal computeDiscountAmount(BigDecimal gross, String type, BigDecimal value) {
        if (gross == null || gross.compareTo(BigDecimal.ZERO) <= 0 || value == null
                || value.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        BigDecimal discount = BigDecimal.ZERO;
        if ("PCT".equals(type)) {
            discount = gross.multiply(value).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        } else if ("FLAT".equals(type)) {
            discount = value;
        }
        return discount.min(gross).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
    }

    private record ResolvedDiscount(Long codeId, String code, String type, BigDecimal value) {
    }

    private ResolvedDiscount resolveDiscount(UUID tenantId, Long discountCodeId, String discountCode,
            String rawType, BigDecimal rawValue) {
        Long resolvedId = discountCodeId;
        String resolvedCode = discountCode != null && !discountCode.isBlank() ? discountCode.trim() : null;
        String type = rawType != null && !rawType.isBlank() ? rawType.trim().toUpperCase(Locale.ROOT) : "NONE";
        BigDecimal value = rawValue != null ? rawValue : BigDecimal.ZERO;

        if (discountCodeId != null && discountCodeRepo != null) {
            DiscountCode dc = discountCodeRepo.findByIdAndTenantId(discountCodeId, tenantId)
                    .orElseThrow(() -> new ResourceNotFoundException("DiscountCode", discountCodeId));
            resolvedId = dc.getId();
            resolvedCode = dc.getCode();
            if ("NONE".equals(type)) {
                type = dc.getDiscountType();
                value = dc.getDiscountValue() != null ? dc.getDiscountValue() : BigDecimal.ZERO;
            }
        }
        validateDiscount(type, value);
        if ("NONE".equals(type)) {
            resolvedId = null;
            resolvedCode = null;
            value = BigDecimal.ZERO;
        }
        return new ResolvedDiscount(resolvedId, resolvedCode, type, value.setScale(2, RoundingMode.HALF_UP));
    }

    private BigDecimal applyDiscountToInvoices(UUID tenantId, Long userId,
            List<Invoice> invoices, ResolvedDiscount disc) {
        BigDecimal totalApplied = BigDecimal.ZERO;
        BigDecimal remainingFlat = disc.value();

        for (Invoice inv : invoices) {
            Map<String, Object> oldSnap = snapshotInvoice(inv);
            BigDecimal invDiscVal;
            if ("FLAT".equals(disc.type()) && invoices.size() > 1) {
                BigDecimal discountable = discountableSubtotal(inv);
                invDiscVal = discountable.min(remainingFlat).max(BigDecimal.ZERO);
                remainingFlat = remainingFlat.subtract(invDiscVal);
            } else {
                invDiscVal = disc.value();
            }

            inv.setDiscountCodeId(disc.codeId());
            inv.setDiscountCode(disc.code());
            inv.setDiscountType(disc.type());
            inv.setDiscountValue(invDiscVal.setScale(2, RoundingMode.HALF_UP));
            recalculateTotals(inv);
            if (inv.getNetAmount().compareTo(inv.getPaidAmount()) < 0) {
                throw new BusinessException("Discount on invoice " + inv.getInvoiceNumber()
                        + " cannot reduce total below payments already applied.");
            }
            refreshInvoicePaymentStatus(inv);
            invoiceRepo.save(inv);
            recordDiffAudit(tenantId, "INVOICE", inv.getId(), userId, oldSnap, snapshotInvoice(inv));

            BigDecimal gross = inv.getGrossAmount() != null ? inv.getGrossAmount() : BigDecimal.ZERO;
            BigDecimal net = inv.getNetAmount() != null ? inv.getNetAmount() : BigDecimal.ZERO;
            totalApplied = totalApplied.add(gross.subtract(net).max(BigDecimal.ZERO));
        }
        return totalApplied.setScale(2, RoundingMode.HALF_UP);
    }

    private Invoice findInvoiceOrThrow(UUID tenantId, Long id) {
        return invoiceRepo.findByIdAndTenantId(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Invoice", id));
    }

    private InvoiceResponse toResponse(Invoice inv) {
        List<InvoiceResponse.LineItemResponse> lines = inv.getLineItems().stream()
                .map(li -> {
                    InvoiceResponse.LineItemResponse r = new InvoiceResponse.LineItemResponse();
                    r.setId(li.getId());
                    r.setDescription(li.getDescription());
                    r.setChargeCode(li.getChargeCodeStr());
                    r.setQuantity(li.getQuantity());
                    r.setUnitPrice(li.getUnitPrice());
                    r.setTotalPrice(li.getTotalPrice());
                    r.setTip(li.isTip());
                    return r;
                }).toList();

        InvoiceResponse r = new InvoiceResponse();
        r.setId(inv.getId());
        r.setInvoiceNumber(inv.getInvoiceNumber());
        r.setCustomerId(inv.getCustomer().getId());
        r.setCustomerFullName(inv.getCustomer().getFirstName() + " " + inv.getCustomer().getLastName());
        r.setCustomerPhone(inv.getCustomer().getPhone());
        r.setAppointmentId(inv.getAppointment() != null ? inv.getAppointment().getId() : null);
        r.setInvoiceDate(inv.getInvoiceDate());
        r.setDueDate(inv.getDueDate());
        r.setGrossAmount(inv.getGrossAmount());
        r.setDiscountCodeId(inv.getDiscountCodeId());
        r.setDiscountCode(inv.getDiscountCode());
        r.setDiscountType(inv.getDiscountType());
        r.setDiscountValue(inv.getDiscountValue());
        BigDecimal discAmt = inv.getGrossAmount() != null && inv.getNetAmount() != null
                ? inv.getGrossAmount().subtract(inv.getNetAmount()).max(BigDecimal.ZERO)
                : BigDecimal.ZERO;
        r.setDiscountAmount(discAmt);
        r.setNetAmount(inv.getNetAmount());
        r.setPaidAmount(inv.getPaidAmount());
        r.setBalanceDue(inv.getNetAmount().subtract(inv.getPaidAmount()).max(BigDecimal.ZERO));
        r.setStatus(inv.getStatus());
        r.setNotes(inv.getNotes());
        r.setLineItems(lines);
        return r;
    }
}
