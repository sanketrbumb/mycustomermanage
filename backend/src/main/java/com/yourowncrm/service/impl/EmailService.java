package com.yourowncrm.service.impl;

import com.yourowncrm.model.Appointment;
import com.yourowncrm.model.Invoice;
import com.yourowncrm.model.Tenant;
import com.yourowncrm.repository.TenantRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.*;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.http.client.SimpleClientHttpRequestFactory;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Tenant-gated email service. Enabled tenants use the platform-wide Resend
 * credentials stored encrypted in platform_email_settings and decrypted via GCP KMS.
 * The tenant's opt-in is checked before any provider credentials are loaded.
 */
@Service
public class EmailService {

    private static final Logger log = LoggerFactory.getLogger(EmailService.class);
    private static final String RESEND_URL   = "https://api.resend.com/emails";
    private static final String SENDGRID_URL = "https://api.sendgrid.com/v3/mail/send";

    private final RestTemplate restTemplate;
    private final TenantRepository tenantRepo;
    private final TenantEmailSettingsService tenantEmailSettings;
    private final PlatformEmailSettingsService platformEmailSettings;

    @Autowired
    public EmailService(TenantRepository tenantRepo,
                        TenantEmailSettingsService tenantEmailSettings,
                        PlatformEmailSettingsService platformEmailSettings) {
        this.tenantRepo = tenantRepo;
        this.tenantEmailSettings = tenantEmailSettings;
        this.platformEmailSettings = platformEmailSettings;
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(5000);
        requestFactory.setReadTimeout(15000);
        this.restTemplate = new RestTemplate(requestFactory);
    }

    // ── Appointment reminder ──────────────────────────────────────────────────

