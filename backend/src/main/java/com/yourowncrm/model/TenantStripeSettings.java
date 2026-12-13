package com.yourowncrm.model;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "tenant_stripe_settings")
public class TenantStripeSettings {
    @Id
    @Column(name = "tenant_id")
    private UUID tenantId;
    @Column(name = "secret_key_ciphertext", columnDefinition = "BYTEA")
    private byte[] secretKeyCiphertext;
    @Column(name = "webhook_secret_ciphertext", columnDefinition = "BYTEA")
    private byte[] webhookSecretCiphertext;
    @Column(name = "encryption_key_name", length = 512)
    private String encryptionKeyName;
    @Column(name = "publishable_key", length = 255)
    private String publishableKey;
    @Column(name = "stripe_account_id", length = 100)
    private String stripeAccountId;
    @Column(name = "key_mode", length = 10)
    private String keyMode;
    @Column(name = "secret_key_last4", length = 4)
    private String secretKeyLast4;
    @Column(name = "authenticated", nullable = false)
    private boolean authenticated;
    @Column(name = "stripe_enabled", nullable = false)
    private boolean stripeEnabled = false;
    @Column(name = "last_authenticated_at")
    private Instant lastAuthenticatedAt;
    @Column(name = "updated_at", insertable = false, updatable = false)
    private Instant updatedAt;

    public UUID getTenantId() { return tenantId; }
    public void setTenantId(UUID v) { tenantId = v; }
    public byte[] getSecretKeyCiphertext() { return secretKeyCiphertext; }
    public void setSecretKeyCiphertext(byte[] v) { secretKeyCiphertext = v; }
    public byte[] getWebhookSecretCiphertext() { return webhookSecretCiphertext; }
    public void setWebhookSecretCiphertext(byte[] v) { webhookSecretCiphertext = v; }
    public String getEncryptionKeyName() { return encryptionKeyName; }
    public void setEncryptionKeyName(String v) { encryptionKeyName = v; }
    public String getPublishableKey() { return publishableKey; }
    public void setPublishableKey(String v) { publishableKey = v; }
    public String getStripeAccountId() { return stripeAccountId; }
    public void setStripeAccountId(String v) { stripeAccountId = v; }
    public String getKeyMode() { return keyMode; }
    public void setKeyMode(String v) { keyMode = v; }
    public String getSecretKeyLast4() { return secretKeyLast4; }
    public void setSecretKeyLast4(String v) { secretKeyLast4 = v; }
    public boolean isAuthenticated() { return authenticated; }
    public void setAuthenticated(boolean v) { authenticated = v; }
    public boolean isStripeEnabled() { return stripeEnabled; }
    public void setStripeEnabled(boolean v) { stripeEnabled = v; }
    public Instant getLastAuthenticatedAt() { return lastAuthenticatedAt; }
    public void setLastAuthenticatedAt(Instant v) { lastAuthenticatedAt = v; }
    public Instant getUpdatedAt() { return updatedAt; }
}
