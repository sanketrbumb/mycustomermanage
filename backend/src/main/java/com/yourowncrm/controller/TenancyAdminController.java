package com.yourowncrm.controller;

import com.yourowncrm.security.JwtTokenProvider;
import com.yourowncrm.service.impl.TenancyAdminService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/tenancy-admin")
@PreAuthorize("hasRole('TENANCY_ADMIN') and !hasAuthority('TENANCY_ADMIN_RESET_REQUIRED')")
public class TenancyAdminController {

    private final TenancyAdminService tenancyService;
    private final JwtTokenProvider jwtProvider;

    public TenancyAdminController(TenancyAdminService tenancyService, JwtTokenProvider jwtProvider) {
        this.tenancyService = tenancyService;
        this.jwtProvider = jwtProvider;
    }

    @GetMapping("/tenants")
    public List<Map<String, Object>> listTenants() {
        return tenancyService.listTenants();
    }

    @GetMapping("/tenants/check-slug")
    public Map<String, Object> checkSlug(@RequestParam String slug) {
        return tenancyService.checkSlug(slug);
    }

    @PostMapping("/tenants")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> createTenant(
            @RequestHeader("Authorization") String token,
            @Valid @RequestBody SignupRequest req,
            HttpServletRequest request) {
        Long adminId = jwtProvider.getUserId(token.substring(7));
        TenancyAdminService.CreateTenantPayload payload = new TenancyAdminService.CreateTenantPayload();
        payload.orgName = req.getOrgName();
        payload.orgSlug = req.getOrgSlug();
        payload.firstName = req.getFirstName();
        payload.lastName = req.getLastName();
        payload.email = req.getEmail();
        payload.phone = req.getPhone();
        payload.username = req.getUsername();
        payload.password = req.getPassword();
        return tenancyService.createTenant(adminId, payload, request);
    }

    @GetMapping("/tenants/{tenantId}")
    public Map<String, Object> getTenantDetail(@PathVariable UUID tenantId) {
        return tenancyService.getTenantDetail(tenantId);
    }

    @PutMapping("/tenants/{tenantId}/profile")
    public Map<String, Object> updateTenantProfile(
            @RequestHeader("Authorization") String token,
            @PathVariable UUID tenantId,
            @RequestBody TenancyAdminService.TenantProfilePayload req) {
        Long adminId = jwtProvider.getUserId(token.substring(7));
        return tenancyService.updateTenantProfile(tenantId, adminId, req);
    }

    @PutMapping("/tenants/{tenantId}/features")
    public Map<String, Object> updateTenantFeatures(
            @RequestHeader("Authorization") String token,
            @PathVariable UUID tenantId,
            @RequestBody Map<String, Object> req) {
        Long adminId = jwtProvider.getUserId(token.substring(7));
        return tenancyService.updateTenantFeatures(tenantId, adminId, req);
    }

    @PutMapping("/tenants/{tenantId}/sms-settings")
    public Map<String, Object> updateTenantSmsSettings(
            @RequestHeader("Authorization") String token,
            @PathVariable UUID tenantId,
            @RequestBody TenancyAdminService.SmsSettingsPayload req) {
        Long adminId = jwtProvider.getUserId(token.substring(7));
        return tenancyService.updateTenantSmsSettings(tenantId, adminId, req);
    }

    @PutMapping("/tenants/{tenantId}/visit-note-type")
    public Map<String, Object> updateTenantVisitNoteType(
            @RequestHeader("Authorization") String token,
            @PathVariable UUID tenantId,
            @RequestBody Map<String, String> req) {
        Long adminId = jwtProvider.getUserId(token.substring(7));
        String code = req != null ? req.get("visitNoteType") : null;
        return tenancyService.updateTenantVisitNoteType(tenantId, adminId, code);
    }

    @GetMapping("/visit-note-types")
    public List<Map<String, Object>> listVisitNoteTypes() {
        return tenancyService.listVisitNoteTypes();
    }

    @PostMapping("/visit-note-types")
    @ResponseStatus(HttpStatus.CREATED)
    public List<Map<String, Object>> createVisitNoteType(
            @RequestHeader("Authorization") String token,
            @RequestBody TenancyAdminService.VisitNoteTypePayload req) {
        Long adminId = jwtProvider.getUserId(token.substring(7));
        return tenancyService.createVisitNoteType(adminId, req);
    }

    public static class SignupRequest {
        @NotBlank @Size(min = 2, max = 100)
        private String orgName;
        @NotBlank @Size(min = 3, max = 40)
        private String orgSlug;
        @NotBlank @Size(min = 2, max = 50)
        private String firstName;
        @NotBlank @Size(min = 2, max = 50)
        private String lastName;
        @NotBlank @Email
        private String email;
        private String phone;
        @NotBlank @Size(min = 3, max = 30)
        private String username;
        @NotBlank @Size(min = 8, max = 128)
        private String password;

        public String getOrgName() { return orgName; }
        public void setOrgName(String v) { this.orgName = v; }
        public String getOrgSlug() { return orgSlug; }
        public void setOrgSlug(String v) { this.orgSlug = v; }
        public String getFirstName() { return firstName; }
        public void setFirstName(String v) { this.firstName = v; }
        public String getLastName() { return lastName; }
        public void setLastName(String v) { this.lastName = v; }
        public String getEmail() { return email; }
        public void setEmail(String v) { this.email = v; }
        public String getPhone() { return phone; }
        public void setPhone(String v) { this.phone = v; }
        public String getUsername() { return username; }
        public void setUsername(String v) { this.username = v; }
        public String getPassword() { return password; }
        public void setPassword(String v) { this.password = v; }
    }
}
