package com.yourowncrm.service.impl;

import com.stripe.exception.StripeException;
import com.stripe.model.Account;
import com.stripe.net.RequestOptions;
import com.yourowncrm.exception.BusinessException;
import com.yourowncrm.model.Tenant;
import com.yourowncrm.model.TenantStripeSettings;
import com.yourowncrm.repository.TenantRepository;
import com.yourowncrm.repository.TenantStripeSettingsRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Service
public class TenantStripeSettingsService {
    private static final Logger log = LoggerFactory.getLogger(TenantStripeSettingsService.class);
    private static final String LOCAL_MARKER = "LOCAL_AES_GCM";
    private final TenantStripeSettingsRepository settingsRepo;
    private final TenantRepository tenantRepo;
    private final GoogleCloudKmsService kms;
    private final AuditLogService auditLog;
    private final Environment environment;
    private final String kmsKeyName;
    private final String localEncryptionKey;

    public record Credentials(String secretKey, String publishableKey, String webhookSecret) { }

    public TenantStripeSettingsService(TenantStripeSettingsRepository settingsRepo, TenantRepository tenantRepo,
            GoogleCloudKmsService kms, AuditLogService auditLog, Environment environment,
            @Value("${app.security.kms-key-name:}") String kmsKeyName,
            @Value("${app.security.local-encryption-key:}") String localEncryptionKey) {
        this.settingsRepo = settingsRepo; this.tenantRepo = tenantRepo; this.kms = kms; this.auditLog = auditLog;
        this.environment = environment; this.kmsKeyName = kmsKeyName; this.localEncryptionKey = localEncryptionKey;
    }

    @Transactional(readOnly = true)
    public Map<String,Object> status(UUID tenantId) {
        tenantRepo.findById(tenantId).orElseThrow(() -> new BusinessException("Tenant was not found."));
        TenantStripeSettings row = settingsRepo.findById(tenantId).orElse(null);
        boolean configured = row != null && row.getSecretKeyCiphertext() != null && row.getPublishableKey() != null;
        boolean enabled = row != null && row.isStripeEnabled();
        Map<String,Object> out = new LinkedHashMap<>();
        out.put("tenantId", tenantId.toString());
        out.put("enabled", enabled);
        out.put("configured", configured);
        out.put("authenticated", configured && row.isAuthenticated());
        out.put("accountId", row == null ? null : row.getStripeAccountId());
        out.put("keyMode", row == null ? null : row.getKeyMode());
        out.put("secretKeyLast4", row == null ? null : row.getSecretKeyLast4());
        out.put("lastAuthenticatedAt", row == null ? null : row.getLastAuthenticatedAt());
        out.put("webhookConfigured", row != null && row.getWebhookSecretCiphertext() != null);
        return out;
    }

    @Transactional
    public Map<String,Object> saveAndAuthenticate(UUID tenantId, Long userId, String publishableKey, String secretKey, String webhookSecret) {
        Tenant tenant = tenantRepo.findById(tenantId).orElseThrow(() -> new BusinessException("Tenant was not found."));
        String pk = clean(publishableKey), sk = clean(secretKey), wh = clean(webhookSecret);
        if (pk == null || sk == null || wh == null) throw new BusinessException("Enter the publishable key, secret key, and webhook signing secret.");
        boolean test = sk.startsWith("sk_test_") && pk.startsWith("pk_test_");
        boolean live = sk.startsWith("sk_live_") && pk.startsWith("pk_live_");
        if (!test && !live) throw new BusinessException("Publishable and secret keys must both be valid Stripe test keys or both be live keys.");
        if (!wh.startsWith("whsec_")) throw new BusinessException("Webhook signing secret must start with whsec_.");
        if (sk.length() < 20 || pk.length() < 20) throw new BusinessException("The Stripe API keys appear incomplete.");

        final Account account;
        try {
            RequestOptions options = RequestOptions.builder().setApiKey(sk).build();
            account = Account.retrieve(options); // verifies that the business key authenticates with Stripe
        } catch (StripeException | RuntimeException ex) {
            log.warn("Stripe credential authentication failed for tenant {} ({} mode)", tenantId, test ? "test" : "live");
            throw new BusinessException("Stripe authentication failed. Check the API keys and make sure they belong to the same Stripe account.");
        }

        TenantStripeSettings row = settingsRepo.findById(tenantId).orElseGet(TenantStripeSettings::new);
        row.setTenantId(tenantId);
        row.setSecretKeyCiphertext(encrypt(sk));
        row.setWebhookSecretCiphertext(encrypt(wh));
        row.setEncryptionKeyName(encryptionMarker());
        row.setPublishableKey(pk);
        row.setStripeAccountId(account.getId());
        row.setKeyMode(test ? "TEST" : "LIVE");
        row.setSecretKeyLast4(sk.substring(sk.length() - 4));
        row.setAuthenticated(true);
        row.setLastAuthenticatedAt(Instant.now());
        settingsRepo.save(row);
        tenant.setStripeAccountId(account.getId());
        tenantRepo.save(tenant);
        log.info("Stripe credentials saved and authenticated for tenant {} account {} mode {}", tenantId, account.getId(), row.getKeyMode());
        auditLog.record(tenantId, "STRIPE_CREDENTIALS_AUTHENTICATED", "STRIPE_CREDENTIALS", null, userId, null, Map.of("mode", row.getKeyMode(), "stripeAccountId", account.getId()));
        return status(tenantId);
    }

