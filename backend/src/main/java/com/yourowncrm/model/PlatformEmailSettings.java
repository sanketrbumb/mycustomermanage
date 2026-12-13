package com.yourowncrm.model;

import jakarta.persistence.*;

@Entity
@Table(name = "platform_email_settings")
public class PlatformEmailSettings {
    @Id
    private Integer id;

    @Column(nullable = false, length = 30)
    private String provider = "RESEND";

    @Column(name = "api_key_ciphertext", columnDefinition = "BYTEA")
    private byte[] apiKeyCiphertext;

    @Column(name = "kms_key_name", length = 512)
    private String kmsKeyName;

    @Column(name = "from_address", length = 255)
    private String fromAddress;

    @Column(name = "from_name", length = 120)
    private String fromName;

    @Column(nullable = false)
    private boolean active;

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }
    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }
    public byte[] getApiKeyCiphertext() { return apiKeyCiphertext; }
    public void setApiKeyCiphertext(byte[] apiKeyCiphertext) { this.apiKeyCiphertext = apiKeyCiphertext; }
    public String getKmsKeyName() { return kmsKeyName; }
    public void setKmsKeyName(String kmsKeyName) { this.kmsKeyName = kmsKeyName; }
    public String getFromAddress() { return fromAddress; }
    public void setFromAddress(String fromAddress) { this.fromAddress = fromAddress; }
    public String getFromName() { return fromName; }
    public void setFromName(String fromName) { this.fromName = fromName; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
}
