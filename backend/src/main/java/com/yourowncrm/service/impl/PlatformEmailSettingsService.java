package com.yourowncrm.service.impl;

import com.yourowncrm.model.PlatformEmailSettings;
import com.yourowncrm.repository.PlatformEmailSettingsRepository;
import org.springframework.stereotype.Service;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

import java.nio.charset.StandardCharsets;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PlatformEmailSettingsService {
    public record EmailConfiguration(String provider, String apiKey, String fromAddress, String fromName) { }
    private final PlatformEmailSettingsRepository repository;
    private final GoogleCloudKmsService kms;
    private final Environment environment;

    public PlatformEmailSettingsService(PlatformEmailSettingsRepository repository, GoogleCloudKmsService kms, Environment environment) {
        this.repository = repository;
        this.kms = kms;
        this.environment = environment;
    }

    @Transactional(readOnly = true)
    public EmailConfiguration getActiveConfiguration() {
        PlatformEmailSettings settings = repository.findById(1).orElse(null);
        if (settings == null || !settings.isActive()) return null;
        if (!"RESEND".equalsIgnoreCase(settings.getProvider()))
            throw new IllegalStateException("Only the central Resend provider is currently supported");
        byte[] storedKey = settings.getApiKeyCiphertext();
        if (storedKey == null || storedKey.length == 0)
            throw new IllegalStateException("Central Resend API key is not configured");

        // Local-only convenience: in dev/local profiles the DB BYTEA field may contain
        // the UTF-8 API key directly. Never enable this path in production.
        boolean localProfile = environment.acceptsProfiles(Profiles.of("dev", "local"));
        String key;
        if (localProfile && (settings.getKmsKeyName() == null
                || settings.getKmsKeyName().isBlank()
                || "LOCAL_PLAINTEXT".equals(settings.getKmsKeyName()))) {
            key = new String(storedKey, StandardCharsets.UTF_8);
        } else {
            key = kms.decrypt(settings.getKmsKeyName(), storedKey);
        }
        if (key.isBlank()) throw new IllegalStateException("Central Resend API key is empty");
        if (settings.getFromAddress() == null || settings.getFromAddress().isBlank())
            throw new IllegalStateException("Central verified sender address is not configured");
        return new EmailConfiguration("RESEND", key, settings.getFromAddress(),
                settings.getFromName() == null || settings.getFromName().isBlank() ? "Your Own CRM" : settings.getFromName());
    }
}
