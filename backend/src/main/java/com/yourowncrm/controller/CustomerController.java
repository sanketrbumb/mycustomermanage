package com.yourowncrm.controller;

import com.yourowncrm.dto.request.CustomerUpdateRequest;
import com.yourowncrm.exception.BusinessException;
import com.yourowncrm.exception.ResourceNotFoundException;
import com.yourowncrm.model.Customer;
import com.yourowncrm.model.CustomerInsurance;
import com.yourowncrm.model.CustomerPicture;
import com.yourowncrm.model.Insurance;
import com.yourowncrm.model.enums.TenantFeatureKey;
import com.yourowncrm.repository.CustomerInsuranceRepository;
import com.yourowncrm.repository.CustomerPictureRepository;
import com.yourowncrm.repository.CustomerRepository;
import com.yourowncrm.repository.InsuranceRepository;
import com.yourowncrm.security.JwtTokenProvider;
import com.yourowncrm.service.impl.AuditLogService;
import com.yourowncrm.service.impl.TenantEmailSettingsService;
import com.yourowncrm.service.impl.TenantFeatureService;
import com.yourowncrm.service.impl.TenantSmsSettingsService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.Map;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Optional;

@RestController
@RequestMapping("/api/customers")
public class CustomerController {

    private static final Logger AUDIT = LoggerFactory.getLogger("AUDIT");

    private final CustomerRepository repo;
    private final CustomerPictureRepository pictureRepo;
    private final JwtTokenProvider   jwtProvider;
    private final AuditLogService    auditLogService;
    private final TenantEmailSettingsService tenantEmailSettings;
    private final TenantSmsSettingsService tenantSmsSettings;
    private final CustomerInsuranceRepository customerInsuranceRepo;
    private final InsuranceRepository insuranceRepo;
    private final TenantFeatureService featureService;

    public CustomerController(CustomerRepository repo,
                              CustomerPictureRepository pictureRepo,
                              JwtTokenProvider jwtProvider,
                              AuditLogService auditLogService) {
        this(repo, pictureRepo, jwtProvider, auditLogService, null, null, null, null, null);
    }

    public CustomerController(CustomerRepository repo,
                              CustomerPictureRepository pictureRepo,
                              JwtTokenProvider jwtProvider,
                              AuditLogService auditLogService,
                              TenantEmailSettingsService tenantEmailSettings) {
        this(repo, pictureRepo, jwtProvider, auditLogService, tenantEmailSettings, null, null, null, null);
    }

    public CustomerController(CustomerRepository repo,
                              CustomerPictureRepository pictureRepo,
                              JwtTokenProvider jwtProvider,
                              AuditLogService auditLogService,
                              TenantEmailSettingsService tenantEmailSettings,
                              TenantSmsSettingsService tenantSmsSettings) {
        this(repo, pictureRepo, jwtProvider, auditLogService, tenantEmailSettings, tenantSmsSettings, null, null, null);
    }

    @Autowired
    public CustomerController(CustomerRepository repo,
                              CustomerPictureRepository pictureRepo,
                              JwtTokenProvider jwtProvider,
                              AuditLogService auditLogService,
                              TenantEmailSettingsService tenantEmailSettings,
                              TenantSmsSettingsService tenantSmsSettings,
                              CustomerInsuranceRepository customerInsuranceRepo,
                              InsuranceRepository insuranceRepo,
                              TenantFeatureService featureService) {
        this.repo                = repo;
        this.pictureRepo         = pictureRepo;
        this.jwtProvider         = jwtProvider;
        this.auditLogService     = auditLogService;
        this.tenantEmailSettings = tenantEmailSettings;
        this.tenantSmsSettings   = tenantSmsSettings;
        this.customerInsuranceRepo = customerInsuranceRepo;
        this.insuranceRepo       = insuranceRepo;
        this.featureService      = featureService;
    }

    @GetMapping("/reminder-settings")
    @PreAuthorize("hasAnyAuthority('CUSTOMER_VIEW','CUSTOMER_CREATE','CUSTOMER_EDIT')")
    public Map<String, Object> getReminderSettings(@RequestHeader("Authorization") String t) {
        UUID tenantId = tid(t);
        boolean emailEnabled = tenantEmailSettings != null && tenantEmailSettings.isEnabled(tenantId);
        boolean smsEnabled = tenantSmsSettings != null && tenantSmsSettings.isEnabled(tenantId);
        return Map.of("emailEnabled", emailEnabled, "smsEnabled", smsEnabled);
    }

