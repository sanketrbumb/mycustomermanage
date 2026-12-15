package com.yourowncrm.controller;

import com.yourowncrm.exception.BusinessException;
import com.yourowncrm.exception.ResourceNotFoundException;
import com.yourowncrm.model.ChargeCode;
import com.yourowncrm.repository.ChargeCodeRepository;
import com.yourowncrm.security.JwtTokenProvider;
import com.yourowncrm.service.impl.AuditLogService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

@RestController
@RequestMapping("/api/charge-codes")
public class ChargeCodeController {

    private final ChargeCodeRepository repo;
    private final JwtTokenProvider     jwtProvider;
    private final AuditLogService      auditLogService;

    @Autowired
    public ChargeCodeController(ChargeCodeRepository repo,
                                JwtTokenProvider jwtProvider,
                                AuditLogService auditLogService) {
        this.repo            = repo;
        this.jwtProvider     = jwtProvider;
        this.auditLogService = auditLogService;
    }

    @GetMapping
    @PreAuthorize("hasAnyAuthority('LIBRARY_VIEW','LIBRARY_MANAGE','VISIT_TYPE_MANAGE','BILLING_VIEW','INVOICE_CREATE','SCHEDULE_VIEW','APPOINTMENT_CREATE','APPOINTMENT_EDIT_ANY','APPOINTMENT_EDIT_OWN','SETTINGS_VIEW','SETTINGS_EDIT')")
    public List<ChargeCode> list(
            @RequestHeader("Authorization") String token,
            @RequestParam(defaultValue = "false") boolean activeOnly) {
        UUID tenantId = tenantId(token);
        return activeOnly
                ? repo.findByTenantIdAndActiveTrueOrderByCodeAsc(tenantId)
                : repo.findByTenantIdOrderByCodeAsc(tenantId);
    }

    @PostMapping
    @PreAuthorize("hasAuthority('LIBRARY_MANAGE')")
    @Transactional
    public ResponseEntity<ChargeCode> create(
            @RequestHeader("Authorization") String token,
            @Valid @RequestBody ChargeCodeRequest req) {
        UUID tenantId = tenantId(token);
        Long userId   = userId(token);
        String normalizedCode = req.getCode().trim();

        if (repo.findByTenantIdAndCodeIgnoreCase(tenantId, normalizedCode).isPresent()) {
            throw new BusinessException("Charge code '" + normalizedCode + "' already exists.");
        }

        ChargeCode cc = new ChargeCode();
        cc.setTenantId(tenantId);
        applyFields(cc, normalizedCode, req);
        cc.setActive(req.getActive() != null ? req.getActive() : true);
        cc.setCreatedBy(userId);
        ChargeCode saved = repo.save(cc);

        if (auditLogService != null) {
            auditLogService.record(tenantId, "CREATED", "CHARGE_CODE", saved.getId(), userId,
                    null, snapshotOf(saved));
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('LIBRARY_MANAGE')")
    @Transactional
    public ChargeCode update(
            @RequestHeader("Authorization") String token,
            @PathVariable Long id,
            @Valid @RequestBody ChargeCodeRequest req) {
        UUID tenantId = tenantId(token);
        Long userId   = userId(token);
        ChargeCode existing = repo.findByIdAndTenantId(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("ChargeCode", id));

        String normalizedCode = req.getCode().trim();
        repo.findByTenantIdAndCodeIgnoreCase(tenantId, normalizedCode).ifPresent(other -> {
            if (!Objects.equals(other.getId(), existing.getId())) {
                throw new BusinessException("Charge code '" + normalizedCode + "' already exists.");
            }
        });

        Map<String, Object> oldSnapshot = snapshotOf(existing);
        applyFields(existing, normalizedCode, req);
        if (req.getActive() != null) {
            existing.setActive(req.getActive());
        }
        existing.setUpdatedBy(userId);
        ChargeCode saved = repo.save(existing);

        Map<String, Object> newSnapshot = snapshotOf(saved);
        Map<String, Object> oldDiff = new LinkedHashMap<>();
        Map<String, Object> newDiff = new LinkedHashMap<>();
        Set<String> keys = new LinkedHashSet<>(oldSnapshot.keySet());
        keys.addAll(newSnapshot.keySet());
        for (String key : keys) {
            if (!Objects.equals(oldSnapshot.get(key), newSnapshot.get(key))) {
                oldDiff.put(key, oldSnapshot.get(key));
                newDiff.put(key, newSnapshot.get(key));
            }
        }
        if (!oldDiff.isEmpty() && auditLogService != null) {
            auditLogService.record(tenantId, "UPDATED", "CHARGE_CODE", saved.getId(), userId,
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
        Long userId   = userId(token);
        ChargeCode existing = repo.findByIdAndTenantId(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("ChargeCode", id));

        Map<String, Object> deletedSnapshot = snapshotOf(existing);
        deletedSnapshot.put("event", "Charge code deleted");
        repo.delete(existing);

        if (auditLogService != null) {
            auditLogService.record(tenantId, "DELETED", "CHARGE_CODE", id, userId,
                    null, deletedSnapshot);
        }
    }

    private void applyFields(ChargeCode cc, String code, ChargeCodeRequest req) {
        cc.setCode(code);
        cc.setDescription(req.getDescription().trim());
        cc.setCategory(req.getCategory() != null && !req.getCategory().isBlank()
                ? req.getCategory().trim() : "Service");
        cc.setUnit(req.getUnit() != null && !req.getUnit().isBlank()
                ? req.getUnit().trim() : "1");
        cc.setUnitPrice(req.getUnitPrice().setScale(2, RoundingMode.HALF_UP));
    }

    private Map<String, Object> snapshotOf(ChargeCode cc) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", cc.getCode());
        m.put("description", cc.getDescription());
        m.put("units", cc.getUnit() != null ? cc.getUnit() : "1");
        m.put("charge", cc.getUnitPrice() != null
                ? cc.getUnitPrice().setScale(2, RoundingMode.HALF_UP).toPlainString()
                : "0.00");
        m.put("active", cc.isActive());
        return m;
    }

    private UUID tenantId(String token) { return jwtProvider.getTenantId(token.substring(7)); }
    private Long userId(String token)   { return jwtProvider.getUserId(token.substring(7)); }

    public static class ChargeCodeRequest {
        @NotBlank @Size(max = 30)
        private String code;
        @NotBlank @Size(max = 200)
        private String description;
        @Size(max = 40)
        private String unit;
        @NotNull @DecimalMin("0.00")
        private BigDecimal unitPrice;
        @Size(max = 60)
        private String category;
        private Boolean active;

        public String getCode() { return code; }
        public void setCode(String code) { this.code = code; }
        public String getDescription() { return description; }
        public void setDescription(String description) { this.description = description; }
        public String getUnit() { return unit; }
        public void setUnit(String unit) { this.unit = unit; }
        public BigDecimal getUnitPrice() { return unitPrice; }
        public void setUnitPrice(BigDecimal unitPrice) { this.unitPrice = unitPrice; }
        public String getCategory() { return category; }
        public void setCategory(String category) { this.category = category; }
        public Boolean getActive() { return active; }
        public void setActive(Boolean active) { this.active = active; }
    }
}
