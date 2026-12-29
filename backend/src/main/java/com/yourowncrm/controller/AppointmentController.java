package com.yourowncrm.controller;

import com.yourowncrm.dto.request.AppointmentRequest;
import com.yourowncrm.exception.BusinessException;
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
import com.yourowncrm.security.Permission;
import com.yourowncrm.security.PermissionService;
import com.yourowncrm.service.AppointmentService;
import com.yourowncrm.service.impl.AuditLogService;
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
    private final PermissionService permissionService;
    private final AuditLogService auditLogService;

    public AppointmentController(AppointmentService service,
                                  JwtTokenProvider jwtProvider,
                                  AppointmentNotesRepository notesRepo,
                                  AppointmentRepository apptRepo,
                                  ApptChargeRepository chargeRepo,
                                  PaymentRepository paymentRepo,
                                  CustomerRepository customerRepo,
                                  PermissionService permissionService) {
        this(service, jwtProvider, notesRepo, apptRepo, chargeRepo, paymentRepo, customerRepo, permissionService, null);
    }

    @Autowired
    public AppointmentController(AppointmentService service,
                                  JwtTokenProvider jwtProvider,
                                  AppointmentNotesRepository notesRepo,
                                  AppointmentRepository apptRepo,
                                  ApptChargeRepository chargeRepo,
                                  PaymentRepository paymentRepo,
                                  CustomerRepository customerRepo,
                                  PermissionService permissionService,
                                  AuditLogService auditLogService) {
        this.service      = service;
        this.jwtProvider  = jwtProvider;
        this.notesRepo    = notesRepo;
        this.apptRepo     = apptRepo;
        this.chargeRepo   = chargeRepo;
        this.paymentRepo  = paymentRepo;
        this.customerRepo = customerRepo;
        this.permissionService = permissionService;
        this.auditLogService = auditLogService;
    }

    @GetMapping("/daily")
    @PreAuthorize("hasAnyAuthority('SCHEDULE_VIEW','APPOINTMENT_VIEW_ANY','APPOINTMENT_VIEW_OWN')")
    public List<AppointmentResponse> getDailySchedule(
            @RequestHeader("Authorization") String token,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) Long locationId) {
        String jwt = token.substring(7);
        UUID tenantId = jwtProvider.getTenantId(jwt);
        Long userId = jwtProvider.getUserId(jwt);
        List<AppointmentResponse> appointments = service.getDailySchedule(tenantId, date, locationId);
        if (permissionService.has(tenantId, userId, Permission.SCHEDULE_VIEW)
                || permissionService.has(tenantId, userId, Permission.APPOINTMENT_VIEW_ANY)) return appointments;
        permissionService.require(tenantId, userId, Permission.APPOINTMENT_VIEW_OWN);
        return appointments.stream().filter(a -> isOwn(a, userId)).toList();
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyAuthority('SCHEDULE_VIEW','APPOINTMENT_VIEW_ANY','APPOINTMENT_VIEW_OWN')")
    public AppointmentResponse getById(
            @RequestHeader("Authorization") String token,
            @PathVariable Long id) {
        String jwt = token.substring(7);
        UUID tenantId = jwtProvider.getTenantId(jwt);
        Long userId = jwtProvider.getUserId(jwt);
        assertAppointmentAccess(tenantId, userId, id, Permission.APPOINTMENT_VIEW_ANY, Permission.APPOINTMENT_VIEW_OWN, true);
        return service.getById(tenantId, id);
    }

    @PostMapping("/check-availability")
    @PreAuthorize("hasAnyAuthority('APPOINTMENT_CREATE','APPOINTMENT_EDIT_ANY')")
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
        assertAppointmentAccess(tenantId, userId, id, Permission.APPOINTMENT_EDIT_ANY, Permission.APPOINTMENT_EDIT_OWN, false);
        if (!permissionService.has(tenantId, userId, Permission.APPOINTMENT_EDIT_ANY)
                && ((req.getStaffId() != null && !userId.equals(req.getStaffId()))
                    || (req.getStaffResourceId() != null && !userId.equals(req.getStaffResourceId())))) {
            throw new org.springframework.web.server.ResponseStatusException(
                    HttpStatus.FORBIDDEN, "You cannot reassign an appointment with own-record permission.");
        }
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

    // ── Visit Notes endpoints (tightly bound to tenantId + appointmentId + customerId) ──

    @GetMapping("/{id}/notes")
    @PreAuthorize("hasAnyAuthority('SCHEDULE_VIEW','APPOINTMENT_VIEW_ANY','APPOINTMENT_VIEW_OWN')")
    public ResponseEntity<AppointmentNotes> getNotes(
            @RequestHeader("Authorization") String token,
            @PathVariable Long id) {
        String jwt = token.substring(7);
        UUID tenantId = jwtProvider.getTenantId(jwt);
        Long userId = jwtProvider.getUserId(jwt);
        assertAppointmentAccess(tenantId, userId, id, Permission.APPOINTMENT_VIEW_ANY, Permission.APPOINTMENT_VIEW_OWN, true);
        Appointment appt = findOwnedAppointment(tenantId, id);
        Long customerId = appt.getCustomer() != null ? appt.getCustomer().getId() : null;
        if (customerId == null) {
            throw new BusinessException("Appointment is missing linked patient.");
        }
        return notesRepo.findByAppointmentIdAndTenantIdAndCustomerId(id, tenantId, customerId)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    private static final int MAX_CHIEF_COMPLAINT_CHARS = 300;
    private static final int MAX_THERAPIST_INITIALS_CHARS = 10;

    @PostMapping("/{id}/notes")
    @Transactional
    @PreAuthorize("hasAnyAuthority('APPOINTMENT_EDIT_ANY','APPOINTMENT_EDIT_OWN')")
    public AppointmentNotes saveNotes(
            @RequestHeader("Authorization") String token,
            @PathVariable Long id,
            @RequestBody AppointmentNotes req) {
        UUID tenantId = jwtProvider.getTenantId(token.substring(7));
        Long userId   = jwtProvider.getUserId(token.substring(7));
        assertAppointmentAccess(tenantId, userId, id, Permission.APPOINTMENT_EDIT_ANY, Permission.APPOINTMENT_EDIT_OWN, false);
        Appointment appt = findOwnedAppointment(tenantId, id);
        Long customerId = appt.getCustomer() != null ? appt.getCustomer().getId() : null;
        if (customerId == null) {
            throw new BusinessException("Appointment is missing linked patient.");
        }
        if (req.getAppointmentId() != null && !req.getAppointmentId().equals(id)) {
            throw new BusinessException("Clinical notes appointment ID mismatch.");
        }
        if (req.getCustomerId() != null && !req.getCustomerId().equals(customerId)) {
            throw new BusinessException("Clinical notes patient ID does not match appointment patient.");
        }
        if (req.getChiefComplaint() != null) {
            int ccLen = req.getChiefComplaint().codePointCount(0, req.getChiefComplaint().length());
            if (ccLen > MAX_CHIEF_COMPLAINT_CHARS) {
                throw new BusinessException(
                        "Chief Complaint exceeds the maximum allowed limit of "
                        + MAX_CHIEF_COMPLAINT_CHARS + " characters (submitted " + ccLen
                        + "). Shorten it or move extra details to History so no clinical data is truncated.");
            }
        }
        if (req.getTherapistInitials() != null) {
            int initLen = req.getTherapistInitials().codePointCount(0, req.getTherapistInitials().length());
            if (initLen > MAX_THERAPIST_INITIALS_CHARS) {
                throw new BusinessException(
                        "Therapist Initials cannot exceed " + MAX_THERAPIST_INITIALS_CHARS + " characters.");
            }
        }
        if (req.getHeightIn() != null && req.getHeightIn().compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException("Height (in) cannot be negative.");
        }
        if (req.getWeightLb() != null && req.getWeightLb().compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException("Weight (lb) cannot be negative.");
        }
        if (req.getTemperatureF() != null && req.getTemperatureF().compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException("Temperature (F) cannot be negative.");
        }
        if (req.getBloodPressure() != null && req.getBloodPressure().length() > 32) {
            throw new BusinessException("BP cannot exceed 32 characters.");
        }
        if (req.getSo2() != null && req.getSo2().length() > 16) {
            throw new BusinessException("SO2 cannot exceed 16 characters.");
        }

        AppointmentNotes notes = notesRepo.findByAppointmentIdAndTenantIdAndCustomerId(id, tenantId, customerId)
                .orElseGet(AppointmentNotes::new);
        boolean isCreate = notes.getId() == null;
        notes.setAppointmentId(id);
        notes.setTenantId(tenantId);
        notes.setCustomerId(customerId);
        notes.setChiefComplaint(req.getChiefComplaint());
        String historyVal = req.getHistory() != null ? req.getHistory() : req.getSubjective();
        notes.setHistory(historyVal);
        notes.setSubjective(historyVal);
        notes.setReasonForVisit(req.getReasonForVisit());
        notes.setObjective(req.getObjective());
        notes.setAllergiesReaction(req.getAllergiesReaction());
        notes.setAssessment(req.getAssessment());
        notes.setTreatment(req.getTreatment());
        String additionalVal = req.getAdditionalNotes() != null ? req.getAdditionalNotes() : req.getPlan();
        notes.setAdditionalNotes(additionalVal);
        notes.setPlan(additionalVal);
        notes.setFollowup(req.getFollowup());
        notes.setProducts(req.getProducts());
        notes.setTherapistInitials(req.getTherapistInitials());
        notes.setHeightIn(req.getHeightIn());
        notes.setWeightLb(req.getWeightLb());
        notes.setTemperatureF(req.getTemperatureF());
        notes.setBloodPressure(req.getBloodPressure());
        notes.setSo2(req.getSo2());
        notes.setBmi(calculateBmi(req.getHeightIn(), req.getWeightLb()));
        String requestedType = req.getNoteType() != null && !req.getNoteType().isBlank()
                ? req.getNoteType().trim().toUpperCase(java.util.Locale.ROOT)
                : "SOAP";
        notes.setNoteType(requestedType);
        if (isCreate) notes.setCreatedBy(userId);
        notes.setUpdatedBy(userId);
        AppointmentNotes saved = notesRepo.save(notes);

        if (auditLogService != null) {
            Map<String, Object> auditData = new java.util.LinkedHashMap<>();
            auditData.put("appointmentId", id);
            auditData.put("customerId", customerId);
            auditData.put("chiefComplaint", saved.getChiefComplaint());
            auditData.put("therapistInitials", saved.getTherapistInitials());
            auditLogService.record(tenantId, isCreate ? "CREATED" : "UPDATED", "APPOINTMENT_NOTES", saved.getId(), userId, null, auditData);
        }
        return saved;
    }

    private BigDecimal calculateBmi(BigDecimal heightIn, BigDecimal weightLb) {
        if (heightIn == null || weightLb == null
                || heightIn.compareTo(BigDecimal.ZERO) <= 0
                || weightLb.compareTo(BigDecimal.ZERO) <= 0) {
            return null;
        }
        BigDecimal numerator = BigDecimal.valueOf(703).multiply(weightLb);
        BigDecimal denominator = heightIn.multiply(heightIn);
        return numerator.divide(denominator, 2, java.math.RoundingMode.HALF_UP);
    }

    // ── Appointment charges endpoints (tightly bound to tenantId + appointmentId + customerId) ──

    /** Returns all charges (VISIT_TYPE + ADDITIONAL) ordered by sort_order. */
    @GetMapping("/{id}/charges")
    @PreAuthorize("hasAnyAuthority('SCHEDULE_VIEW','APPOINTMENT_VIEW_ANY','APPOINTMENT_VIEW_OWN')")
    public List<ApptCharge> getCharges(
            @RequestHeader("Authorization") String token,
            @PathVariable Long id) {
        String jwt = token.substring(7);
        UUID tenantId = jwtProvider.getTenantId(jwt);
        Long userId = jwtProvider.getUserId(jwt);
        assertAppointmentAccess(tenantId, userId, id, Permission.APPOINTMENT_VIEW_ANY, Permission.APPOINTMENT_VIEW_OWN, true);
        Appointment appt = findOwnedAppointment(tenantId, id);
        Long customerId = appt.getCustomer() != null ? appt.getCustomer().getId() : null;
        if (customerId == null) {
            throw new BusinessException("Appointment is missing linked patient.");
        }
        return chargeRepo.findByTenantIdAndAppointmentIdAndCustomerIdOrderBySortOrderAsc(tenantId, id, customerId);
    }

    /**
     * Replaces the ADDITIONAL charges for an appointment.
     * Accepts: [ {description, code, qty, unitPrice, appointmentId?, customerId?}, ... ]
     * The VISIT_TYPE charge is managed automatically by the appointment service
     * and is never touched here.
     */
    @Transactional
    @PutMapping("/{id}/charges")
    @PreAuthorize("hasAnyAuthority('APPOINTMENT_EDIT_ANY','APPOINTMENT_EDIT_OWN')")
    public List<ApptCharge> saveCharges(
            @RequestHeader("Authorization") String token,
            @PathVariable Long id,
            @RequestBody List<Map<String, Object>> rows) {
        String jwt = token.substring(7);
        UUID tenantId = jwtProvider.getTenantId(jwt);
        Long userId = jwtProvider.getUserId(jwt);
        assertAppointmentAccess(tenantId, userId, id, Permission.APPOINTMENT_EDIT_ANY, Permission.APPOINTMENT_EDIT_OWN, false);
        Appointment appt = findOwnedAppointment(tenantId, id);
        Long customerId = appt.getCustomer() != null ? appt.getCustomer().getId() : null;
        if (customerId == null) {
            throw new BusinessException("Appointment is missing linked patient.");
        }

        chargeRepo.deleteByAppointmentIdAndTenantIdAndCustomerIdAndSource(id, tenantId, customerId, "ADDITIONAL");

        List<ApptCharge> saved = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            Map<String, Object> row = rows.get(i);
            Object rowApptId = row.get("appointmentId");
            if (rowApptId != null && !Long.valueOf(String.valueOf(rowApptId)).equals(id)) {
                throw new BusinessException("Charge appointment ID mismatch.");
            }
            Object rowCustId = row.get("customerId");
            if (rowCustId != null && !Long.valueOf(String.valueOf(rowCustId)).equals(customerId)) {
                throw new BusinessException("Charge patient ID does not match appointment patient.");
            }
            ApptCharge c = new ApptCharge();
            c.setTenantId(tenantId);
            c.setAppointmentId(id);
            c.setCustomerId(customerId);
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
        BigDecimal basePrice = chargeRepo.findByTenantIdAndAppointmentIdAndCustomerIdOrderBySortOrderAsc(tenantId, id, customerId)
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

        return chargeRepo.findByTenantIdAndAppointmentIdAndCustomerIdOrderBySortOrderAsc(tenantId, id, customerId);
    }

    // ── Payment collected at check-in ─────────────────────────────────────────

    /** Returns the payment linked to this appointment, or 204 No Content if none. */
    @GetMapping("/{id}/payment")
    @PreAuthorize("hasAnyAuthority('BILLING_VIEW','PAYMENT_COLLECT','PAYMENT_COLLECT_OWN','APPOINTMENT_VIEW_ANY','APPOINTMENT_VIEW_OWN')")
    public ResponseEntity<Map<String, Object>> getPaymentForAppointment(
            @RequestHeader("Authorization") String token,
            @PathVariable Long id) {
        String jwt = token.substring(7);
        UUID tenantId = jwtProvider.getTenantId(jwt);
        Long userId = jwtProvider.getUserId(jwt);
        if (permissionService.has(tenantId, userId, Permission.BILLING_VIEW)
                || permissionService.has(tenantId, userId, Permission.PAYMENT_COLLECT)) {
            findOwnedAppointment(tenantId, id);
        } else if (permissionService.has(tenantId, userId, Permission.PAYMENT_COLLECT_OWN)) {
            Appointment appointment = findOwnedAppointment(tenantId, id);
            if (!isOwn(appointment, userId)) {
                throw new org.springframework.web.server.ResponseStatusException(
                        HttpStatus.FORBIDDEN, "Permission denied: own appointment payments only");
            }
        } else {
            assertAppointmentAccess(tenantId, userId, id, Permission.APPOINTMENT_VIEW_ANY, Permission.APPOINTMENT_VIEW_OWN, true);
        }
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

    @GetMapping("/customer/{customerId}/clinical-summary")
    @PreAuthorize("hasAnyAuthority('SCHEDULE_VIEW','APPOINTMENT_VIEW_ANY','APPOINTMENT_VIEW_OWN','CUSTOMER_VIEW')")
    public Map<String, Object> getCustomerClinicalSummary(
            @RequestHeader("Authorization") String token,
            @PathVariable Long customerId,
            @RequestParam(required = false) Long excludeAppointmentId) {
        String jwt = token.substring(7);
        UUID tenantId = jwtProvider.getTenantId(jwt);
        Long userId = jwtProvider.getUserId(jwt);
        if (!permissionService.has(tenantId, userId, Permission.SCHEDULE_VIEW)
                && !permissionService.has(tenantId, userId, Permission.APPOINTMENT_VIEW_ANY)
                && !permissionService.has(tenantId, userId, Permission.CUSTOMER_VIEW)) {
            permissionService.require(tenantId, userId, Permission.APPOINTMENT_VIEW_OWN);
        }

        var customer = customerRepo.findByIdAndTenantId(customerId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer", customerId));

        List<Appointment> appointments = apptRepo
                .findByTenantIdAndCustomerIdOrderByApptDateDescStartTimeDesc(tenantId, customerId);
        Map<Long, Appointment> apptById = new java.util.HashMap<>();
        Appointment excludedAppt = null;
        for (Appointment a : appointments) {
            apptById.put(a.getId(), a);
            if (excludeAppointmentId != null && excludeAppointmentId.equals(a.getId())) {
                excludedAppt = a;
            }
        }

        List<AppointmentNotes> allNotes = notesRepo.findByTenantIdAndCustomerIdOrderByIdDesc(tenantId, customerId);
        Map<Long, AppointmentNotes> notesByApptId = new java.util.HashMap<>();
        for (AppointmentNotes n : allNotes) {
            notesByApptId.putIfAbsent(n.getAppointmentId(), n);
        }

        // 1. Collect ONLY the latest documented allergies from Visit Notes;
        // fall back to Patient Profile only when no Visit Note documents allergies.
        // Also track latestVisitAllergies from the most recent prior visit to carry forward.
        List<Map<String, String>> allergies = new ArrayList<>();
        String latestVisitAllergies = "";

        for (Appointment a : appointments) {
            AppointmentNotes n = notesByApptId.get(a.getId());
            if (n != null && n.getAllergiesReaction() != null && !n.getAllergiesReaction().isBlank()) {
                String val = n.getAllergiesReaction().trim();
                if (allergies.isEmpty()) {
                    allergies.add(Map.of(
                            "text", val,
                            "source", a.getApptDate() != null ? a.getApptDate().toString() : "Past Visit"));
                }
                if (latestVisitAllergies.isEmpty()) {
                    boolean isExcludedCurrent = excludeAppointmentId != null && excludeAppointmentId.equals(a.getId());
                    boolean isAfterExcluded = excludedAppt != null && excludedAppt.getApptDate() != null && a.getApptDate() != null
                            && (a.getApptDate().isAfter(excludedAppt.getApptDate())
                                || (a.getApptDate().equals(excludedAppt.getApptDate())
                                    && excludedAppt.getStartTime() != null && a.getStartTime() != null
                                    && a.getStartTime().isAfter(excludedAppt.getStartTime())));
                    if (!isExcludedCurrent && !isAfterExcluded) {
                        latestVisitAllergies = val;
                    }
                }
                if (!allergies.isEmpty() && !latestVisitAllergies.isEmpty()) {
                    break;
                }
            }
        }
        if (allergies.isEmpty() || latestVisitAllergies.isEmpty()) {
            for (AppointmentNotes n : allNotes) {
                if (n.getAllergiesReaction() != null && !n.getAllergiesReaction().isBlank()) {
                    String val = n.getAllergiesReaction().trim();
                    if (allergies.isEmpty()) {
                        allergies.add(Map.of("text", val, "source", "Past Visit"));
                    }
                    if (latestVisitAllergies.isEmpty()
                            && (excludeAppointmentId == null || !excludeAppointmentId.equals(n.getAppointmentId()))) {
                        latestVisitAllergies = val;
                    }
                    if (!allergies.isEmpty() && !latestVisitAllergies.isEmpty()) {
                        break;
                    }
                }
            }
        }
        if (allergies.isEmpty() && customer.getAllergies() != null && !customer.getAllergies().isBlank()) {
            String val = customer.getAllergies().trim();
            allergies.add(Map.of("text", val, "source", "Patient Profile"));
        }

        // 2. Summary from Last Visit (most recent prior visit with clinical content, exclusive of current visit)
        Map<String, Object> lastVisitSummary = null;
        for (Appointment a : appointments) {
            if (excludeAppointmentId != null && excludeAppointmentId.equals(a.getId())) {
                continue;
            }
            if (excludedAppt != null && excludedAppt.getApptDate() != null && a.getApptDate() != null) {
                int dateCmp = a.getApptDate().compareTo(excludedAppt.getApptDate());
                if (dateCmp > 0) continue;
                if (dateCmp == 0 && excludedAppt.getStartTime() != null && a.getStartTime() != null
                        && a.getStartTime().isAfter(excludedAppt.getStartTime())) {
                    continue;
                }
            }
            AppointmentNotes n = notesByApptId.get(a.getId());
            if (n == null) continue;

            String complaint = firstNonBlank(n.getChiefComplaint(), n.getReasonForVisit(), n.getHistory(), n.getSubjective());
            String assessment = firstNonBlank(n.getAssessment());
            String treatment = firstNonBlank(n.getTreatment());
            String additional = firstNonBlank(n.getAdditionalNotes(), n.getPlan());
            StringBuilder planBuilder = new StringBuilder();
            if (!treatment.isEmpty()) planBuilder.append(treatment);
            if (!additional.isEmpty() && !additional.equalsIgnoreCase(treatment)) {
                if (planBuilder.length() > 0) planBuilder.append("\n");
                planBuilder.append(additional);
            }
            String treatmentPlan = planBuilder.toString();

            if (complaint.isEmpty() && assessment.isEmpty() && treatmentPlan.isEmpty()) {
                continue;
            }

            List<String> combinedParts = new ArrayList<>();
            if (!complaint.isEmpty()) combinedParts.add("Complaint: " + complaint);
            if (!assessment.isEmpty()) combinedParts.add("Assessment: " + assessment);
            if (!treatmentPlan.isEmpty()) combinedParts.add("Treatment Plan: " + treatmentPlan);

            lastVisitSummary = new java.util.LinkedHashMap<>();
            lastVisitSummary.put("appointmentId", a.getId());
            lastVisitSummary.put("visitDate", a.getApptDate() != null ? a.getApptDate().toString() : "");
            lastVisitSummary.put("visitTypeName", a.getVisitType() != null ? a.getVisitType().getName() : "");
            lastVisitSummary.put("staffName", a.getStaff() != null
                    ? (a.getStaff().getFirstName() + " " + a.getStaff().getLastName()).trim()
                    : "");
            lastVisitSummary.put("chiefComplaint", complaint);
            lastVisitSummary.put("assessment", assessment);
            lastVisitSummary.put("treatmentPlan", treatmentPlan);
            lastVisitSummary.put("combinedSummary", String.join("\n", combinedParts));
            break;
        }

        Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("customerId", customerId);
        out.put("allergies", allergies);
        out.put("latestVisitAllergies", latestVisitAllergies);
        out.put("lastVisitSummary", lastVisitSummary);
        return out;
    }

    private String firstNonBlank(String... values) {
        if (values == null) return "";
        for (String v : values) {
            if (v != null && !v.isBlank()) return v.trim();
        }
        return "";
    }

    // ── All visits by customer ────────────────────────────────────────────────

    @GetMapping("/customer/{customerId}")
    @PreAuthorize("hasAnyAuthority('CUSTOMER_VIEW','APPOINTMENT_VIEW_ANY','APPOINTMENT_VIEW_OWN')")
    public List<AppointmentResponse> getByCustomer(
            @RequestHeader("Authorization") String token,
            @PathVariable Long customerId) {
        String jwt = token.substring(7);
        UUID tenantId = jwtProvider.getTenantId(jwt);
        Long userId = jwtProvider.getUserId(jwt);
        customerRepo.findByIdAndTenantId(customerId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer", customerId));
        List<Appointment> appointments = apptRepo
                .findByTenantIdAndCustomerIdOrderByApptDateDescStartTimeDesc(tenantId, customerId);
        if (permissionService.has(tenantId, userId, Permission.APPOINTMENT_VIEW_ANY)
                || permissionService.has(tenantId, userId, Permission.CUSTOMER_VIEW)) {
            return appointments.stream().map(service::toResponsePublic).toList();
        }
        permissionService.require(tenantId, userId, Permission.APPOINTMENT_VIEW_OWN);
        return appointments.stream().filter(a -> isOwn(a, userId))
                .map(service::toResponsePublic).toList();
    }

    private Appointment findOwnedAppointment(UUID tenantId, Long id) {
        return apptRepo.findByIdAndTenantId(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Appointment", id));
    }

    private void assertAppointmentAccess(UUID tenantId, Long userId, Long appointmentId,
            Permission anyPermission, Permission ownPermission, boolean viewAccess) {
        if (viewAccess && permissionService.has(tenantId, userId, Permission.SCHEDULE_VIEW)) return;
        if (permissionService.has(tenantId, userId, anyPermission)) return;
        permissionService.require(tenantId, userId, ownPermission);
        Appointment appointment = findOwnedAppointment(tenantId, appointmentId);
        if (!isOwn(appointment, userId)) {
            throw new org.springframework.web.server.ResponseStatusException(
                    HttpStatus.FORBIDDEN, "Permission denied: own appointments only");
        }
    }

    private boolean isOwn(Appointment appointment, Long userId) {
        return (appointment.getStaff() != null && userId.equals(appointment.getStaff().getId()))
                || (appointment.getStaffResource() != null && userId.equals(appointment.getStaffResource().getId()))
                || (appointment.getCreatedBy() != null && userId.equals(appointment.getCreatedBy().getId()));
    }

    private boolean isOwn(AppointmentResponse appointment, Long userId) {
        return (appointment.getStaffId() != null && userId.equals(appointment.getStaffId()))
                || (appointment.getStaffResourceId() != null && userId.equals(appointment.getStaffResourceId()))
                || (appointment.getCreatedById() != null && userId.equals(appointment.getCreatedById()));
    }
}