    @GetMapping
    @PreAuthorize("hasAuthority('CUSTOMER_VIEW')")
    public List<Customer> search(
            @RequestHeader("Authorization") String t,
            @RequestParam(defaultValue = "") String q,
            @RequestParam(defaultValue = "false") boolean activeOnly) {
        String queryPattern = "%" + q.trim() + "%";
        return repo.search(tid(t), queryPattern, activeOnly, PageRequest.of(0, 50)).getContent();
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('CUSTOMER_VIEW')")
    public Customer getById(
            @RequestHeader("Authorization") String t,
            @PathVariable Long id) {
        return repo.findByIdAndTenantId(id, tid(t))
                   .orElseThrow(() -> new ResourceNotFoundException("Customer", id));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('CUSTOMER_CREATE')")
    public ResponseEntity<Customer> create(
            @RequestHeader("Authorization") String t,
            @Valid @RequestBody CustomerUpdateRequest req) {
        UUID tenantId = tid(t);
        Long userId = jwtProvider.getUserId(t.substring(7));
        validateReminderOptIn(tenantId, req, false, false);
        Customer customer = new Customer();
        customer.setTenantId(tenantId);
        applyBusinessFields(customer, req);
        boolean initialActive = req.getActive() != null ? req.getActive() : true;
        customer.setActive(initialActive);
        customer.setConsentSignedDate(req.isConsentOnFile()
                ? (req.getConsentSignedDate() != null ? req.getConsentSignedDate() : LocalDate.now())
                : null);
        customer.setInactiveDate(!initialActive
                ? (req.getInactiveDate() != null ? req.getInactiveDate() : LocalDate.now())
                : null);
        customer.setCreatedBy(userId);
        Customer saved = repo.save(customer);
        AUDIT.info("CUSTOMER_CREATED customerId={} tenantId={} userId={} name=\"{} {}\"",
                   saved.getId(), saved.getTenantId(), userId, saved.getFirstName(), saved.getLastName());
        auditLogService.record(tenantId, "CREATED", "CUSTOMER", saved.getId(), userId, null, snapshotCustomer(saved));
        return ResponseEntity.status(201).body(saved);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('CUSTOMER_EDIT')")
    public Customer update(
            @RequestHeader("Authorization") String t,
            @PathVariable Long id,
            @Valid @RequestBody CustomerUpdateRequest req) {
        UUID tenantId = tid(t);
        Customer existing = repo.findByIdAndTenantId(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer", id));
        validateReminderOptIn(tenantId, req, existing.isOptInEmail(), existing.isOptInSms());

        Long userId = jwtProvider.getUserId(t.substring(7));
        boolean targetActive = req.getActive() != null ? req.getActive() : existing.isActive();
        LocalDate targetConsentDate = req.isConsentOnFile()
                ? (req.getConsentSignedDate() != null
                        ? req.getConsentSignedDate()
                        : (existing.getConsentSignedDate() != null ? existing.getConsentSignedDate() : LocalDate.now()))
                : null;
        LocalDate targetInactiveDate = !targetActive
                ? (req.getInactiveDate() != null
                        ? req.getInactiveDate()
                        : (existing.getInactiveDate() != null ? existing.getInactiveDate() : LocalDate.now()))
                : null;

        List<String> changes = new java.util.ArrayList<>();
        Map<String, Object> oldValues = new LinkedHashMap<>();
        Map<String, Object> newValues = new LinkedHashMap<>();
        recordDiff(changes, oldValues, newValues, "firstName", existing.getFirstName(), req.getFirstName());
        recordDiff(changes, oldValues, newValues, "middleName", existing.getMiddleName(), req.getMiddleName());
        recordDiff(changes, oldValues, newValues, "lastName", existing.getLastName(), req.getLastName());
        recordDiff(changes, oldValues, newValues, "preferredName", existing.getPreferredName(), req.getPreferredName());
        recordDiff(changes, oldValues, newValues, "email", existing.getEmail(), req.getEmail());
        recordDiff(changes, oldValues, newValues, "phone", existing.getPhone(), req.getPhone());
        recordDiff(changes, oldValues, newValues, "dob", existing.getDob(), req.getDob());
        recordDiff(changes, oldValues, newValues, "gender", existing.getGender(), req.getGender());
        recordDiff(changes, oldValues, newValues, "address1", existing.getAddress1(), req.getAddress1());
        recordDiff(changes, oldValues, newValues, "address2", existing.getAddress2(), req.getAddress2());
        recordDiff(changes, oldValues, newValues, "city", existing.getCity(), req.getCity());
        recordDiff(changes, oldValues, newValues, "state", existing.getState(), req.getState());
        recordDiff(changes, oldValues, newValues, "zip", existing.getZip(), req.getZip());
        recordDiff(changes, oldValues, newValues, "membershipType", existing.getMembershipType(), req.getMembershipType());
        recordDiff(changes, oldValues, newValues, "referralSource", existing.getReferralSource(), req.getReferralSource());
        recordDiff(changes, oldValues, newValues, "emergencyContact", existing.getEmergencyContact(), req.getEmergencyContact());
        recordDiff(changes, oldValues, newValues, "emergencyPhone", existing.getEmergencyPhone(), req.getEmergencyPhone());
        recordDiff(changes, oldValues, newValues, "allergies", existing.getAllergies(), req.getAllergies());
        recordDiff(changes, oldValues, newValues, "medicalNotes", existing.getMedicalNotes(), req.getMedicalNotes());
        recordDiff(changes, oldValues, newValues, "consentOnFile", existing.isConsentOnFile(), req.isConsentOnFile());
        recordDiff(changes, oldValues, newValues, "consentSignedDate", existing.getConsentSignedDate(), targetConsentDate);
        recordDiff(changes, oldValues, newValues, "optInEmail", existing.isOptInEmail(), req.isOptInEmail());
        recordDiff(changes, oldValues, newValues, "optInSms", existing.isOptInSms(), req.isOptInSms());
        String targetLang = (req.getPreferredLanguage() != null && !req.getPreferredLanguage().isBlank())
                ? req.getPreferredLanguage()
                : existing.getPreferredLanguage();
        recordDiff(changes, oldValues, newValues, "preferredLanguage", existing.getPreferredLanguage(), targetLang);
        recordDiff(changes, oldValues, newValues, "active", existing.isActive(), targetActive);
        recordDiff(changes, oldValues, newValues, "inactiveDate", existing.getInactiveDate(), targetInactiveDate);

        if (!changes.isEmpty()) {
            AUDIT.info("CUSTOMER_UPDATED customerId={} tenantId={} userId={} changes=[{}]",
                       existing.getId(), existing.getTenantId(), userId, String.join(", ", changes));
        }

        applyBusinessFields(existing, req);
        existing.setConsentSignedDate(targetConsentDate);
        existing.setActive(targetActive);
        existing.setInactiveDate(targetInactiveDate);
        existing.setUpdatedBy(userId);
        Customer saved = repo.save(existing);
        if (!changes.isEmpty()) {
            auditLogService.record(tenantId, "UPDATED", "CUSTOMER", saved.getId(), userId, oldValues, newValues);
        }
        return saved;
    }

    private void applyBusinessFields(Customer target, CustomerUpdateRequest req) {
        target.setFirstName(req.getFirstName());
        target.setMiddleName(req.getMiddleName());
        target.setLastName(req.getLastName());
        target.setPreferredName(req.getPreferredName());
        target.setEmail(req.getEmail());
        target.setPhone(req.getPhone());
        target.setDob(req.getDob());
        target.setGender(req.getGender());
        target.setAddress1(req.getAddress1());
        target.setAddress2(req.getAddress2());
        target.setCity(req.getCity());
        target.setState(req.getState());
        target.setZip(req.getZip());
        target.setMembershipType(req.getMembershipType());
        target.setReferralSource(req.getReferralSource());
        target.setEmergencyContact(req.getEmergencyContact());
        target.setEmergencyPhone(req.getEmergencyPhone());
        target.setAllergies(req.getAllergies());
        target.setMedicalNotes(req.getMedicalNotes());
        target.setConsentOnFile(req.isConsentOnFile());
        target.setOptInEmail(req.isOptInEmail());
        target.setOptInSms(req.isOptInSms());
        if (req.getPreferredLanguage() != null && !req.getPreferredLanguage().isBlank()) {
            target.setPreferredLanguage(req.getPreferredLanguage());
        }
    }

    private <T> String compare(String fieldName, T oldVal, T newVal) {
        if (oldVal == null && newVal == null) return null;
        if (oldVal != null && oldVal.equals(newVal)) return null;
        if (oldVal == null && newVal instanceof String && ((String) newVal).isEmpty()) return null;
        if (newVal == null && oldVal instanceof String && ((String) oldVal).isEmpty()) return null;
        return fieldName + "=\"" + (oldVal == null ? "" : oldVal) + "\"->\"" + (newVal == null ? "" : newVal) + "\"";
    }

    private <T> void recordDiff(List<String> changes,
                                Map<String, Object> oldValues,
                                Map<String, Object> newValues,
                                String fieldName,
                                T oldVal,
                                T newVal) {
        String diff = compare(fieldName, oldVal, newVal);
        if (diff != null) {
            changes.add(diff);
            oldValues.put(fieldName, oldVal != null ? String.valueOf(oldVal) : null);
            newValues.put(fieldName, newVal != null ? String.valueOf(newVal) : null);
        }
    }

    private Map<String, Object> snapshotCustomer(Customer c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", (c.getFirstName() != null ? c.getFirstName() : "") + " " + (c.getLastName() != null ? c.getLastName() : ""));
        if (c.getPhone() != null && !c.getPhone().isBlank()) m.put("phone", c.getPhone());
        if (c.getEmail() != null && !c.getEmail().isBlank()) m.put("email", c.getEmail());
        if (c.getDob() != null) m.put("dob", c.getDob().toString());
        m.put("consentOnFile", c.isConsentOnFile());
        if (c.getConsentSignedDate() != null) m.put("consentSignedDate", c.getConsentSignedDate().toString());
        m.put("active", c.isActive());
        if (c.getInactiveDate() != null) m.put("inactiveDate", c.getInactiveDate().toString());
        return m;
    }

    @GetMapping("/{id}/picture")
    @PreAuthorize("hasAnyAuthority('CUSTOMER_VIEW','SCHEDULE_VIEW','APPOINTMENT_VIEW_ANY','APPOINTMENT_VIEW_OWN')")
    public ResponseEntity<Map<String, String>> getPicture(
            @RequestHeader("Authorization") String t,
            @PathVariable Long id) {
        UUID tenantId = tid(t);
        repo.findByIdAndTenantId(id, tenantId)
            .orElseThrow(() -> new ResourceNotFoundException("Customer", id));

        Optional<CustomerPicture> pic = pictureRepo.findByCustomerIdAndTenantId(id, tenantId);
        Map<String, String> res = new HashMap<>();
        res.put("pictureData", pic.map(CustomerPicture::getPictureData).orElse(null));
        return ResponseEntity.ok(res);
    }

    @Transactional
    @PutMapping("/{id}/picture")
    @PreAuthorize("hasAuthority('CUSTOMER_EDIT')")
    public ResponseEntity<Void> updatePicture(
            @RequestHeader("Authorization") String t,
            @PathVariable Long id,
            @RequestBody Map<String, String> req) {
        UUID tenantId = tid(t);
        Long userId = jwtProvider.getUserId(t.substring(7));
        repo.findByIdAndTenantId(id, tenantId)
            .orElseThrow(() -> new ResourceNotFoundException("Customer", id));

        String pictureData = req.get("pictureData");
        if (pictureData == null || pictureData.trim().isEmpty()) {
            pictureRepo.deleteByCustomerIdAndTenantId(id, tenantId);
            auditLogService.record(tenantId, "UPDATED", "CUSTOMER", id, userId, null, Map.of("photo", "Removed"));
        } else {
            CustomerPicture pic = pictureRepo.findByCustomerIdAndTenantId(id, tenantId)
                                             .orElse(new CustomerPicture(id, tenantId));
            pic.setPictureData(pictureData);
            pic.setUpdatedAt(java.time.Instant.now());
            pictureRepo.save(pic);
            auditLogService.record(tenantId, "UPDATED", "CUSTOMER", id, userId, null, Map.of("photo", "Updated"));
        }
        return ResponseEntity.ok().build();
    }

    private void validateReminderOptIn(UUID tenantId,
                                       CustomerUpdateRequest req,
                                       boolean alreadyEmailOptedIn,
                                       boolean alreadySmsOptedIn) {
        if (req.isOptInEmail()) {
            if (tenantEmailSettings != null && !alreadyEmailOptedIn && !tenantEmailSettings.isEnabled(tenantId)) {
                throw new BusinessException("Email reminders are not enabled under Settings -> Email Notifications.");
            }
            if (req.getEmail() == null || req.getEmail().trim().isEmpty()) {
                throw new BusinessException("Email address is required when opting in to email reminders.");
            }
        }
        if (req.isOptInSms()) {
            if (tenantSmsSettings != null && !alreadySmsOptedIn && !tenantSmsSettings.isEnabled(tenantId)) {
                throw new BusinessException("SMS notifications are not enabled under Settings -> SMS Notifications.");
            }
            if (req.getPhone() == null || req.getPhone().trim().isEmpty()) {
                throw new BusinessException("Phone number is required when opting in to SMS reminders.");
            }
        }
    }

    // ── Subscriber Insurances ─────────────────────────────────────────────────

    @GetMapping("/{id}/insurances")
    @PreAuthorize("hasAnyAuthority('CUSTOMER_VIEW','CUSTOMER_CREATE','CUSTOMER_EDIT')")
    public List<Map<String, Object>> listInsurances(
            @RequestHeader("Authorization") String t,
            @PathVariable Long id) {
        UUID tenantId = tid(t);
        requireInsurancesEnabled(tenantId);
        repo.findByIdAndTenantId(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer", id));
        if (customerInsuranceRepo == null || insuranceRepo == null) {
            return List.of();
        }
        Map<Long, Insurance> insById = new HashMap<>();
        for (Insurance ins : insuranceRepo.findByTenantIdOrderByNameAsc(tenantId)) {
            insById.put(ins.getId(), ins);
        }
        return customerInsuranceRepo.findByTenantIdAndCustomerIdOrderByIdDesc(tenantId, id)
                .stream()
                .map(ci -> {
                    Insurance ins = insById.get(ci.getInsuranceId());
                    if (ins == null && ci.getInsuranceId() != null) {
                        ins = insuranceRepo.findByIdAndTenantId(ci.getInsuranceId(), tenantId).orElse(null);
                    }
                    return toCustomerInsuranceMap(ci, ins);
                })
                .toList();
    }

    @PostMapping("/{id}/insurances")
    @PreAuthorize("hasAnyAuthority('CUSTOMER_CREATE','CUSTOMER_EDIT')")
    @Transactional
    public ResponseEntity<Map<String, Object>> addInsurance(
            @RequestHeader("Authorization") String t,
            @PathVariable Long id,
            @Valid @RequestBody CustomerInsuranceRequest req) {
        UUID tenantId = tid(t);
        Long userId = jwtProvider.getUserId(t.substring(7));
        requireInsurancesEnabled(tenantId);
        repo.findByIdAndTenantId(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer", id));
        Insurance ins = insuranceRepo.findByIdAndTenantId(req.getInsuranceId(), tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Insurance", req.getInsuranceId()));

        CustomerInsurance ci = new CustomerInsurance();
        ci.setTenantId(tenantId);
        ci.setCustomerId(id);
        applyCustomerInsuranceFields(ci, ins, req);
        ci.setCreatedBy(userId);
        CustomerInsurance saved = customerInsuranceRepo.save(ci);
        AUDIT.info("CUSTOMER_INSURANCE_ADDED customerId={} tenantId={} userId={} insurance=\"{}\" subscriberId={}",
                id, tenantId, userId, ins.getName(), saved.getSubscriberId());
        auditLogService.record(tenantId, "UPDATED", "CUSTOMER", id, userId, null,
                Map.of("insuranceAdded", ins.getName(), "subscriberId", saved.getSubscriberId()));
        return ResponseEntity.status(HttpStatus.CREATED).body(toCustomerInsuranceMap(saved, ins));
    }

    @PutMapping("/{id}/insurances/{policyId}")
    @PreAuthorize("hasAuthority('CUSTOMER_EDIT')")
    @Transactional
    public Map<String, Object> updateInsurance(
            @RequestHeader("Authorization") String t,
            @PathVariable Long id,
            @PathVariable Long policyId,
            @Valid @RequestBody CustomerInsuranceRequest req) {
        UUID tenantId = tid(t);
        Long userId = jwtProvider.getUserId(t.substring(7));
        requireInsurancesEnabled(tenantId);
        repo.findByIdAndTenantId(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer", id));
        CustomerInsurance existing = customerInsuranceRepo
                .findByIdAndTenantIdAndCustomerId(policyId, tenantId, id)
                .orElseThrow(() -> new ResourceNotFoundException("CustomerInsurance", policyId));
        Insurance ins = insuranceRepo.findByIdAndTenantId(req.getInsuranceId(), tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Insurance", req.getInsuranceId()));

        Insurance oldIns = existing.getInsuranceId() != null
                ? insuranceRepo.findByIdAndTenantId(existing.getInsuranceId(), tenantId).orElse(null)
                : null;
        Map<String, Object> oldSnap = new LinkedHashMap<>();
        oldSnap.put("insurance", oldIns != null ? oldIns.getName() : String.valueOf(existing.getInsuranceId()));
        oldSnap.put("subscriberId", existing.getSubscriberId());
        oldSnap.put("groupId", existing.getGroupId() != null ? existing.getGroupId() : "");
        oldSnap.put("coverageStartDate", existing.getCoverageStartDate() != null ? existing.getCoverageStartDate().toString() : "");
        oldSnap.put("coverageEndDate", existing.getCoverageEndDate() != null ? existing.getCoverageEndDate().toString() : "");
        oldSnap.put("copay", existing.getCopay() != null ? existing.getCopay().toPlainString() : "0.00");
        oldSnap.put("active", existing.isActive());

        applyCustomerInsuranceFields(existing, ins, req);
        existing.setUpdatedBy(userId);
        CustomerInsurance saved = customerInsuranceRepo.save(existing);

        Map<String, Object> newSnap = new LinkedHashMap<>();
        newSnap.put("insurance", ins.getName());
        newSnap.put("subscriberId", saved.getSubscriberId());
        newSnap.put("groupId", saved.getGroupId() != null ? saved.getGroupId() : "");
        newSnap.put("coverageStartDate", saved.getCoverageStartDate() != null ? saved.getCoverageStartDate().toString() : "");
        newSnap.put("coverageEndDate", saved.getCoverageEndDate() != null ? saved.getCoverageEndDate().toString() : "");
        newSnap.put("copay", saved.getCopay() != null ? saved.getCopay().toPlainString() : "0.00");
        newSnap.put("active", saved.isActive());

        AUDIT.info("CUSTOMER_INSURANCE_UPDATED customerId={} tenantId={} userId={} policyId={} insurance=\"{}\" subscriberId={}",
                id, tenantId, userId, policyId, ins.getName(), saved.getSubscriberId());
        auditLogService.record(tenantId, "UPDATED", "CUSTOMER", id, userId, oldSnap, newSnap);
        return toCustomerInsuranceMap(saved, ins);
    }

    @DeleteMapping("/{id}/insurances/{policyId}")
    @PreAuthorize("hasAuthority('CUSTOMER_EDIT')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void deleteInsurance(
            @RequestHeader("Authorization") String t,
            @PathVariable Long id,
            @PathVariable Long policyId) {
        UUID tenantId = tid(t);
        Long userId = jwtProvider.getUserId(t.substring(7));
        requireInsurancesEnabled(tenantId);
        repo.findByIdAndTenantId(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer", id));
        CustomerInsurance existing = customerInsuranceRepo
                .findByIdAndTenantIdAndCustomerId(policyId, tenantId, id)
                .orElseThrow(() -> new ResourceNotFoundException("CustomerInsurance", policyId));
        Insurance ins = existing.getInsuranceId() != null
                ? insuranceRepo.findByIdAndTenantId(existing.getInsuranceId(), tenantId).orElse(null)
                : null;
        customerInsuranceRepo.delete(existing);
        AUDIT.info("CUSTOMER_INSURANCE_REMOVED customerId={} tenantId={} userId={} policyId={} subscriberId={}",
                id, tenantId, userId, policyId, existing.getSubscriberId());
        Map<String, Object> oldVal = new LinkedHashMap<>();
        oldVal.put("insurance", ins != null ? ins.getName() : String.valueOf(existing.getInsuranceId()));
        oldVal.put("subscriberId", existing.getSubscriberId());
        auditLogService.record(tenantId, "UPDATED", "CUSTOMER", id, userId, oldVal,
                Map.of("insuranceRemoved", ins != null ? ins.getName() : existing.getSubscriberId()));
    }

    private void requireInsurancesEnabled(UUID tenantId) {
        if (featureService != null) {
            featureService.requireEnabled(
                    tenantId,
                    TenantFeatureKey.ENABLE_INSURANCES,
                    "Insurances feature is not enabled for this tenant.");
        }
    }

    private void applyCustomerInsuranceFields(CustomerInsurance ci, Insurance ins, CustomerInsuranceRequest req) {
        if (req.getCoverageStartDate() != null && req.getCoverageEndDate() != null
                && req.getCoverageEndDate().isBefore(req.getCoverageStartDate())) {
            throw new BusinessException("Coverage end date cannot be before coverage start date.");
        }
        BigDecimal copay = req.getCopay() != null ? req.getCopay() : BigDecimal.ZERO;
        if (copay.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException("Copay cannot be negative.");
        }
        ci.setInsuranceId(ins.getId());
        ci.setSubscriberId(req.getSubscriberId().trim());
        ci.setGroupId(req.getGroupId() != null && !req.getGroupId().isBlank() ? req.getGroupId().trim() : null);
        ci.setCoverageStartDate(req.getCoverageStartDate());
        ci.setCoverageEndDate(req.getCoverageEndDate());
        ci.setCopay(copay.setScale(2, RoundingMode.HALF_UP));
        ci.setActive(req.getActive() != null ? req.getActive() : true);
    }

    private Map<String, Object> toCustomerInsuranceMap(CustomerInsurance ci, Insurance ins) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", ci.getId());
        m.put("customerId", ci.getCustomerId());
        m.put("insuranceId", ci.getInsuranceId());
        m.put("insuranceName", ins != null ? ins.getName() : "");
        m.put("payerId", ins != null && ins.getPayerId() != null ? ins.getPayerId() : "");
        m.put("planType", ins != null ? ins.getPlanType() : "");
        m.put("subscriberId", ci.getSubscriberId());
        m.put("groupId", ci.getGroupId() != null ? ci.getGroupId() : "");
        m.put("coverageStartDate", ci.getCoverageStartDate());
        m.put("coverageEndDate", ci.getCoverageEndDate());
        m.put("copay", ci.getCopay());
        m.put("active", ci.isActive());
        return m;
    }

    public static class CustomerInsuranceRequest {
        @NotNull
        private Long insuranceId;
        @NotBlank @Size(max = 80)
        private String subscriberId;
        @Size(max = 80)
        private String groupId;
        private LocalDate coverageStartDate;
        private LocalDate coverageEndDate;
        @DecimalMin("0.00")
        private BigDecimal copay = BigDecimal.ZERO;
        private Boolean active;

        public Long getInsuranceId() { return insuranceId; }
        public void setInsuranceId(Long v) { this.insuranceId = v; }
        public String getSubscriberId() { return subscriberId; }
        public void setSubscriberId(String v) { this.subscriberId = v; }
        public String getGroupId() { return groupId; }
        public void setGroupId(String v) { this.groupId = v; }
        public LocalDate getCoverageStartDate() { return coverageStartDate; }
        public void setCoverageStartDate(LocalDate v) { this.coverageStartDate = v; }
        public LocalDate getCoverageEndDate() { return coverageEndDate; }
        public void setCoverageEndDate(LocalDate v) { this.coverageEndDate = v; }
        public BigDecimal getCopay() { return copay; }
        public void setCopay(BigDecimal v) { this.copay = v; }
        public Boolean getActive() { return active; }
        public void setActive(Boolean v) { this.active = v; }
    }

    private UUID tid(String header) {
        return jwtProvider.getTenantId(header.substring(7));
    }
}
