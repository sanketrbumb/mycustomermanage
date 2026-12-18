package com.yourowncrm.controller;

import com.yourowncrm.exception.ResourceNotFoundException;
import com.yourowncrm.model.ExternalProvider;
import com.yourowncrm.model.ReminderTemplate;
import com.yourowncrm.repository.ExternalProviderRepository;
import com.yourowncrm.repository.ReminderTemplateRepository;
import com.yourowncrm.repository.VisitStatusRepository;
import com.yourowncrm.security.JwtTokenProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/reminders")
public class ReminderAdminController {

    private final ExternalProviderRepository providerRepo;
    private final ReminderTemplateRepository templateRepo;
    private final VisitStatusRepository visitStatusRepo;
    private final JwtTokenProvider jwtProvider;
    private final com.yourowncrm.service.impl.EmailService emailService;
    private final com.yourowncrm.service.impl.ReminderSchedulerService schedulerService;
    private final com.yourowncrm.service.impl.TenantEmailSettingsService tenantEmailSettings;
    private final com.yourowncrm.service.impl.TenantSmsSettingsService tenantSmsSettings;

    @Value("${app.email.tenant-provider-settings-enabled:false}")
    private boolean tenantEmailProviderSettingsEnabled;

    @Autowired
    public ReminderAdminController(ExternalProviderRepository providerRepo,
                                     ReminderTemplateRepository templateRepo,
                                     VisitStatusRepository visitStatusRepo,
                                     JwtTokenProvider jwtProvider,
                                     com.yourowncrm.service.impl.EmailService emailService,
                                     com.yourowncrm.service.impl.ReminderSchedulerService schedulerService,
                                     com.yourowncrm.service.impl.TenantEmailSettingsService tenantEmailSettings,
                                     com.yourowncrm.service.impl.TenantSmsSettingsService tenantSmsSettings) {
        this.providerRepo = providerRepo;
        this.templateRepo = templateRepo;
        this.visitStatusRepo = visitStatusRepo;
        this.jwtProvider  = jwtProvider;
        this.emailService = emailService;
        this.schedulerService = schedulerService;
        this.tenantEmailSettings = tenantEmailSettings;
        this.tenantSmsSettings = tenantSmsSettings;
    }

    @GetMapping("/languages")
    public List<Map<String, String>> getSupportedLanguages() {
        List<Map<String, String>> langs = new ArrayList<>();
        Map<String, String> en = new HashMap<>();
        en.put("code", "en");
        en.put("name", "English");
        langs.add(en);

        Map<String, String> es = new HashMap<>();
        es.put("code", "es");
        es.put("name", "Spanish");
        langs.add(es);

        return langs;
    }

    // ── External Providers ──────────────────────────────────────────────────────

    @GetMapping("/providers")
    @PreAuthorize("hasAuthority('SETTINGS_VIEW')")
    public List<ExternalProvider> getProviders(@RequestHeader("Authorization") String token) {
        UUID tenantId = jwtProvider.getTenantId(token.substring(7));
        // Never return config_json: it may contain provider API keys or other secrets.
        return providerRepo.findByTenantId(tenantId).stream().map(this::safeProvider).toList();
    }

    @PostMapping("/providers")
    @PreAuthorize("hasAuthority('SETTINGS_EDIT')")
    public ExternalProvider saveProvider(@RequestHeader("Authorization") String token,
                                         @RequestBody ExternalProvider provider) {
        UUID tenantId = jwtProvider.getTenantId(token.substring(7));
        if ("SMS".equalsIgnoreCase(provider.getProviderType())) {
            throw new ResponseStatusException(HttpStatus.GONE, "SMS credentials are centrally managed by Your Own CRM; tenant-level provider credentials are not supported");
        }
        if ("EMAIL".equalsIgnoreCase(provider.getProviderType()) && !tenantEmailProviderSettingsEnabled) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Email provider settings are centrally managed by Your Own CRM");
        }
        provider.setTenantId(tenantId);
        
