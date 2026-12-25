package com.yourowncrm.controller;

import com.yourowncrm.service.impl.TenancyAdminAuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/tenancy-admin/auth")
public class TenancyAdminAuthController {

    private final TenancyAdminAuthService authService;

    public TenancyAdminAuthController(TenancyAdminAuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/login")
    public Map<String, Object> login(@Valid @RequestBody LoginPayload req, HttpServletRequest request) {
        return authService.login(req.getUsername(), req.getPassword(), request.getRemoteAddr());
    }

    @PostMapping("/reset-password")
    @PreAuthorize("hasRole('TENANCY_ADMIN')")
    public Map<String, Object> resetPassword(
            @RequestHeader("Authorization") String token,
            @Valid @RequestBody ResetPasswordPayload req) {
        return authService.resetPassword(
                token.substring(7),
                req.getCurrentPassword(),
                req.getNewPassword(),
                req.getConfirmPassword());
    }

    @GetMapping("/me")
    @PreAuthorize("hasRole('TENANCY_ADMIN')")
    public Map<String, Object> me(@RequestHeader("Authorization") String token) {
        return authService.me(token.substring(7));
    }

    @PostMapping("/logout")
    public void logout(@RequestHeader(value = "Authorization", required = false) String token) {
        authService.logout(token);
    }

    public static class LoginPayload {
        @NotBlank
        private String username;
        @NotBlank
        private String password;

        public String getUsername() { return username; }
        public void setUsername(String v) { this.username = v; }
        public String getPassword() { return password; }
        public void setPassword(String v) { this.password = v; }
    }

    public static class ResetPasswordPayload {
        @NotBlank
        private String currentPassword;
        @NotBlank @Size(min = 8, max = 128)
        private String newPassword;
        @NotBlank
        private String confirmPassword;

        public String getCurrentPassword() { return currentPassword; }
        public void setCurrentPassword(String v) { this.currentPassword = v; }
        public String getNewPassword() { return newPassword; }
        public void setNewPassword(String v) { this.newPassword = v; }
        public String getConfirmPassword() { return confirmPassword; }
        public void setConfirmPassword(String v) { this.confirmPassword = v; }
    }
}
