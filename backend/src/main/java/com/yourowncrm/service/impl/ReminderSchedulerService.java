package com.yourowncrm.service.impl;

import com.yourowncrm.model.Appointment;
import com.yourowncrm.model.Customer;
import com.yourowncrm.model.MessageDelivery;
import com.yourowncrm.model.ReminderTemplate;
import com.yourowncrm.model.Tenant;
import com.yourowncrm.repository.AppointmentRepository;
import com.yourowncrm.repository.MessageDeliveryRepository;
import com.yourowncrm.repository.ReminderTemplateRepository;
import com.yourowncrm.repository.TenantRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class ReminderSchedulerService {
    private static final Logger log = LoggerFactory.getLogger(ReminderSchedulerService.class);
    private static final int MAX_ATTEMPTS = 5;
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy");
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("h:mm a");

    private final ReminderTemplateRepository templateRepo;
    private final AppointmentRepository apptRepo;
    private final MessageDeliveryRepository deliveryRepo;
    private final TenantRepository tenantRepo;
    private final EmailService emailService;
    private final TenantEmailSettingsService tenantEmailSettings;
    private final TelnyxSmsService telnyxSmsService;
    private final TenantSmsSettingsService tenantSmsSettings;

    public ReminderSchedulerService(ReminderTemplateRepository templateRepo,
                                    AppointmentRepository apptRepo,
                                    MessageDeliveryRepository deliveryRepo,
                                    TenantRepository tenantRepo,
                                    EmailService emailService,
                                    TenantEmailSettingsService tenantEmailSettings,
                                    TelnyxSmsService telnyxSmsService,
                                    TenantSmsSettingsService tenantSmsSettings) {
        this.templateRepo = templateRepo;
        this.apptRepo = apptRepo;
        this.deliveryRepo = deliveryRepo;
        this.tenantRepo = tenantRepo;
        this.emailService = emailService;
        this.tenantEmailSettings = tenantEmailSettings;
        this.telnyxSmsService = telnyxSmsService;
        this.tenantSmsSettings = tenantSmsSettings;
    }

    /** Run once a minute. Each tenant's appointments are interpreted in its configured timezone. */
    @Scheduled(fixedDelay = 60000)
    @Transactional
    public int checkAndSendReminders() {
        List<ReminderTemplate> allTemplates = templateRepo.findAll();
        Map<UUID, List<ReminderTemplate>> byTenant = allTemplates.stream()
                .filter(ReminderTemplate::isActive)
                .collect(Collectors.groupingBy(ReminderTemplate::getTenantId));
        int processed = 0;
        for (Map.Entry<UUID, List<ReminderTemplate>> entry : byTenant.entrySet()) {
            Tenant tenant = tenantRepo.findById(entry.getKey()).orElse(null);
            if (tenant != null) {
                List<ReminderTemplate> eligible = entry.getValue().stream().filter(t -> {
                    String channel = t.getChannel();
                    return ("EMAIL".equalsIgnoreCase(channel) && tenantEmailSettings.isEnabled(tenant.getId()))
                            || ("SMS".equalsIgnoreCase(channel) && tenantSmsSettings.isEnabled(tenant.getId()));
                }).toList();
                processed += processTenant(tenant, eligible);
            }
        }
        return processed;
    }

    /** Manual trigger remains tenant-scoped. */
    @Transactional
    public int checkAndSendRemindersForTenant(UUID tenantId) {
        Tenant tenant = tenantRepo.findById(tenantId).orElse(null);
        if (tenant == null) return 0;
        List<ReminderTemplate> eligible = templateRepo.findByTenantId(tenantId).stream()
                .filter(ReminderTemplate::isActive)
                .filter(t -> ("EMAIL".equalsIgnoreCase(t.getChannel()) && tenantEmailSettings.isEnabled(tenantId))
                        || ("SMS".equalsIgnoreCase(t.getChannel()) && tenantSmsSettings.isEnabled(tenantId)))
                .toList();
        return processTenant(tenant, eligible);
    }

    private int processTenant(Tenant tenant, List<ReminderTemplate> templates) {
        if (templates.isEmpty()) return 0;
        ZoneId zone = resolveZone(tenant.getTimezone());
        ZonedDateTime nowZoned = ZonedDateTime.now(zone);
        Instant now = nowZoned.toInstant();
        int maxLeadDays = templates.stream().mapToInt(t -> Math.max(1, (calculateLeadMinutes(t) / 1440) + 1)).max().orElse(1);
        LocalDate from = nowZoned.toLocalDate();
        LocalDate to = from.plusDays(Math.min(maxLeadDays + 1L, 3650L));
        List<Appointment> appointments = apptRepo.findByDateRange(tenant.getId(), from, to);

        // Templates sharing a name/channel are language variants. Pick exactly one language
        // per customer: preferred language first, English only as a true fallback.
        Map<String, List<ReminderTemplate>> variants = templates.stream()
                .filter(t -> "EMAIL".equalsIgnoreCase(t.getChannel()) || "SMS".equalsIgnoreCase(t.getChannel()))
                .collect(Collectors.groupingBy(t -> t.getChannel().toUpperCase(Locale.ROOT) + "|" + t.getName()));

        int processed = 0;
        for (Appointment appointment : appointments) {
            if (appointment.getDeletedAt() != null || appointment.getVisitStatus() == null) continue;
            Customer customer = appointment.getCustomer();
            if (customer == null || !tenant.getId().equals(customer.getTenantId())
                    || !tenant.getId().equals(appointment.getTenantId())) continue;
            LocalDateTime appointmentLocal = LocalDateTime.of(appointment.getApptDate(), appointment.getStartTime());
            Instant appointmentInstant = appointmentLocal.atZone(zone).toInstant();
            if (!appointmentInstant.isAfter(now)) continue; // never send a reminder after the appointment begins

            for (List<ReminderTemplate> group : variants.values()) {
                String preferred = customer.getPreferredLanguage() == null || customer.getPreferredLanguage().isBlank()
                        ? "en" : customer.getPreferredLanguage().toLowerCase(Locale.ROOT);
                ReminderTemplate selected = group.stream()
                        .filter(t -> preferred.equalsIgnoreCase(t.getLanguageCode()))
                        .findFirst()
                        .orElseGet(() -> group.stream().filter(t -> "en".equalsIgnoreCase(t.getLanguageCode())).findFirst().orElse(null));
                if (selected == null) continue;

                // Match appointment status when template specifies one; otherwise keep default non-terminal guard.
                if (selected.getVisitStatusId() != null) {
                    if (!selected.getVisitStatusId().equals(appointment.getVisitStatus().getId())) continue;
                } else if (appointment.getVisitStatus().isTerminal()) {
                    continue;
                }

                int leadMinutes = calculateLeadMinutes(selected);
                Instant scheduledAt = appointmentInstant.minus(Duration.ofMinutes(leadMinutes));
                if (now.isBefore(scheduledAt)) continue;
                String channel = selected.getChannel().toUpperCase(Locale.ROOT);
                String recipient;
                if ("EMAIL".equals(channel)) {
                    if (!customer.isOptInEmail() || customer.getEmail() == null || customer.getEmail().isBlank()) continue;
                    recipient = customer.getEmail().trim();
                } else {
                    // Customer SMS consent is tenant/customer-specific; never infer consent from email opt-in.
                    if (!customer.isOptInSms()) continue;
                    recipient = customer.getPhone() == null ? "" : customer.getPhone().trim();
                    if (recipient.isBlank()) continue;
                }

                try {
                    deliveryRepo.insertIfAbsent(tenant.getId(), appointment.getId(), selected.getId(),
                            channel, recipient, scheduledAt, now);
                    MessageDelivery delivery = deliveryRepo.findForUpdate(tenant.getId(), appointment.getId(), selected.getId()).orElse(null);
                    if (delivery == null || "SENT".equals(delivery.getStatus()) || "ACCEPTED".equals(delivery.getStatus()) || "UNSUPPORTED".equals(delivery.getStatus())
                            || delivery.getAttemptCount() >= MAX_ATTEMPTS
                            || (delivery.getNextAttemptAt() != null && delivery.getNextAttemptAt().isAfter(now))) continue;

                    delivery.setCustomerId(customer.getId());
                    delivery.setAttemptCount(delivery.getAttemptCount() + 1);
                    if ("SMS".equals(channel)) {
                        TelnyxSmsService.SendResult result = telnyxSmsService.send(tenant.getId(), recipient,
                                render(selected.getBody(), appointment, customer));
                        // Telnyx acceptance is not proof of handset delivery; webhook processing can later set DELIVERED/FAILED.
                        delivery.setStatus("ACCEPTED");
                        delivery.setProviderMessageId(result.messageId());
                        delivery.setSentAt(Instant.now());
                        delivery.setNextAttemptAt(null);
                        delivery.setLastError(null);
                        processed++;
                        log.info("SMS accepted by Telnyx for tenant {}, appointment {}, template {}, segments {}",
                                tenant.getId(), appointment.getId(), selected.getId(), result.segments());
                    } else {
                        boolean accepted = emailService.sendReminderEmail(tenant.getId(), recipient,
                                safeName(customer.getFirstName(), customer.getLastName()),
                                render(selected.getSubject() == null || selected.getSubject().isBlank()
                                        ? "Appointment Reminder" : selected.getSubject(), appointment, customer),
                                buildHtml(selected, appointment, customer));
                        if (accepted) {
                            delivery.setStatus("SENT");
                            delivery.setSentAt(Instant.now());
                            delivery.setNextAttemptAt(null);
                            delivery.setLastError(null);
                            processed++;
                            log.info("Reminder accepted by email provider for tenant {}, appointment {}, template {}",
                                    tenant.getId(), appointment.getId(), selected.getId());
                        } else {
                            delivery.setStatus("FAILED");
                            delivery.setLastError("Email provider did not accept the message. Check provider configuration and application logs.");
                            delivery.setNextAttemptAt(Instant.now().plus(retryDelay(delivery.getAttemptCount())));
                        }
                    }
                    deliveryRepo.save(delivery);
                } catch (DataAccessException e) {
                    log.error("Unable to persist reminder delivery for tenant {}, appointment {} and template {}: {}",
                            tenant.getId(), appointment.getId(), selected.getId(), e.getMessage());
                } catch (TelnyxSmsService.SmsQuotaExceededException e) {
                    MessageDelivery deferred = deliveryRepo.findForUpdate(tenant.getId(), appointment.getId(), selected.getId()).orElse(null);
                    if (deferred != null) {
                        deferred.setStatus("FAILED");
                        deferred.setAttemptCount(0);
                        deferred.setLastError("Monthly SMS allowance reached; retry deferred until the next monthly cycle.");
                        deferred.setNextAttemptAt(LocalDate.now(ZoneOffset.UTC).plusMonths(1).withDayOfMonth(1).atStartOfDay().toInstant(ZoneOffset.UTC));
                        deliveryRepo.save(deferred);
                    }
                } catch (Exception e) {
                    log.warn("Reminder dispatch failed for tenant {}, appointment {}, template {}: {}",
                            tenant.getId(), appointment.getId(), selected.getId(), e.getMessage());
                    MessageDelivery failed = deliveryRepo.findForUpdate(tenant.getId(), appointment.getId(), selected.getId()).orElse(null);
                    if (failed != null && !"SENT".equals(failed.getStatus()) && !"ACCEPTED".equals(failed.getStatus())) {
                        failed.setStatus("FAILED");
                        failed.setLastError(e.getMessage() == null ? "SMS/email dispatch failed" : e.getMessage());
                        failed.setNextAttemptAt(Instant.now().plus(retryDelay(Math.max(1, failed.getAttemptCount()))));
                        deliveryRepo.save(failed);
                    }
                }
            }
        }
        return processed;
    }

    private int calculateLeadMinutes(ReminderTemplate template) {
        int value = template.getTimingValue() == null ? 24 : template.getTimingValue();
        if (value <= 0) return 0;
        String unit = template.getTimingUnit() == null ? "HOURS" : template.getTimingUnit().toUpperCase(Locale.ROOT);
        long minutes = switch (unit) {
            case "MINUTES" -> value;
            case "HOURS" -> (long) value * 60L;
            case "DAYS" -> (long) value * 1440L;
            case "WEEKS" -> (long) value * 10080L;
            default -> (long) value * 60L;
        };
        // A ten-year ceiling prevents malformed settings from creating unbounded date scans.
        return (int) Math.min(minutes, 3650L * 1440L);
    }

    private Duration retryDelay(int attempt) {
        return switch (attempt) {
            case 1 -> Duration.ofMinutes(5);
            case 2 -> Duration.ofMinutes(15);
            case 3 -> Duration.ofMinutes(60);
            default -> Duration.ofHours(6);
        };
    }

    private ZoneId resolveZone(String timezone) {
        if (timezone == null || timezone.isBlank()) return ZoneId.of("UTC");
        try { return ZoneId.of(timezone); }
        catch (DateTimeException ex) {
            log.warn("Invalid tenant timezone '{}'; falling back to UTC", timezone);
            return ZoneId.of("UTC");
        }
    }

    private String safeName(String first, String last) {
        return ((first == null ? "" : first) + " " + (last == null ? "" : last)).trim();
    }

    private String buildHtml(ReminderTemplate template, Appointment appointment, Customer customer) {
        String subject = render(template.getSubject() == null ? "Appointment Reminder" : template.getSubject(), appointment, customer);
        String body = render(template.getBody(), appointment, customer);
        return """
            <div style="font-family:Arial,sans-serif;max-width:550px;margin:0 auto;color:#2a2a2a;border:1px solid #e2e8f0;border-radius:10px;overflow:hidden;">
              <div style="background:#1a4a3a;padding:20px 24px;color:#ffffff;"><h2 style="margin:0;font-size:20px;">%s</h2></div>
              <div style="padding:24px;background:#ffffff;line-height:1.6;"><div style="white-space:pre-line;font-size:15px;color:#334155;">%s</div></div>
              <div style="background:#f8fafc;padding:14px 24px;font-size:12px;color:#64748b;text-align:center;border-top:1px solid #e2e8f0;">Sent automatically by Your Own CRM</div>
            </div>
            """.formatted(escapeHtml(subject), escapeHtml(body));
    }

    private String render(String source, Appointment appointment, Customer customer) {
        if (source == null) return "";
        Map<String, String> values = new HashMap<>();
        values.put("{customer_name}", safeName(customer.getFirstName(), customer.getLastName()));
        values.put("{appointment_date}", appointment.getApptDate().format(DATE_FORMAT));
        values.put("{appointment_time}", appointment.getStartTime().format(TIME_FORMAT));
        values.put("{location_name}", appointment.getLocation() == null ? "Our Practice Location" : appointment.getLocation().getName());
        String staff = "";
        if (appointment.getStaffResource() != null) staff = safeName(appointment.getStaffResource().getFirstName(), appointment.getStaffResource().getLastName());
        else if (appointment.getStaff() != null) staff = safeName(appointment.getStaff().getFirstName(), appointment.getStaff().getLastName());
        else if (appointment.getResource() != null) staff = appointment.getResource().getName();
        values.put("{staff_name}", staff);
        String result = source;
        for (Map.Entry<String, String> value : values.entrySet()) result = result.replace(value.getKey(), value.getValue());
        return result;
    }

    private String escapeHtml(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }
}
