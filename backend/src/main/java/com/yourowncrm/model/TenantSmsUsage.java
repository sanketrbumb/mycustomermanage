package com.yourowncrm.model;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "tenant_sms_usage", uniqueConstraints = @UniqueConstraint(name = "uq_tenant_sms_usage_month", columnNames = {"tenant_id", "usage_month"}))
public class TenantSmsUsage {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "tenant_id", nullable = false) private UUID tenantId;
    @Column(name = "usage_month", nullable = false) private LocalDate usageMonth;
    @Column(name = "segments_used", nullable = false) private int segmentsUsed;
    public Long getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public void setTenantId(UUID tenantId) { this.tenantId = tenantId; }
    public LocalDate getUsageMonth() { return usageMonth; }
    public void setUsageMonth(LocalDate usageMonth) { this.usageMonth = usageMonth; }
    public int getSegmentsUsed() { return segmentsUsed; }
    public void setSegmentsUsed(int segmentsUsed) { this.segmentsUsed = segmentsUsed; }
}
