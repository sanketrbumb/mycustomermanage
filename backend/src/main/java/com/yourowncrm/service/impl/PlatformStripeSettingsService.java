package com.yourowncrm.service.impl;

import com.yourowncrm.model.PlatformStripeSettings;
import com.yourowncrm.repository.PlatformStripeSettingsRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;

@Service
public class PlatformStripeSettingsService {
    public record StripeConfiguration(String secretKey, String publishableKey, String connectWebhookSecret) { }
    private final PlatformStripeSettingsRepository repository;
    private final GoogleCloudKmsService kms;
    private final Environment environment;
    @Value("${app.payment.stripe.secret-key:}") private String environmentSecretKey;
    @Value("${app.payment.stripe.publishable-key:}") private String environmentPublishableKey;
    @Value("${app.payment.stripe.connect-webhook-secret:}") private String environmentConnectWebhookSecret;

    public PlatformStripeSettingsService(PlatformStripeSettingsRepository repository, GoogleCloudKmsService kms, Environment environment) {
        this.repository = repository; this.kms = kms; this.environment = environment;
    }

    @Transactional(readOnly = true)
    public StripeConfiguration getConfiguration() {
        PlatformStripeSettings row = repository.findById(1).orElse(null);
        if (row != null && row.isActive()) {
            String secret = decrypt(row.getSecretKeyCiphertext(), row.getKmsKeyName(), "Stripe secret key");
            String webhook = decryptOptional(row.getConnectWebhookSecretCiphertext(), row.getKmsKeyName(), "Stripe Connect webhook secret");
            if (row.getPublishableKey() == null || row.getPublishableKey().isBlank())
                throw new IllegalStateException("Stripe publishable key is missing from platform_stripe_settings");
            return new StripeConfiguration(secret, row.getPublishableKey(), webhook);
        }
        // Backward-compatible fallback for deployments not yet migrated to DB-backed settings.
        if (environmentSecretKey != null && !environmentSecretKey.isBlank())
            return new StripeConfiguration(environmentSecretKey, environmentPublishableKey, environmentConnectWebhookSecret);
        return null;
    }

    private String decryptOptional(byte[] ciphertext, String keyName, String label) {
        if (ciphertext == null || ciphertext.length == 0) return null;
        return decrypt(ciphertext, keyName, label);
    }

    private String decrypt(byte[] ciphertext, String keyName, String label) {
        if (ciphertext == null || ciphertext.length == 0) throw new IllegalStateException(label + " is not configured in platform_stripe_settings");
        boolean local = environment.acceptsProfiles(Profiles.of("dev", "local"));
        if (local && (keyName == null || keyName.isBlank() || "LOCAL_PLAINTEXT".equals(keyName))) {
            String value = new String(ciphertext, StandardCharsets.UTF_8);
            if (!value.isBlank()) return value;
        }
        String value = kms.decrypt(keyName, ciphertext);
        if (value == null || value.isBlank()) throw new IllegalStateException(label + " decrypted to an empty value");
        return value;
    }
}
