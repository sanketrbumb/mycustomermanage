package com.yourowncrm.model;

import jakarta.persistence.*;

@Entity
@Table(name = "platform_sms_settings")
public class PlatformSmsSettings {
    @Id
    private Integer id;
    @Column(name = "provider", nullable = false, length = 30)
    private String provider = "TELNYX";
    @Column(name = "api_key_ciphertext", columnDefinition = "BYTEA")
    private byte[] apiKeyCiphertext;
    @Column(name = "kms_key_name", length = 512)
    private String kmsKeyName;
    @Column(name = "from_number", length = 25)
    private String fromNumber;
    @Column(nullable = false)
    private boolean active;
    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }
    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }
    public byte[] getApiKeyCiphertext() { return apiKeyCiphertext; }
    public void setApiKeyCiphertext(byte[] value) { this.apiKeyCiphertext = value; }
    public String getKmsKeyName() { return kmsKeyName; }
    public void setKmsKeyName(String value) { this.kmsKeyName = value; }
    public String getFromNumber() { return fromNumber; }
    public void setFromNumber(String value) { this.fromNumber = value; }
    public boolean isActive() { return active; }
    public void setActive(boolean value) { this.active = value; }
}
