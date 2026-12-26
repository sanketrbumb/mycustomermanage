package com.yourowncrm.controller;

import com.yourowncrm.exception.BusinessException;
import com.yourowncrm.exception.ResourceNotFoundException;
import com.yourowncrm.model.Insurance;
import com.yourowncrm.model.enums.TenantFeatureKey;
import com.yourowncrm.repository.CustomerInsuranceRepository;
import com.yourowncrm.repository.InsuranceRepository;
import com.yourowncrm.security.JwtTokenProvider;
import com.yourowncrm.service.impl.AuditLogService;
import com.yourowncrm.service.impl.TenantFeatureService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/insurances")
public class InsuranceController {

    private static final Set<String> ALLOWED_PLAN_TYPES = Set.of("CI", "MC", "MB");

    private final InsuranceRepository repo;
    private final CustomerInsuranceRepository customerInsuranceRepo;
    private final TenantFeatureService featureService;
    private final JwtTokenProvider jwtProvider;
    private final AuditLogService auditLogService;

    @Autowired
    public InsuranceController(
            InsuranceRepository repo,
            CustomerInsuranceRepository customerInsuranceRepo,
            TenantFeatureService featureService,
            JwtTokenProvider jwtProvider,
            AuditLogService auditLogService) {
        this.repo = repo;
        this.customerInsuranceRepo = customerInsuranceRepo;
        this.featureService = featureService;
        this.jwtProvider = jwtProvider;
        this.auditLogService = auditLogService;
    }

    @GetMapping
    @PreAuthorize("hasAnyAuthority('LIBRARY_VIEW','LIBRARY_MANAGE','CUSTOMER_VIEW','CUSTOMER_CREATE','CUSTOMER_EDIT')")
    public List<Insurance> list(
            @RequestHeader("Authorization") String token,
            @RequestParam(defaultValue = "false") boolean activeOnly,
            @RequestParam(defaultValue = "") String q) {
        UUID tenantId = tenantId(token);
        requireInsurancesEnabled(tenantId);
        String query = q == null ? "" : q.trim();
        return repo.search(tenantId, activeOnly, query);
    }

