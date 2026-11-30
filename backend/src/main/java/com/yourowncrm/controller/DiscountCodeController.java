package com.yourowncrm.controller;

import com.yourowncrm.exception.BusinessException;
import com.yourowncrm.exception.ResourceNotFoundException;
import com.yourowncrm.model.DiscountCode;
import com.yourowncrm.repository.DiscountCodeRepository;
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
@RequestMapping("/api/discount-codes")
public class DiscountCodeController {

    private final DiscountCodeRepository repo;
    private final JwtTokenProvider       jwtProvider;
    private final AuditLogService        auditLogService;

    @Autowired
    public DiscountCodeController(DiscountCodeRepository repo,
                                  JwtTokenProvider jwtProvider,
                                  AuditLogService auditLogService) {
        this.repo            = repo;
        this.jwtProvider     = jwtProvider;
        this.auditLogService = auditLogService;
    }

    @GetMapping
    @PreAuthorize("hasAnyAuthority('LIBRARY_VIEW','LIBRARY_MANAGE','BILLING_VIEW','INVOICE_CREATE','PAYMENT_COLLECT','PAYMENT_COLLECT_OWN','SCHEDULE_VIEW','APPOINTMENT_CREATE','APPOINTMENT_EDIT_ANY','APPOINTMENT_EDIT_OWN')")
    public List<DiscountCode> list(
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
    public ResponseEntity<DiscountCode> create(
            @RequestHeader("Authorization") String token,
            @Valid @RequestBody DiscountCodeRequest req) {
        UUID tenantId = tenantId(token);
        Long userId   = userId(token);
        String normalizedCode = req.getCode().trim();
        String type = normalizeType(req.getDiscountType(), req.getDiscountValue());

        if (repo.findByTenantIdAndCodeIgnoreCase(tenantId, normalizedCode).isPresent()) {
            throw new BusinessException("Discount code '" + normalizedCode + "' already exists.");
        }

        DiscountCode dc = new DiscountCode();
        dc.setTenantId(tenantId);
        applyFields(dc, normalizedCode, type, req);
        dc.setActive(req.getActive() != null ? req.getActive() : true);
        dc.setCreatedBy(userId);
        DiscountCode saved = repo.save(dc);

        if (auditLogService != null) {
            auditLogService.record(tenantId, "CREATED", "DISCOUNT_CODE", saved.getId(), userId,
                    null, snapshotOf(saved));
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('LIBRARY_MANAGE')")
    @Transactional
    public DiscountCode update(
            @RequestHeader("Authorization") String token,
            @PathVariable Long id,
            @Valid @RequestBody DiscountCodeRequest req) {
        UUID tenantId = tenantId(token);
        Long userId   = userId(token);
        DiscountCode existing = repo.findByIdAndTenantId(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("DiscountCode", id));

        String normalizedCode = req.getCode().trim();
        String type = normalizeType(req.getDiscountType(), req.getDiscountValue());
        repo.findByTenantIdAndCodeIgnoreCase(tenantId, normalizedCode).ifPresent(other -> {
            if (!Objects.equals(other.getId(), existing.getId())) {
                throw new BusinessException("Discount code '" + normalizedCode + "' already exists.");
            }
        });

        Map<String, Object> oldSnapshot = snapshotOf(existing);
        applyFields(existing, normalizedCode, type, req);
        if (req.getActive() != null) {
            existing.setActive(req.getActive());
        }
        existing.setUpdatedBy(userId);
        DiscountCode saved = repo.save(existing);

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
            auditLogService.record(tenantId, "UPDATED", "DISCOUNT_CODE", saved.getId(), userId,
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
        DiscountCode existing = repo.findByIdAndTenantId(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("DiscountCode", id));

        Map<String, Object> deletedSnapshot = snapshotOf(existing);
        deletedSnapshot.put("event", "Discount code deleted");
        repo.delete(existing);

        if (auditLogService != null) {
            auditLogService.record(tenantId, "DELETED", "DISCOUNT_CODE", id, userId,
                    null, deletedSnapshot);
        }
    }

    private String normalizeType(String rawType, BigDecimal val) {
        String type = rawType == null ? "" : rawType.trim().toUpperCase(Locale.ROOT);
        if (!"FLAT".equals(type) && !"PCT".equals(type)) {
            throw new BusinessException("Discount type must be FLAT or PCT.");
        }
        if ("PCT".equals(type) && val.compareTo(new BigDecimal("100")) > 0) {
            throw new BusinessException("Percentage discount cannot exceed 100%.");
        }
        return type;
    }

    private void applyFields(DiscountCode dc, String code, String type, DiscountCodeRequest req) {
        dc.setCode(code);
        dc.setDescription(req.getDescription().trim());
        dc.setDiscountType(type);
        dc.setDiscountValue(req.getDiscountValue().setScale(2, RoundingMode.HALF_UP));
    }

    private Map<String, Object> snapshotOf(DiscountCode dc) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", dc.getCode());
        m.put("description", dc.getDescription());
        m.put("discountType", dc.getDiscountType());
        m.put("discountValue", dc.getDiscountValue() != null
                ? dc.getDiscountValue().setScale(2, RoundingMode.HALF_UP).toPlainString()
                : "0.00");
        m.put("active", dc.isActive());
        return m;
    }

    private UUID tenantId(String token) { return jwtProvider.getTenantId(token.substring(7)); }
    private Long userId(String token)   { return jwtProvider.getUserId(token.substring(7)); }

    public static class DiscountCodeRequest {
        @NotBlank @Size(max = 30)
        private String code;
        @NotBlank @Size(max = 200)
        private String description;
        @NotBlank
        private String discountType;
        @NotNull @DecimalMin("0.00")
        private BigDecimal discountValue;
        private Boolean active;

        public String getCode() { return code; }
        public void setCode(String code) { this.code = code; }
        public String getDescription() { return description; }
        public void setDescription(String description) { this.description = description; }
        public String getDiscountType() { return discountType; }
        public void setDiscountType(String discountType) { this.discountType = discountType; }
        public BigDecimal getDiscountValue() { return discountValue; }
        public void setDiscountValue(BigDecimal discountValue) { this.discountValue = discountValue; }
        public Boolean getActive() { return active; }
        public void setActive(Boolean active) { this.active = active; }
    }
}
