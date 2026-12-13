package com.yourowncrm.model;

import jakarta.persistence.*;
import java.util.UUID;

@Entity
@Table(name = "reminder_templates", uniqueConstraints = {
    @UniqueConstraint(columnNames = {"tenant_id", "channel", "language_code", "name"})
})
public class ReminderTemplate extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(nullable = false, length = 10)
    private String channel; // 'EMAIL' or 'SMS'

    @Column(name = "language_code", nullable = false, length = 10)
    private String languageCode = "en"; // 'en', 'es', etc.

    @Column(length = 200)
    private String subject;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String body;

    @Column(name = "timing_value")
    private Integer timingValue = 24;

    @Column(name = "timing_unit", length = 10)
    private String timingUnit = "HOURS"; // 'HOURS', 'DAYS', 'WEEKS'

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "visit_status_id")
    private Long visitStatusId;

    public ReminderTemplate() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public UUID getTenantId() { return tenantId; }
    public void setTenantId(UUID tenantId) { this.tenantId = tenantId; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getChannel() { return channel; }
    public void setChannel(String channel) { this.channel = channel; }

    public String getLanguageCode() { return languageCode; }
    public void setLanguageCode(String languageCode) { this.languageCode = languageCode; }

    public String getSubject() { return subject; }
    public void setSubject(String subject) { this.subject = subject; }

    public String getBody() { return body; }
    public void setBody(String body) { this.body = body; }

    public Integer getTimingValue() { return timingValue; }
    public void setTimingValue(Integer timingValue) { this.timingValue = timingValue; }

    public String getTimingUnit() { return timingUnit; }
    public void setTimingUnit(String timingUnit) { this.timingUnit = timingUnit; }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }

    public Long getVisitStatusId() { return visitStatusId; }
    public void setVisitStatusId(Long visitStatusId) { this.visitStatusId = visitStatusId; }
}
