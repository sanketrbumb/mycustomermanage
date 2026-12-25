package com.yourowncrm.controller;

import com.yourowncrm.dto.request.CustomerUpdateRequest;
import com.yourowncrm.exception.BusinessException;
import com.yourowncrm.exception.ResourceNotFoundException;
import com.yourowncrm.model.Customer;
import com.yourowncrm.repository.CustomerRepository;
import com.yourowncrm.security.JwtTokenProvider;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import com.yourowncrm.model.CustomerPicture;
import com.yourowncrm.repository.CustomerPictureRepository;
import com.yourowncrm.service.impl.AuditLogService;
import com.yourowncrm.service.impl.TenantEmailSettingsService;
import com.yourowncrm.service.impl.TenantSmsSettingsService;
import org.springframework.transaction.annotation.Transactional;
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

    public CustomerController(CustomerRepository repo,
                              CustomerPictureRepository pictureRepo,
                              JwtTokenProvider jwtProvider,
                              AuditLogService auditLogService) {
        this(repo, pictureRepo, jwtProvider, auditLogService, null, null);
    }

    public CustomerController(CustomerRepository repo,
                              CustomerPictureRepository pictureRepo,
                              JwtTokenProvider jwtProvider,
                              AuditLogService auditLogService,
                              TenantEmailSettingsService tenantEmailSettings) {
        this(repo, pictureRepo, jwtProvider, auditLogService, tenantEmailSettings, null);
    }

    @Autowired
    public CustomerController(CustomerRepository repo,
                              CustomerPictureRepository pictureRepo,
                              JwtTokenProvider jwtProvider,
                              AuditLogService auditLogService,
                              TenantEmailSettingsService tenantEmailSettings,
                              TenantSmsSettingsService tenantSmsSettings) {
        this.repo                = repo;
        this.pictureRepo         = pictureRepo;
        this.jwtProvider         = jwtProvider;
        this.auditLogService     = auditLogService;
        this.tenantEmailSettings = tenantEmailSettings;
        this.tenantSmsSettings   = tenantSmsSettings;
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
        customer.setActive(true);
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
        recordDiff(changes, oldValues, newValues, "optInEmail", existing.isOptInEmail(), req.isOptInEmail());
        recordDiff(changes, oldValues, newValues, "optInSms", existing.isOptInSms(), req.isOptInSms());
        String targetLang = (req.getPreferredLanguage() != null && !req.getPreferredLanguage().isBlank())
                ? req.getPreferredLanguage()
                : existing.getPreferredLanguage();
        recordDiff(changes, oldValues, newValues, "preferredLanguage", existing.getPreferredLanguage(), targetLang);
        recordDiff(changes, oldValues, newValues, "active", existing.isActive(), targetActive);

        if (!changes.isEmpty()) {
            AUDIT.info("CUSTOMER_UPDATED customerId={} tenantId={} userId={} changes=[{}]",
                       existing.getId(), existing.getTenantId(), userId, String.join(", ", changes));
        }

        applyBusinessFields(existing, req);
        existing.setActive(targetActive);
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
        m.put("active", c.isActive());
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
        repo.findByIdAndTenantId(id, tenantId)
            .orElseThrow(() -> new ResourceNotFoundException("Customer", id));

        String pictureData = req.get("pictureData");
        if (pictureData == null || pictureData.trim().isEmpty()) {
            pictureRepo.deleteByCustomerIdAndTenantId(id, tenantId);
        } else {
            CustomerPicture pic = pictureRepo.findByCustomerIdAndTenantId(id, tenantId)
                                             .orElse(new CustomerPicture(id, tenantId));
            pic.setPictureData(pictureData);
            pic.setUpdatedAt(java.time.Instant.now());
            pictureRepo.save(pic);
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

    private UUID tid(String header) {
        return jwtProvider.getTenantId(header.substring(7));
    }
}
