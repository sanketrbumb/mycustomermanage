package com.yourowncrm.controller;

import com.yourowncrm.dto.request.AppointmentRequest;
import com.yourowncrm.model.ApptCharge;
import com.yourowncrm.model.AppointmentNotes;
import com.yourowncrm.repository.ApptChargeRepository;
import com.yourowncrm.repository.AppointmentNotesRepository;
import com.yourowncrm.repository.AppointmentRepository;
import com.yourowncrm.repository.CustomerRepository;
import com.yourowncrm.repository.PaymentRepository;
import com.yourowncrm.dto.response.AppointmentResponse;
import com.yourowncrm.dto.response.AvailabilityConflict;
import com.yourowncrm.security.JwtTokenProvider;
import com.yourowncrm.service.AppointmentService;
import com.yourowncrm.model.Appointment;
import com.yourowncrm.exception.ResourceNotFoundException;
import org.springframework.transaction.annotation.Transactional;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/appointments")
public class AppointmentController {

    private final AppointmentService          service;
    private final JwtTokenProvider            jwtProvider;
    private final AppointmentNotesRepository  notesRepo;
    private final AppointmentRepository       apptRepo;
    private final ApptChargeRepository        chargeRepo;
    private final PaymentRepository           paymentRepo;
    private final CustomerRepository          customerRepo;

    @Autowired
    public AppointmentController(AppointmentService service,
                                  JwtTokenProvider jwtProvider,
                                  AppointmentNotesRepository notesRepo,
                                  AppointmentRepository apptRepo,
                                  ApptChargeRepository chargeRepo,
                                  PaymentRepository paymentRepo,
                                  CustomerRepository customerRepo) {
        this.service      = service;
        this.jwtProvider  = jwtProvider;
        this.notesRepo    = notesRepo;
        this.apptRepo     = apptRepo;
        this.chargeRepo   = chargeRepo;
        this.paymentRepo  = paymentRepo;
        this.customerRepo = customerRepo;
    }

