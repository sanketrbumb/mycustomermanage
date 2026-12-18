package com.yourowncrm.model;

import jakarta.persistence.*;
import java.util.UUID;

@Entity
@Table(name = "tenant_sms_settings")
public class TenantSmsSetting {
    @Id
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "sms_enabled", nullable = false)
    private boolean smsEnabled;
    @Column(name = "sender_number", length = 25)
    private String senderNumber;
    @Column(name = "monthly_sms_limit", nullable = false)
    private int monthlySmsLimit = 500;
    public UUID getTenantId() { return tenantId; }
    public void setTenantId(UUID tenantId) { this.tenantId = tenantId; }
    public boolean isSmsEnabled() { return smsEnabled; }
    public void setSmsEnabled(boolean smsEnabled) { this.smsEnabled = smsEnabled; }
    public String getSenderNumber() { return senderNumber; }
    public void setSenderNumber(String senderNumber) { this.senderNumber = senderNumber; }
    public int getMonthlySmsLimit() { return monthlySmsLimit; }
    public void setMonthlySmsLimit(int monthlySmsLimit) { this.monthlySmsLimit = monthlySmsLimit; }
}
