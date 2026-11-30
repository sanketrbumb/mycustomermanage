package com.yourowncrm.service.impl;

import com.yourowncrm.model.Appointment;
import com.yourowncrm.model.Customer;
import com.yourowncrm.model.ReminderTemplate;
import com.yourowncrm.repository.AppointmentRepository;
import com.yourowncrm.repository.ReminderTemplateRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
public class ReminderSchedulerService {

    private static final Logger log = LoggerFactory.getLogger(ReminderSchedulerService.class);

    private final ReminderTemplateRepository templateRepo;
    private final AppointmentRepository apptRepo;
    private final EmailService emailService;

    @Autowired
    public ReminderSchedulerService(ReminderTemplateRepository templateRepo,
                                   AppointmentRepository apptRepo,
                                   EmailService emailService) {
        this.templateRepo = templateRepo;
        this.apptRepo = apptRepo;
        this.emailService = emailService;
    }

    /**
     * Periodically evaluate all upcoming appointments against active reminder templates.
     * Fixed rate: Every 30 seconds.
     */
    @Scheduled(fixedRate = 30000)
    @org.springframework.transaction.annotation.Transactional
    public int checkAndSendReminders() {
        return checkAndSendTemplates(templateRepo.findAll());
    }

    /**
     * Manual trigger scoped to a single tenant.
     */
    @org.springframework.transaction.annotation.Transactional
    public int checkAndSendRemindersForTenant(UUID tenantId) {
        return checkAndSendTemplates(templateRepo.findByTenantId(tenantId));
    }

    private int checkAndSendTemplates(List<ReminderTemplate> templates) {
        if (templates.isEmpty()) {
            return 0;
        }

        int sentCount = 0;
        LocalDateTime now = LocalDateTime.now();

        for (ReminderTemplate template : templates) {
            if (!template.isActive()) {
                continue;
            }

            int leadMinutes = calculateLeadMinutes(template.getTimingValue(), template.getTimingUnit());
            // Evaluate appointments starting within a 15-minute window around (now + leadMinutes)
            // or past due appointments that haven't been sent yet within today
            LocalDateTime targetTime = now.plusMinutes(leadMinutes);
            LocalDate targetDate = targetTime.toLocalDate();

            List<Appointment> candidateAppts = apptRepo.findByDateRange(template.getTenantId(), LocalDate.now(), LocalDate.now().plusDays(7));

            for (Appointment appt : candidateAppts) {
                if (appt.getReminderSentAt() != null || appt.getDeletedAt() != null) {
                    continue;
                }

                Customer customer = appt.getCustomer();
                if (customer == null || customer.getEmail() == null || customer.getEmail().isBlank()) {
                    continue;
                }

                // Check opt-in preference for Email channel
                if ("EMAIL".equalsIgnoreCase(template.getChannel())) {
                    if (!customer.isOptInEmail()) {
                        continue; // Customer opted out of email reminders
                    }
                }

                // Match language preference if specified
                String prefLang = customer.getPreferredLanguage() != null ? customer.getPreferredLanguage() : "en";
                if (!prefLang.equalsIgnoreCase(template.getLanguageCode()) && !"en".equalsIgnoreCase(template.getLanguageCode())) {
                    continue;
                }

                // Check timing condition: Is appt time <= targetTime (lead time reached)?
                LocalDateTime apptDateTime = LocalDateTime.of(appt.getApptDate(), appt.getStartTime());
                long minutesUntilAppt = java.time.Duration.between(now, apptDateTime).toMinutes();

                // Trigger if minutesUntilAppt is within leadMinutes range (e.g. <= 60 minutes for 1-hour lead time)
                if (minutesUntilAppt <= leadMinutes && minutesUntilAppt >= -30) {
                    try {
                        dispatchReminder(template, appt, customer);
                        appt.setReminderSentAt(Instant.now());
                        apptRepo.save(appt);
                        sentCount++;
                        log.info("[ReminderScheduler] Successfully dispatched {} reminder for appointment #{} to {}",
                                template.getChannel(), appt.getId(), customer.getEmail());
                    } catch (Exception e) {
                        log.error("[ReminderScheduler] Failed to dispatch reminder for appointment #{}: {}", appt.getId(), e.getMessage(), e);
                    }
                }
            }
        }

        return sentCount;
    }

    private int calculateLeadMinutes(Integer val, String unit) {
        int v = val != null ? val : 24;
        String u = unit != null ? unit.toUpperCase() : "HOURS";
        return switch (u) {
            case "MINUTES" -> v;
            case "HOURS"   -> v * 60;
            case "DAYS"    -> v * 24 * 60;
            case "WEEKS"   -> v * 7 * 24 * 60;
            default        -> v * 60;
        };
    }

    private void dispatchReminder(ReminderTemplate template, Appointment appt, Customer customer) {
        Map<String, String> placeholders = new HashMap<>();
        placeholders.put("{customer_name}", customer.getFirstName() + " " + customer.getLastName());
        placeholders.put("{appointment_date}", appt.getApptDate().format(DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy")));
        placeholders.put("{appointment_time}", appt.getStartTime().format(DateTimeFormatter.ofPattern("h:mm a")));
        placeholders.put("{location_name}", appt.getLocation() != null ? appt.getLocation().getName() : "Our Practice Location");
        
        String staffName = "";
        if (appt.getStaffResource() != null) {
            staffName = appt.getStaffResource().getFirstName() + " " + appt.getStaffResource().getLastName();
        } else if (appt.getStaff() != null) {
            staffName = appt.getStaff().getFirstName() + " " + appt.getStaff().getLastName();
        } else if (appt.getResource() != null) {
            staffName = appt.getResource().getName();
        }
        placeholders.put("{staff_name}", staffName);

        String subject = replacePlaceholders(
                template.getSubject() != null ? template.getSubject() : "Appointment Reminder",
                placeholders
        );
        String body = replacePlaceholders(template.getBody(), placeholders);

        if ("EMAIL".equalsIgnoreCase(template.getChannel())) {
            emailService.sendWithResend(
                    null, // uses default or system Resend key
                    null,
                    "Your Own CRM Reminders",
                    customer.getEmail(),
                    customer.getFirstName() + " " + customer.getLastName(),
                    subject,
                    formatHtmlEmail(customer.getFirstName(), subject, body)
            );
        }
    }

    private String replacePlaceholders(String text, Map<String, String> map) {
        if (text == null) return "";
        String res = text;
        for (Map.Entry<String, String> entry : map.entrySet()) {
            res = res.replace(entry.getKey(), entry.getValue());
        }
        return res;
    }

    private String formatHtmlEmail(String name, String subject, String body) {
        return """
            <div style="font-family:Arial,sans-serif;max-width:550px;margin:0 auto;color:#2a2a2a;border:1px solid #e2e8f0;border-radius:10px;overflow:hidden;">
              <div style="background:#1a4a3a;padding:20px 24px;color:#ffffff;">
                <h2 style="margin:0;font-size:20px;">%s</h2>
              </div>
              <div style="padding:24px;background:#ffffff;line-height:1.6;">
                <div style="white-space:pre-line;font-size:15px;color:#334155;">%s</div>
              </div>
              <div style="background:#f8fafc;padding:14px 24px;font-size:12px;color:#64748b;text-align:center;border-top:1px solid #e2e8f0;">
                Sent automatically by Your Own CRM Reminder System
              </div>
            </div>
            """.formatted(subject, body);
    }
}