    @GetMapping("/daily")
    @PreAuthorize("hasAnyAuthority('SCHEDULE_VIEW','APPOINTMENT_VIEW_ANY','APPOINTMENT_VIEW_OWN')")
    public List<AppointmentResponse> getDailySchedule(
            @RequestHeader("Authorization") String token,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) Long locationId) {
        UUID tenantId = jwtProvider.getTenantId(token.substring(7));
        return service.getDailySchedule(tenantId, date, locationId);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyAuthority('SCHEDULE_VIEW','APPOINTMENT_VIEW_ANY','APPOINTMENT_VIEW_OWN')")
    public AppointmentResponse getById(
            @RequestHeader("Authorization") String token,
            @PathVariable Long id) {
        return service.getById(jwtProvider.getTenantId(token.substring(7)), id);
    }

    @PostMapping("/check-availability")
    @PreAuthorize("hasAnyAuthority('APPOINTMENT_CREATE','APPOINTMENT_EDIT_ANY','APPOINTMENT_EDIT_OWN')")
    public AvailabilityConflict checkAvailability(
            @RequestHeader("Authorization") String token,
            @Valid @RequestBody AppointmentRequest req) {
        return service.checkAvailability(jwtProvider.getTenantId(token.substring(7)), req);
    }

    @PostMapping
    @PreAuthorize("hasAuthority('APPOINTMENT_CREATE')")
    public ResponseEntity<AppointmentResponse> create(
            @RequestHeader("Authorization") String token,
            @Valid @RequestBody AppointmentRequest req) {
        UUID tenantId = jwtProvider.getTenantId(token.substring(7));
        Long userId   = jwtProvider.getUserId(token.substring(7));
        return ResponseEntity.status(HttpStatus.CREATED)
                             .body(service.create(tenantId, userId, req));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyAuthority('APPOINTMENT_EDIT_ANY','APPOINTMENT_EDIT_OWN')")
    public AppointmentResponse update(
            @RequestHeader("Authorization") String token,
            @PathVariable Long id,
            @Valid @RequestBody AppointmentRequest req) {
        UUID tenantId = jwtProvider.getTenantId(token.substring(7));
        Long userId   = jwtProvider.getUserId(token.substring(7));
        return service.update(tenantId, id, userId, req);
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('APPOINTMENT_CANCEL')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancel(
            @RequestHeader("Authorization") String token,
            @PathVariable Long id) {
        UUID tenantId = jwtProvider.getTenantId(token.substring(7));
        Long userId   = jwtProvider.getUserId(token.substring(7));
        service.cancel(tenantId, id, userId);
    }

    // ── SOAP Notes endpoints ──────────────────────────────────────────────────

    @GetMapping("/{id}/notes")
    @PreAuthorize("hasAnyAuthority('SCHEDULE_VIEW','APPOINTMENT_VIEW_ANY','APPOINTMENT_VIEW_OWN')")
    public ResponseEntity<AppointmentNotes> getNotes(
            @RequestHeader("Authorization") String token,
            @PathVariable Long id) {
        UUID tenantId = jwtProvider.getTenantId(token.substring(7));
        findOwnedAppointment(tenantId, id);
        return notesRepo.findByAppointmentIdAndTenantId(id, tenantId)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/{id}/notes")
    @PreAuthorize("hasAnyAuthority('APPOINTMENT_EDIT_ANY','APPOINTMENT_EDIT_OWN','APPOINTMENT_CREATE')")
    public AppointmentNotes saveNotes(
            @RequestHeader("Authorization") String token,
            @PathVariable Long id,
            @RequestBody AppointmentNotes req) {
        UUID tenantId = jwtProvider.getTenantId(token.substring(7));
        Long userId   = jwtProvider.getUserId(token.substring(7));
        findOwnedAppointment(tenantId, id);
        AppointmentNotes notes = notesRepo.findByAppointmentIdAndTenantId(id, tenantId)
                .orElse(new AppointmentNotes());
        notes.setAppointmentId(id);
        notes.setTenantId(tenantId);
        notes.setSubjective(req.getSubjective());
        notes.setObjective(req.getObjective());
        notes.setAssessment(req.getAssessment());
        notes.setPlan(req.getPlan());
        notes.setChiefComplaint(req.getChiefComplaint());
        notes.setFollowup(req.getFollowup());
        notes.setTreatment(req.getTreatment());
        notes.setProducts(req.getProducts());
        notes.setTherapistInitials(req.getTherapistInitials());
        if (notes.getId() == null) notes.setCreatedBy(userId);
        notes.setUpdatedBy(userId);
        return notesRepo.save(notes);
    }

    // ── Appointment charges endpoints ─────────────────────────────────────────

    /** Returns all charges (VISIT_TYPE + ADDITIONAL) ordered by sort_order. */
    @GetMapping("/{id}/charges")
    @PreAuthorize("hasAnyAuthority('SCHEDULE_VIEW','APPOINTMENT_VIEW_ANY','APPOINTMENT_VIEW_OWN')")
    public List<ApptCharge> getCharges(
            @RequestHeader("Authorization") String token,
            @PathVariable Long id) {
        UUID tenantId = jwtProvider.getTenantId(token.substring(7));
        findOwnedAppointment(tenantId, id);
        return chargeRepo.findByTenantIdAndAppointmentIdOrderBySortOrderAsc(tenantId, id);
    }

    /**
     * Replaces the ADDITIONAL charges for an appointment.
     * Accepts: [ {description, code, qty, unitPrice}, ... ]
     * The VISIT_TYPE charge is managed automatically by the appointment service
     * and is never touched here.
     */
    @Transactional
    @PutMapping("/{id}/charges")
    @PreAuthorize("hasAnyAuthority('APPOINTMENT_EDIT_ANY','APPOINTMENT_EDIT_OWN','APPOINTMENT_CREATE')")
    public List<ApptCharge> saveCharges(
            @RequestHeader("Authorization") String token,
            @PathVariable Long id,
            @RequestBody List<Map<String, Object>> rows) {
        UUID tenantId = jwtProvider.getTenantId(token.substring(7));
        Appointment appt = findOwnedAppointment(tenantId, id);

        chargeRepo.deleteByAppointmentIdAndTenantIdAndSource(id, tenantId, "ADDITIONAL");

        List<ApptCharge> saved = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            Map<String, Object> row = rows.get(i);
            ApptCharge c = new ApptCharge();
            c.setTenantId(tenantId);
            c.setAppointmentId(id);
            c.setSource("ADDITIONAL");
            c.setDescription(String.valueOf(row.getOrDefault("description", "Service")));
            Object code = row.get("code");
            c.setChargeCode(code != null && !code.toString().isBlank() ? code.toString() : null);
            c.setQuantity(new BigDecimal(String.valueOf(row.getOrDefault("qty", 1))));
            c.setUnitPrice(new BigDecimal(String.valueOf(row.getOrDefault("unitPrice", 0))));
            c.setSortOrder((short) i);
            saved.add(chargeRepo.save(c));
        }

        // Fetch the base (VISIT_TYPE) price
        BigDecimal basePrice = chargeRepo.findByTenantIdAndAppointmentIdOrderBySortOrderAsc(tenantId, id)
            .stream()
            .filter(c -> "VISIT_TYPE".equals(c.getSource()))
            .map(ApptCharge::getUnitPrice)
            .findFirst()
            .orElse(BigDecimal.ZERO);

        // Sum up the new ADDITIONAL charges from the "saved" list
        BigDecimal additionalSum = saved.stream()
            .map(c -> c.getUnitPrice().multiply(c.getQuantity()))
            .reduce(BigDecimal.ZERO, BigDecimal::add);

        // New total is basePrice + additionalSum
        BigDecimal newTotal = basePrice.add(additionalSum);

        // Update total charge and save the owned appointment
        appt.setChargeAmount(newTotal);
        apptRepo.save(appt);

        return chargeRepo.findByTenantIdAndAppointmentIdOrderBySortOrderAsc(tenantId, id);
    }

    // ── Payment collected at check-in ─────────────────────────────────────────

    /** Returns the payment linked to this appointment, or 204 No Content if none. */
    @GetMapping("/{id}/payment")
    @PreAuthorize("hasAnyAuthority('BILLING_VIEW','PAYMENT_COLLECT','PAYMENT_COLLECT_OWN','APPOINTMENT_VIEW_ANY','APPOINTMENT_VIEW_OWN')")
    public ResponseEntity<Map<String, Object>> getPaymentForAppointment(
            @RequestHeader("Authorization") String token,
            @PathVariable Long id) {
        UUID tenantId = jwtProvider.getTenantId(token.substring(7));
        findOwnedAppointment(tenantId, id);
        return paymentRepo.findByTenantIdAndAppointmentId(tenantId, id)
            .map(p -> {
                Map<String, Object> r = new java.util.HashMap<>();
                r.put("id", p.getId());
                r.put("amount", p.getAmount());
                r.put("tipAmount", p.getTipAmount() != null ? p.getTipAmount() : java.math.BigDecimal.ZERO);
                r.put("method", p.getMethod() != null ? p.getMethod().name() : null);
                r.put("reference", p.getReference());
                r.put("paymentDate", p.getPaymentDate());
                r.put("paymentNumber", p.getPaymentNumber());
                r.put("discountCodeId", p.getDiscountCodeId());
                r.put("discountCode", p.getDiscountCode());
                r.put("discountType", p.getDiscountType());
                r.put("discountValue", p.getDiscountValue());
                r.put("discountAmount", p.getDiscountAmount());
                return ResponseEntity.ok(r);
            })
            .orElse(ResponseEntity.noContent().<Map<String, Object>>build());
    }

    // ── All visits by customer ────────────────────────────────────────────────

    @GetMapping("/customer/{customerId}")
    @PreAuthorize("hasAnyAuthority('CUSTOMER_VIEW','APPOINTMENT_VIEW_ANY','APPOINTMENT_VIEW_OWN')")
    public List<AppointmentResponse> getByCustomer(
            @RequestHeader("Authorization") String token,
            @PathVariable Long customerId) {
        UUID tenantId = jwtProvider.getTenantId(token.substring(7));
        customerRepo.findByIdAndTenantId(customerId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer", customerId));
        return apptRepo
                .findByTenantIdAndCustomerIdOrderByApptDateDescStartTimeDesc(tenantId, customerId)
                .stream()
                .map(service::toResponsePublic)
                .collect(java.util.stream.Collectors.toList());
    }

    private Appointment findOwnedAppointment(UUID tenantId, Long id) {
        return apptRepo.findByIdAndTenantId(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Appointment", id));
    }
}