        Optional<ExternalProvider> existing = providerRepo
                .findByTenantIdAndProviderType(tenantId, provider.getProviderType());
        if (existing.isPresent()) {
            ExternalProvider p = existing.get();
            p.setProviderName(provider.getProviderName());
            p.setConfigJson(provider.getConfigJson());
            p.setActive(provider.isActive());
            return safeProvider(providerRepo.save(p));
        }
        return safeProvider(providerRepo.save(provider));
    }

    @PostMapping("/providers/test-email")
    @PreAuthorize("hasAuthority('SETTINGS_EDIT')")
    public ResponseEntity<Map<String, Object>> testEmailProvider(
            @RequestHeader("Authorization") String token, @RequestBody Map<String, String> req) {
        UUID tenantId = jwtProvider.getTenantId(token.substring(7));
        try {
            // Central platform-owned Resend configuration only. Never accept API keys
            // or sender addresses from a tenant/browser request.
            String toEmail = req.get("toEmail");
            Map<String, Object> result = emailService.sendTestEmail(tenantId, toEmail);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            Map<String, Object> err = new HashMap<>();
            err.put("success", false);
            err.put("message", e.getMessage());
            return ResponseEntity.badRequest().body(err);
        }
    }

    @PostMapping("/trigger-now")
    @PreAuthorize("hasAuthority('SETTINGS_EDIT')")
    public ResponseEntity<Map<String, Object>> triggerRemindersNow(
            @RequestHeader("Authorization") String token) {
        UUID tenantId = jwtProvider.getTenantId(token.substring(7));
        int sentCount = schedulerService.checkAndSendRemindersForTenant(tenantId);
        Map<String, Object> res = new HashMap<>();
        res.put("success", true);
        res.put("sentCount", sentCount);
        res.put("message", "Reminder check complete. " + sentCount + " reminder(s) accepted for dispatch.");
        return ResponseEntity.ok(res);
    }

    // ── Tenant email notification preference ───────────────────────────────────

    @GetMapping("/email-settings")
    @PreAuthorize("hasAuthority('SETTINGS_VIEW')")
    public Map<String, Object> getEmailSettings(@RequestHeader("Authorization") String token) {
        UUID tenantId = jwtProvider.getTenantId(token.substring(7));
        return Map.of("emailEnabled", tenantEmailSettings.isEnabled(tenantId));
    }

    @PutMapping("/email-settings")
    @PreAuthorize("hasAuthority('SETTINGS_EDIT')")
    public Map<String, Object> updateEmailSettings(@RequestHeader("Authorization") String token,
                                                   @RequestBody Map<String, Object> request) {
        UUID tenantId = jwtProvider.getTenantId(token.substring(7));
        Object value = request.get("emailEnabled");
        if (!(value instanceof Boolean enabled))
            throw new IllegalArgumentException("emailEnabled must be true or false");
        return Map.of("emailEnabled", tenantEmailSettings.setEnabled(tenantId, enabled));
    }

    // ── Tenant SMS subscription preference ──────────────────────────────────────
    @GetMapping("/sms-settings")
    @PreAuthorize("hasAuthority('SETTINGS_VIEW')")
    public Map<String, Object> getSmsSettings(@RequestHeader("Authorization") String token) {
        UUID tenantId = jwtProvider.getTenantId(token.substring(7));
        var setting = tenantSmsSettings.get(tenantId);
        return Map.of("smsEnabled", setting.isSmsEnabled(), "senderNumber", setting.getSenderNumber() == null ? "" : setting.getSenderNumber(),
                "monthlySmsLimit", 500);
    }

    @PutMapping("/sms-settings")
    @PreAuthorize("hasAuthority('SETTINGS_EDIT')")
    public Map<String, Object> updateSmsSettings(@RequestHeader("Authorization") String token,
                                                  @RequestBody Map<String, Object> request) {
        UUID tenantId = jwtProvider.getTenantId(token.substring(7));
        Object value = request.get("smsEnabled");
        if (!(value instanceof Boolean enabled)) throw new IllegalArgumentException("smsEnabled must be true or false");
        boolean saved = tenantSmsSettings.setEnabled(tenantId, enabled);
        var setting = tenantSmsSettings.get(tenantId);
        return Map.of("smsEnabled", saved, "senderNumber", setting.getSenderNumber() == null ? "" : setting.getSenderNumber(),
                "monthlySmsLimit", 500);
    }

    // ── Reminder Templates ──────────────────────────────────────────────────────

    private void requireEmailEnabled(UUID tenantId) {
        if (!tenantEmailSettings.isEnabled(tenantId))
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Enable Email notification service in Email Settings before managing templates");
    }

    private void requireChannelEnabled(UUID tenantId, String channel) {
        if ("EMAIL".equalsIgnoreCase(channel)) requireEmailEnabled(tenantId);
        else if ("SMS".equalsIgnoreCase(channel)) {
            if (!tenantSmsSettings.isEnabled(tenantId)) throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Enable SMS notifications in SMS Settings before managing SMS templates");
        } else throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported reminder channel");
    }

    @GetMapping("/templates")
    @PreAuthorize("hasAuthority('SETTINGS_VIEW')")
    public List<ReminderTemplate> getTemplates(@RequestHeader("Authorization") String token) {
        UUID tenantId = jwtProvider.getTenantId(token.substring(7));
        return templateRepo.findByTenantId(tenantId).stream()
                .filter(t -> ("EMAIL".equalsIgnoreCase(t.getChannel()) && tenantEmailSettings.isEnabled(tenantId))
                        || ("SMS".equalsIgnoreCase(t.getChannel()) && tenantSmsSettings.isEnabled(tenantId)))
                .toList();
    }

    @PostMapping("/templates")
    @PreAuthorize("hasAuthority('SETTINGS_EDIT')")
    public ReminderTemplate saveTemplate(@RequestHeader("Authorization") String token,
                                         @RequestBody ReminderTemplate template) {
        UUID tenantId = jwtProvider.getTenantId(token.substring(7));
        if (template.getChannel() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Template channel is required");
        requireChannelEnabled(tenantId, template.getChannel());
        template.setTenantId(tenantId);

        if (template.getVisitStatusId() != null) {
            visitStatusRepo.findByIdAndTenantId(template.getVisitStatusId(), tenantId)
                    .orElseThrow(() -> new ResourceNotFoundException("VisitStatus", template.getVisitStatusId()));
        }

        if (template.getId() != null) {
            ReminderTemplate existing = templateRepo.findByIdAndTenantId(template.getId(), tenantId)
                    .orElseThrow(() -> new ResourceNotFoundException("ReminderTemplate", template.getId()));
            existing.setName(template.getName());
            existing.setChannel(template.getChannel());
            existing.setLanguageCode(template.getLanguageCode());
            existing.setSubject(template.getSubject());
            existing.setBody(template.getBody());
            existing.setTimingValue(template.getTimingValue());
            existing.setTimingUnit(template.getTimingUnit());
            existing.setVisitStatusId(template.getVisitStatusId());
            existing.setActive(template.isActive());
            return templateRepo.save(existing);
        }
        return templateRepo.save(template);
    }

    @DeleteMapping("/templates/{id}")
    @PreAuthorize("hasAuthority('SETTINGS_EDIT')")
    public ResponseEntity<Void> deleteTemplate(@RequestHeader("Authorization") String token,
                                               @PathVariable Long id) {
        UUID tenantId = jwtProvider.getTenantId(token.substring(7));
        ReminderTemplate template = templateRepo.findByIdAndTenantId(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("ReminderTemplate", id));
        requireChannelEnabled(tenantId, template.getChannel());
        templateRepo.delete(template);
        return ResponseEntity.ok().build();
    }
    private ExternalProvider safeProvider(ExternalProvider provider) {
        ExternalProvider safe = new ExternalProvider();
        safe.setId(provider.getId());
        safe.setTenantId(provider.getTenantId());
        safe.setProviderType(provider.getProviderType());
        safe.setProviderName(provider.getProviderName());
        safe.setActive(provider.isActive());
        // API keys and other provider secrets must never be serialized back to clients.
        safe.setConfigJson(null);
        return safe;
    }

}
