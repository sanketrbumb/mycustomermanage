package com.yourowncrm.model;

import jakarta.persistence.*;

@Entity
@Table(name = "platform_stripe_settings")
public class PlatformStripeSettings {
    @Id private Integer id;
    @Column(name = "secret_key_ciphertext", columnDefinition = "BYTEA") private byte[] secretKeyCiphertext;
    @Column(name = "connect_webhook_secret_ciphertext", columnDefinition = "BYTEA") private byte[] connectWebhookSecretCiphertext;
    @Column(name = "kms_key_name", length = 512) private String kmsKeyName;
    @Column(name = "publishable_key", length = 255) private String publishableKey;
    @Column(nullable = false) private boolean active;

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }
    public byte[] getSecretKeyCiphertext() { return secretKeyCiphertext; }
    public void setSecretKeyCiphertext(byte[] value) { this.secretKeyCiphertext = value; }
    public byte[] getConnectWebhookSecretCiphertext() { return connectWebhookSecretCiphertext; }
    public void setConnectWebhookSecretCiphertext(byte[] value) { this.connectWebhookSecretCiphertext = value; }
    public String getKmsKeyName() { return kmsKeyName; }
    public void setKmsKeyName(String value) { this.kmsKeyName = value; }
    public String getPublishableKey() { return publishableKey; }
    public void setPublishableKey(String value) { this.publishableKey = value; }
    public boolean isActive() { return active; }
    public void setActive(boolean value) { this.active = value; }
}