    @Transactional
    public Map<String,Object> setEnabled(UUID tenantId, Long userId, boolean enabled) {
        Tenant tenant = tenantRepo.findById(tenantId).orElseThrow(() -> new BusinessException("Tenant was not found."));
        TenantStripeSettings row = settingsRepo.findById(tenantId).orElse(null);
        if (row == null) {
            row = new TenantStripeSettings();
            row.setTenantId(tenantId);
            row.setAuthenticated(false);
        }
        row.setStripeEnabled(enabled);
        settingsRepo.save(row);

        tenant.setStripeEnabled(enabled);
        tenantRepo.save(tenant);
        auditLog.record(tenantId, enabled ? "STRIPE_PAYMENTS_ENABLED" : "STRIPE_PAYMENTS_DISABLED", "STRIPE_CREDENTIALS", null, userId, null, Map.of("enabled", enabled));
        log.info("Stripe payments {} for tenant {}", enabled ? "enabled" : "disabled", tenantId);
        return status(tenantId);
    }

    @Transactional(readOnly = true)
    public Credentials credentials(UUID tenantId) {
        TenantStripeSettings row = settingsRepo.findById(tenantId).orElseThrow(() -> new BusinessException("Stripe credentials have not been configured for this business."));
        if (row.getSecretKeyCiphertext() == null || row.getPublishableKey() == null) {
            throw new BusinessException("Stripe credentials have not been configured for this business.");
        }
        if (!row.isAuthenticated()) throw new BusinessException("Stripe credentials have not been authenticated.");
        return new Credentials(decrypt(row.getSecretKeyCiphertext(), row.getEncryptionKeyName()), row.getPublishableKey(),
                decrypt(row.getWebhookSecretCiphertext(), row.getEncryptionKeyName()));
    }

    private byte[] encrypt(String value) {
        if (environment.acceptsProfiles(Profiles.of("dev", "local"))) return localEncrypt(value);
        if (kmsKeyName == null || kmsKeyName.isBlank()) throw new IllegalStateException("app.security.kms-key-name must be configured for encrypted Stripe credentials.");
        return kms.encrypt(kmsKeyName, value);
    }
    private String decrypt(byte[] value, String keyName) {
        if (value == null || value.length == 0) throw new IllegalStateException("Stripe credential ciphertext is missing.");
        if (LOCAL_MARKER.equals(keyName) && environment.acceptsProfiles(Profiles.of("dev", "local"))) return localDecrypt(value);
        return kms.decrypt(keyName, value);
    }
    private String encryptionMarker() { return environment.acceptsProfiles(Profiles.of("dev", "local")) ? LOCAL_MARKER : kmsKeyName; }
    private byte[] localEncrypt(String value) {
        try { byte[] iv = new byte[12]; new SecureRandom().nextBytes(iv); Cipher c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, localKey(), new GCMParameterSpec(128, iv)); byte[] encrypted = c.doFinal(value.getBytes(StandardCharsets.UTF_8)); return ByteBuffer.allocate(iv.length + encrypted.length).put(iv).put(encrypted).array(); }
        catch (Exception e) { throw new IllegalStateException("Unable to encrypt tenant Stripe credentials", e); }
    }
    private String localDecrypt(byte[] value) {
        try { ByteBuffer b = ByteBuffer.wrap(value); byte[] iv = new byte[12]; b.get(iv); byte[] encrypted = new byte[b.remaining()]; b.get(encrypted); Cipher c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE, localKey(), new GCMParameterSpec(128, iv)); return new String(c.doFinal(encrypted), StandardCharsets.UTF_8); }
        catch (Exception e) { throw new IllegalStateException("Unable to decrypt tenant Stripe credentials", e); }
    }
    private SecretKeySpec localKey() throws Exception {
        String seed = localEncryptionKey == null || localEncryptionKey.isBlank() ? "dev-only-change-this-tenant-stripe-key" : localEncryptionKey;
        return new SecretKeySpec(MessageDigest.getInstance("SHA-256").digest(seed.getBytes(StandardCharsets.UTF_8)), "AES");
    }
    private String clean(String s) { return s == null ? null : s.trim(); }
}