    @Async
    public void sendAppointmentReminder(Appointment appt, String recipientEmail) {
        if (!tenantEmailSettings.isEnabled(appt.getTenantId()) || recipientEmail == null || recipientEmail.isBlank()) return;

        String tenantName = getTenantName(appt.getTenantId());
        String date = appt.getApptDate().format(DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy"));
        String time = appt.getStartTime().toString();
        String service = appt.getVisitType() != null ? appt.getVisitType().getName() : "your appointment";
        String resource = appt.getResource() != null ? appt.getResource().getName() :
                          (appt.getStaffResource() != null
                              ? appt.getStaffResource().getFirstName() + " " + appt.getStaffResource().getLastName()
                              : "");
        String location = appt.getLocation() != null ? appt.getLocation().getName() : "";

        String subject = "Appointment Reminder — " + date;
        String html = """
            <div style="font-family:Georgia,serif;max-width:520px;margin:0 auto;color:#2a2a2a;">
              <div style="background:#1a4a3a;padding:24px 32px;">
                <div style="font-size:22px;font-weight:700;color:#fff;">%s</div>
              </div>
              <div style="padding:28px 32px;">
                <h2 style="color:#1a4a3a;margin-bottom:20px;">Your appointment is coming up</h2>
                <table style="width:100%%;border-collapse:collapse;font-size:14px;">
                  <tr><td style="padding:8px 0;color:#7a7a7a;width:90px;">Date</td>
                      <td style="padding:8px 0;font-weight:600;">%s</td></tr>
                  <tr><td style="padding:8px 0;color:#7a7a7a;">Time</td>
                      <td style="padding:8px 0;font-weight:600;">%s</td></tr>
                  <tr><td style="padding:8px 0;color:#7a7a7a;">Service</td>
                      <td style="padding:8px 0;font-weight:600;">%s</td></tr>
                  %s
                  %s
                </table>
                <p style="margin-top:24px;font-size:13px;color:#7a7a7a;">
                  If you need to reschedule or cancel, please contact us as soon as possible.
                </p>
              </div>
              <div style="background:#f5f0eb;padding:16px 32px;font-size:12px;color:#7a7a7a;text-align:center;">
                This reminder was sent by %s via Your Own CRM
              </div>
            </div>
            """.formatted(
                tenantName, date, time, service,
                resource.isBlank() ? "" : "<tr><td style='padding:8px 0;color:#7a7a7a;'>With</td><td style='padding:8px 0;font-weight:600;'>" + resource + "</td></tr>",
                location.isBlank() ? "" : "<tr><td style='padding:8px 0;color:#7a7a7a;'>Location</td><td style='padding:8px 0;font-weight:600;'>" + location + "</td></tr>",
                tenantName
        );

        send(appt.getTenantId(), recipientEmail,
             appt.getCustomer().getFirstName() + " " + appt.getCustomer().getLastName(),
             subject, html);
    }

    // ── Invoice email ─────────────────────────────────────────────────────────

    @Async
    public void sendInvoice(Invoice invoice, String recipientEmail) {
        if (!tenantEmailSettings.isEnabled(invoice.getTenantId()) || recipientEmail == null || recipientEmail.isBlank()) return;

        String tenantName = getTenantName(invoice.getTenantId());
        String subject = "Invoice " + invoice.getInvoiceNumber() + " from " + tenantName;
        String dueText = invoice.getDueDate() != null
            ? invoice.getDueDate().format(DateTimeFormatter.ofPattern("MMMM d, yyyy"))
            : "Upon receipt";

        StringBuilder lineRows = new StringBuilder();
        for (var item : invoice.getLineItems()) {
            lineRows.append("""
                <tr>
                  <td style="padding:8px 10px;border-bottom:1px solid #e8dfd6;">%s</td>
                  <td style="padding:8px 10px;text-align:center;border-bottom:1px solid #e8dfd6;">%s</td>
                  <td style="padding:8px 10px;text-align:right;font-weight:600;border-bottom:1px solid #e8dfd6;">$%.2f</td>
                </tr>
                """.formatted(item.getDescription(), item.getQuantity(), item.getTotalPrice()));
        }

        String html = """
            <div style="font-family:Georgia,serif;max-width:580px;margin:0 auto;color:#2a2a2a;">
              <div style="background:#1a4a3a;padding:24px 32px;display:flex;justify-content:space-between;align-items:center;">
                <div style="font-size:22px;font-weight:700;color:#fff;">%s</div>
                <div style="color:#c9a84c;font-size:18px;font-weight:700;">%s</div>
              </div>
              <div style="padding:28px 32px;">
                <table style="width:100%%;border-collapse:collapse;font-size:13px;margin-bottom:16px;">
                  <tr style="background:#e8f2ee;">
                    <th style="padding:9px 10px;text-align:left;">Description</th>
                    <th style="padding:9px 10px;text-align:center;">Qty</th>
                    <th style="padding:9px 10px;text-align:right;">Total</th>
                  </tr>
                  %s
                </table>
                <table style="width:260px;margin-left:auto;font-size:13px;border-collapse:collapse;">
                  <tr><td style="padding:5px 10px;color:#7a7a7a;">Subtotal</td>
                      <td style="padding:5px 10px;text-align:right;">$%.2f</td></tr>
                  <tr style="font-size:16px;font-weight:700;color:#1a4a3a;">
                    <td style="padding:8px 10px;border-top:2px solid #1a4a3a;">Total Due</td>
                    <td style="padding:8px 10px;text-align:right;border-top:2px solid #1a4a3a;">$%.2f</td>
                  </tr>
                </table>
                <p style="margin-top:20px;font-size:13px;color:#7a7a7a;">
                  <strong>Due:</strong> %s
                </p>
                %s
              </div>
              <div style="background:#f5f0eb;padding:16px 32px;font-size:12px;color:#7a7a7a;text-align:center;">
                Thank you for your business · %s
              </div>
            </div>
            """.formatted(
                tenantName, invoice.getInvoiceNumber(),
                lineRows,
                invoice.getGrossAmount(), invoice.getNetAmount(),
                dueText,
                invoice.getNotes() != null && !invoice.getNotes().isBlank()
                    ? "<p style='font-size:13px;color:#7a7a7a;border-top:1px solid #e8dfd6;padding-top:12px;margin-top:16px;'><strong>Notes:</strong> " + invoice.getNotes() + "</p>"
                    : "",
                tenantName
        );

        send(invoice.getTenantId(), recipientEmail, invoice.getCustomer().getFirstName() + " " + invoice.getCustomer().getLastName(),
             subject, html);
    }

    // ── Welcome email ─────────────────────────────────────────────────────────

    @Async
    public void sendWelcome(UUID tenantId, String toEmail, String toName, String orgName, String username) {
        if (!tenantEmailSettings.isEnabled(tenantId) || toEmail == null || toEmail.isBlank()) return;

        String html = """
            <div style="font-family:Georgia,serif;max-width:520px;margin:0 auto;color:#2a2a2a;">
              <div style="background:#1a4a3a;padding:24px 32px;">
                <div style="font-size:22px;font-weight:700;color:#fff;">✿ Your Own CRM</div>
              </div>
              <div style="padding:32px;">
                <h2 style="color:#1a4a3a;">Welcome, %s!</h2>
                <p>Your account for <strong>%s</strong> has been created.</p>
                <p><strong>Username:</strong> %s</p>
                <p style="margin-top:24px;">
                  <a href="http://localhost:4200/login"
                     style="background:#1a4a3a;color:#fff;padding:12px 24px;
                            border-radius:6px;text-decoration:none;font-weight:600;">
                    Sign In Now →
                  </a>
                </p>
                <p style="margin-top:24px;font-size:13px;color:#7a7a7a;">
                  Get started by adding your first location, staff member, and visit types
                  under the Admin section.
                </p>
              </div>
            </div>
            """.formatted(toName, orgName, username);

        send(tenantId, toEmail, toName, "Welcome to Your Own CRM!", html);
    }

    // ── Core send ─────────────────────────────────────────────────────────────

    private void send(UUID tenantId, String toEmail, String toName, String subject, String htmlBody) {
        sendReminderEmail(tenantId, toEmail, toName, subject, htmlBody);
    }

    /**
     * Synchronous send used by the reminder delivery worker. A true result means
     * the provider accepted the request (2xx); failures are returned to the
     * scheduler so the delivery can be retried instead of being marked sent.
     */
    public boolean sendReminderEmail(UUID tenantId, String toEmail, String toName, String subject, String htmlBody) {
        if (!tenantEmailSettings.isEnabled(tenantId)) {
            log.info("Email notifications are disabled for tenant {}; message to {} was skipped", tenantId, toEmail);
            return false;
        }
        if (toEmail == null || toEmail.isBlank()) {
            log.warn("Cannot send email without a recipient");
            return false;
        }

        // The tenant opt-in is checked before credentials are loaded. All enabled
        // tenants use the same centrally managed Resend account.
        try {
            PlatformEmailSettingsService.EmailConfiguration config = platformEmailSettings.getActiveConfiguration();
            if (config == null) {
                log.error("Central Resend configuration is missing or inactive; email was not sent");
                return false;
            }
            return sendWithResend(config.apiKey(), config.fromAddress(), config.fromName(),
                    toEmail, toName, subject, htmlBody);
        } catch (Exception ex) {
            log.error("Unable to load central email configuration: {}", ex.getMessage());
            return false;
        }
    }

    public boolean sendWithResend(String apiKey, String fromAddr, String fromNme, String toEmail, String toName, String subject, String htmlBody) {
        try {
            String effectiveKey = apiKey;
            if (effectiveKey == null || effectiveKey.isBlank()) {
                log.error("Central Resend API key is not configured in platform_email_settings");
                return false;
            }
            String senderAddress = fromAddr;
            if (senderAddress == null || senderAddress.isBlank()) {
                log.error("Resend sender address is not configured");
                return false;
            }
            String sender = (fromNme != null && !fromNme.isBlank())
                    ? fromNme + " <" + senderAddress + ">" : senderAddress;
            Map<String, Object> payload = Map.of(
                "from", sender,
                "to", List.of(toEmail),
                "subject", subject,
                "html", htmlBody
            );
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.setBearerAuth(effectiveKey);
            ResponseEntity<String> resp = restTemplate.postForEntity(
                RESEND_URL, new HttpEntity<>(payload, headers), String.class);
            boolean accepted = resp.getStatusCode().is2xxSuccessful();
            if (accepted) log.info("[Resend] Email accepted for {} — {}", toEmail, subject);
            else log.warn("[Resend] HTTP {} response for {}", resp.getStatusCode(), toEmail);
            return accepted;
        } catch (Exception e) {
            log.warn("[Resend] Failed to send email to {} ({}): {}", toEmail, subject, e.getMessage());
            return false;
        }
    }

    private boolean sendWithSendGrid(String apiKey, String fromAddr, String fromNme, String toEmail, String toName, String subject, String htmlBody) {
        try {
            if (apiKey == null || apiKey.isBlank()) {
                log.error("SendGrid is selected but APP_EMAIL_SENDGRID_API_KEY is not configured");
                return false;
            }
            if (fromAddr == null || fromAddr.isBlank()) {
                log.error("SendGrid sender address is not configured");
                return false;
            }
            Map<String, Object> payload = Map.of(
                "personalizations", List.of(Map.of(
                    "to", List.of(Map.of("email", toEmail, "name", toName != null ? toName : toEmail))
                )),
                "from", Map.of("email", fromAddr, "name", fromNme != null ? fromNme : "Your Own CRM"),
                "subject", subject,
                "content", List.of(Map.of("type", "text/html", "value", htmlBody))
            );
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.setBearerAuth(apiKey);
            ResponseEntity<String> resp = restTemplate.postForEntity(
                SENDGRID_URL, new HttpEntity<>(payload, headers), String.class);
            boolean accepted = resp.getStatusCode().is2xxSuccessful();
            if (accepted) log.info("[SendGrid] Email accepted for {} — {}", toEmail, subject);
            else log.warn("[SendGrid] HTTP {} response for {}", resp.getStatusCode(), toEmail);
            return accepted;
        } catch (Exception e) {
            log.warn("[SendGrid] Failed to send email to {} ({}): {}", toEmail, subject, e.getMessage());
            return false;
        }
    }

    /** Sends a test through the same centrally configured Resend path used by reminders. */
    public Map<String, Object> sendTestEmail(UUID tenantId, String toEmail) {
        if (!tenantEmailSettings.isEnabled(tenantId))
            throw new IllegalStateException("Enable Email notification service in Email Settings before sending a test email");
        if (toEmail == null || toEmail.isBlank() || !toEmail.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) {
            throw new IllegalArgumentException("A valid recipient email address is required");
        }
        PlatformEmailSettingsService.EmailConfiguration config = platformEmailSettings.getActiveConfiguration();
        if (config == null) throw new IllegalStateException("Central Resend configuration is not active");
        String subject = "Your Own CRM — Resend configuration test";
        String html = "<div style=\"font-family:Arial,sans-serif;max-width:520px;margin:auto;padding:24px\">"
                + "<h2>Your Own CRM email test</h2>"
                + "<p>Resend accepted this test message from your central CRM email service.</p>"
                + "<p style=\"color:#666;font-size:12px\">" + java.time.Instant.now() + "</p></div>";
        boolean accepted = sendWithResend(config.apiKey(), config.fromAddress(), config.fromName(),
                toEmail.trim(), null, subject, html);
        if (!accepted) {
            throw new IllegalStateException("Resend did not accept the test email. Check backend logs and Resend domain/API-key configuration.");
        }
        return Map.of("success", true, "message", "Resend accepted the test email. Check the recipient inbox and Resend delivery logs.");
    }

    private String getTenantName(UUID tenantId) {
        return tenantRepo.findById(tenantId)
            .map(Tenant::getName)
            .orElse("Your Practice");
    }
}
