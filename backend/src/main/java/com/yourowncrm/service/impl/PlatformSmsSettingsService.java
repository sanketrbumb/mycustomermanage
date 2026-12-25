package com.yourowncrm.service.impl;

import com.yourowncrm.model.PlatformSmsSettings;
import com.yourowncrm.repository.PlatformSmsSettingsRepository;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;

@Service
public class PlatformSmsSettingsService {
    public record SmsConfiguration(String apiKey, String fromNumber) { }
    private final PlatformSmsSettingsRepository repository;
    private final GoogleCloudKmsService kms;
    private final Environment environment;

    public PlatformSmsSettingsService(PlatformSmsSettingsRepository repository, GoogleCloudKmsService kms, Environment environment) {
        this.repository = repository;
        this.kms = kms;
        this.environment = environment;
    }

    @Transactional(readOnly = true)
    public SmsConfiguration getActiveConfiguration() {
        PlatformSmsSettings row = repository.findById(1).orElse(null);
        if (row == null || !row.isActive()) return null;
        if (!"TELNYX".equalsIgnoreCase(row.getProvider()))
            throw new IllegalStateException("Only the Telnyx SMS provider is currently supported");
        byte[] ciphertext = row.getApiKeyCiphertext();
        if (ciphertext == null || ciphertext.length == 0 || row.getFromNumber() == null || row.getFromNumber().isBlank())
            throw new IllegalStateException("Platform Telnyx API key and sender number must both be configured");
        String key;
        boolean local = environment.acceptsProfiles(Profiles.of("dev", "local"));
        if (local && (row.getKmsKeyName() == null || row.getKmsKeyName().isBlank()
                || "LOCAL_PLAINTEXT".equals(row.getKmsKeyName()))) {
            key = new String(ciphertext, StandardCharsets.UTF_8);
        } else {
            key = kms.decrypt(row.getKmsKeyName(), ciphertext);
        }
        if (key == null || key.isBlank()) throw new IllegalStateException("Platform Telnyx API key is empty");
        return new SmsConfiguration(key, row.getFromNumber().trim());
    }
}