    @PostMapping
    @PreAuthorize("hasAuthority('LIBRARY_MANAGE')")
    @Transactional
    public ResponseEntity<Insurance> create(
            @RequestHeader("Authorization") String token,
            @Valid @RequestBody InsuranceRequest req) {
        UUID tenantId = tenantId(token);
        Long userId = userId(token);
        requireInsurancesEnabled(tenantId);

        Insurance ins = new Insurance();
        ins.setTenantId(tenantId);
        applyFields(ins, req);
        ins.setActive(req.getActive() != null ? req.getActive() : true);
        ins.setCreatedBy(userId);
        Insurance saved = repo.save(ins);

        if (auditLogService != null) {
            auditLogService.record(tenantId, "CREATED", "INSURANCE", saved.getId(), userId,
                    null, snapshotOf(saved));
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('LIBRARY_MANAGE')")
    @Transactional
    public Insurance update(
            @RequestHeader("Authorization") String token,
            @PathVariable Long id,
            @Valid @RequestBody InsuranceRequest req) {
        UUID tenantId = tenantId(token);
        Long userId = userId(token);
        requireInsurancesEnabled(tenantId);

        Insurance existing = repo.findByIdAndTenantId(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Insurance", id));

        Map<String, Object> oldSnap = snapshotOf(existing);
        applyFields(existing, req);
        if (req.getActive() != null) {
            existing.setActive(req.getActive());
        }
        existing.setUpdatedBy(userId);
        Insurance saved = repo.save(existing);

        Map<String, Object> newSnap = snapshotOf(saved);
        Map<String, Object> oldDiff = new LinkedHashMap<>();
        Map<String, Object> newDiff = new LinkedHashMap<>();
        for (String key : newSnap.keySet()) {
            if (!Objects.equals(oldSnap.get(key), newSnap.get(key))) {
                oldDiff.put(key, oldSnap.get(key));
                newDiff.put(key, newSnap.get(key));
            }
        }
        if (!oldDiff.isEmpty() && auditLogService != null) {
            auditLogService.record(tenantId, "UPDATED", "INSURANCE", saved.getId(), userId,
                    oldDiff, newDiff);
        }
        return saved;
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('LIBRARY_MANAGE')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void delete(
            @RequestHeader("Authorization") String token,
            @PathVariable Long id) {
        UUID tenantId = tenantId(token);
        Long userId = userId(token);
        requireInsurancesEnabled(tenantId);

        Insurance existing = repo.findByIdAndTenantId(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Insurance", id));

        if (customerInsuranceRepo != null && customerInsuranceRepo.existsByTenantIdAndInsuranceId(tenantId, id)) {
            throw new BusinessException("Cannot delete an insurance that is assigned to one or more customers. Deactivate it instead.");
        }

        Map<String, Object> deletedSnap = snapshotOf(existing);
        deletedSnap.put("event", "Insurance deleted");
        repo.delete(existing);

        if (auditLogService != null) {
            auditLogService.record(tenantId, "DELETED", "INSURANCE", id, userId,
                    null, deletedSnap);
        }
    }

    private void requireInsurancesEnabled(UUID tenantId) {
        if (featureService != null) {
            featureService.requireEnabled(
                    tenantId,
                    TenantFeatureKey.ENABLE_INSURANCES,
                    "Insurances feature is not enabled for this tenant.");
        }
    }

    private void applyFields(Insurance ins, InsuranceRequest req) {
        String planType = req.getPlanType() == null ? "" : req.getPlanType().trim().toUpperCase(Locale.ROOT);
        if (!ALLOWED_PLAN_TYPES.contains(planType)) {
            throw new BusinessException("Plan type must be CI, MC, or MB.");
        }
        ins.setName(req.getName().trim());
        ins.setAddress1(clean(req.getAddress1()));
        ins.setAddress2(clean(req.getAddress2()));
        ins.setCity(clean(req.getCity()));
        ins.setState(clean(req.getState()));
        ins.setZip(clean(req.getZip()));
        ins.setPayerId(clean(req.getPayerId()));
        ins.setPlanType(planType);
    }

    private Map<String, Object> snapshotOf(Insurance ins) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", ins.getName());
        m.put("payerId", ins.getPayerId() != null ? ins.getPayerId() : "");
        m.put("planType", ins.getPlanType());
        m.put("city", ins.getCity() != null ? ins.getCity() : "");
        m.put("state", ins.getState() != null ? ins.getState() : "");
        m.put("active", ins.isActive());
        return m;
    }

    private String clean(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }

    private UUID tenantId(String token) { return jwtProvider.getTenantId(token.substring(7)); }
    private Long userId(String token) { return jwtProvider.getUserId(token.substring(7)); }

    public static class InsuranceRequest {
        @NotBlank @Size(max = 160)
        private String name;
        @Size(max = 200)
        private String address1;
        @Size(max = 200)
        private String address2;
        @Size(max = 100)
        private String city;
        @Size(max = 10)
        private String state;
        @Size(max = 20)
        private String zip;
        @Size(max = 60)
        private String payerId;
        @NotBlank @Size(max = 10)
        private String planType;
        private Boolean active;

        public String getName() { return name; }
        public void setName(String v) { this.name = v; }
        public String getAddress1() { return address1; }
        public void setAddress1(String v) { this.address1 = v; }
        public String getAddress2() { return address2; }
        public void setAddress2(String v) { this.address2 = v; }
        public String getCity() { return city; }
        public void setCity(String v) { this.city = v; }
        public String getState() { return state; }
        public void setState(String v) { this.state = v; }
        public String getZip() { return zip; }
        public void setZip(String v) { this.zip = v; }
        public String getPayerId() { return payerId; }
        public void setPayerId(String v) { this.payerId = v; }
        public String getPlanType() { return planType; }
        public void setPlanType(String v) { this.planType = v; }
        public Boolean getActive() { return active; }
        public void setActive(Boolean v) { this.active = v; }
    }
}
