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
    @Column(name = "api_key_ciphertext", columnDefinition = "BYTEA")
    private byte[] apiKeyCiphertext;
    @Column(name = "kms_key_name", length = 512)
    private String kmsKeyName;
    @Column(name = "monthly_sms_limit", nullable = false)
    private int monthlySmsLimit = 500;
    public UUID getTenantId() { return tenantId; }
    public void setTenantId(UUID tenantId) { this.tenantId = tenantId; }
    public boolean isSmsEnabled() { return smsEnabled; }
    public void setSmsEnabled(boolean smsEnabled) { this.smsEnabled = smsEnabled; }
    public String getSenderNumber() { return senderNumber; }
    public void setSenderNumber(String senderNumber) { this.senderNumber = senderNumber; }
    public byte[] getApiKeyCiphertext() { return apiKeyCiphertext; }
    public void setApiKeyCiphertext(byte[] value) { this.apiKeyCiphertext = value; }
    public String getKmsKeyName() { return kmsKeyName; }
    public void setKmsKeyName(String value) { this.kmsKeyName = value; }
    public int getMonthlySmsLimit() { return monthlySmsLimit; }
    public void setMonthlySmsLimit(int monthlySmsLimit) { this.monthlySmsLimit = monthlySmsLimit; }
}
