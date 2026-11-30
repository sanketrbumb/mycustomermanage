package com.yourowncrm.controller;

import com.yourowncrm.exception.ResourceNotFoundException;
import com.yourowncrm.model.ExternalProvider;
import com.yourowncrm.model.ReminderTemplate;
import com.yourowncrm.repository.ExternalProviderRepository;
import com.yourowncrm.repository.ReminderTemplateRepository;
import com.yourowncrm.security.JwtTokenProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/reminders")
public class ReminderAdminController {

    private final ExternalProviderRepository providerRepo;
    private final ReminderTemplateRepository templateRepo;
    private final JwtTokenProvider jwtProvider;
    private final com.yourowncrm.service.impl.EmailService emailService;
    private final com.yourowncrm.service.impl.ReminderSchedulerService schedulerService;

    @Autowired
    public ReminderAdminController(ExternalProviderRepository providerRepo,
                                     ReminderTemplateRepository templateRepo,
                                     JwtTokenProvider jwtProvider,
                                     com.yourowncrm.service.impl.EmailService emailService,
                                     com.yourowncrm.service.impl.ReminderSchedulerService schedulerService) {
        this.providerRepo = providerRepo;
        this.templateRepo = templateRepo;
        this.jwtProvider  = jwtProvider;
        this.emailService = emailService;
        this.schedulerService = schedulerService;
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
        return providerRepo.findByTenantId(tenantId);
    }

    @PostMapping("/providers")
    @PreAuthorize("hasAuthority('SETTINGS_EDIT')")
    public ExternalProvider saveProvider(@RequestHeader("Authorization") String token,
                                         @RequestBody ExternalProvider provider) {
        UUID tenantId = jwtProvider.getTenantId(token.substring(7));
        provider.setTenantId(tenantId);
        
        Optional<ExternalProvider> existing = providerRepo
                .findByTenantIdAndProviderType(tenantId, provider.getProviderType());
        if (existing.isPresent()) {
            ExternalProvider p = existing.get();
            p.setProviderName(provider.getProviderName());
            p.setConfigJson(provider.getConfigJson());
            p.setActive(provider.isActive());
            return providerRepo.save(p);
        }
        return providerRepo.save(provider);
    }

    @PostMapping("/providers/test-email")
    @PreAuthorize("hasAuthority('SETTINGS_EDIT')")
    public ResponseEntity<Map<String, Object>> testEmailProvider(@RequestBody Map<String, String> req) {
        try {
            String providerName = req.get("providerName");
            String apiKey = req.get("apiKey");
            String fromEmail = req.get("fromEmail");
            String toEmail = req.get("toEmail");
            Map<String, Object> result = emailService.sendTestEmail(providerName, apiKey, fromEmail, toEmail);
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
        res.put("message", "Reminder check complete. " + sentCount + " reminder email(s) dispatched.");
        return ResponseEntity.ok(res);
    }

    // ── Reminder Templates ──────────────────────────────────────────────────────

    @GetMapping("/templates")
    @PreAuthorize("hasAuthority('SETTINGS_VIEW')")
    public List<ReminderTemplate> getTemplates(@RequestHeader("Authorization") String token) {
        UUID tenantId = jwtProvider.getTenantId(token.substring(7));
        return templateRepo.findByTenantId(tenantId);
    }

    @PostMapping("/templates")
    @PreAuthorize("hasAuthority('SETTINGS_EDIT')")
    public ReminderTemplate saveTemplate(@RequestHeader("Authorization") String token,
                                         @RequestBody ReminderTemplate template) {
        UUID tenantId = jwtProvider.getTenantId(token.substring(7));
        template.setTenantId(tenantId);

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
        templateRepo.delete(template);
        return ResponseEntity.ok().build();
    }
}
