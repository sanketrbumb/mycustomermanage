package com.yourowncrm.service.impl;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;

/**
 * Shared encryption helper for sensitive platform and tenant credentials.
 * Uses Google Cloud KMS outside dev/local profiles and AES-256-GCM locally.
 */
@Service
public class CredentialEncryptionService {

    public static final String LOCAL_AES_MARKER = "LOCAL_AES_GCM";
    public static final String LOCAL_PLAINTEXT_MARKER = "LOCAL_PLAINTEXT";

    public record EncryptedPayload(byte[] ciphertext, String keyName) {}

    private final GoogleCloudKmsService kms;
    private final Environment environment;
    private final String kmsKeyName;
    private final String localEncryptionKey;

    public CredentialEncryptionService(
            GoogleCloudKmsService kms,
            Environment environment,
            @Value("${app.security.kms-key-name:}") String kmsKeyName,
            @Value("${app.security.local-encryption-key:}") String localEncryptionKey) {
        this.kms = kms;
        this.environment = environment;
        this.kmsKeyName = kmsKeyName;
        this.localEncryptionKey = localEncryptionKey;
    }

    public EncryptedPayload encrypt(String plaintext) {
        if (plaintext == null) {
            throw new IllegalArgumentException("Plaintext value is required for encryption");
        }
        if (isLocalProfile()) {
            return new EncryptedPayload(localEncrypt(plaintext), LOCAL_AES_MARKER);
        }
        if (kmsKeyName == null || kmsKeyName.isBlank()) {
            throw new IllegalStateException("app.security.kms-key-name must be configured for encrypted storage.");
        }
        return new EncryptedPayload(kms.encrypt(kmsKeyName, plaintext), kmsKeyName);
    }

    public String decrypt(byte[] ciphertext, String keyName) {
        if (ciphertext == null || ciphertext.length == 0) {
            throw new IllegalStateException("Encrypted payload is missing.");
        }
        if (isLocalProfile()) {
            if (LOCAL_AES_MARKER.equals(keyName)) {
                return localDecrypt(ciphertext);
            }
            if (keyName == null || keyName.isBlank() || LOCAL_PLAINTEXT_MARKER.equals(keyName)) {
                return new String(ciphertext, StandardCharsets.UTF_8);
            }
        }
        return kms.decrypt(keyName, ciphertext);
    }

    public String sha256Hex(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((value == null ? "" : value).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new IllegalStateException("Unable to compute SHA-256 hash", e);
        }
    }

    private boolean isLocalProfile() {
        return environment.acceptsProfiles(Profiles.of("dev", "local"));
    }

    private byte[] localEncrypt(String value) {
        try {
            byte[] iv = new byte[12];
            new SecureRandom().nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, localKey(), new GCMParameterSpec(128, iv));
            byte[] encrypted = c.doFinal(value.getBytes(StandardCharsets.UTF_8));
            return ByteBuffer.allocate(iv.length + encrypted.length).put(iv).put(encrypted).array();
        } catch (Exception e) {
            throw new IllegalStateException("Unable to encrypt payload locally", e);
        }
    }

    private String localDecrypt(byte[] value) {
        try {
            ByteBuffer b = ByteBuffer.wrap(value);
            byte[] iv = new byte[12];
            b.get(iv);
            byte[] encrypted = new byte[b.remaining()];
            b.get(encrypted);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, localKey(), new GCMParameterSpec(128, iv));
            return new String(c.doFinal(encrypted), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("Unable to decrypt payload locally", e);
        }
    }

    private SecretKeySpec localKey() throws Exception {
        String seed = localEncryptionKey == null || localEncryptionKey.isBlank()
                ? "dev-only-change-this-tenant-stripe-key"
                : localEncryptionKey;
        return new SecretKeySpec(
                MessageDigest.getInstance("SHA-256").digest(seed.getBytes(StandardCharsets.UTF_8)),
                "AES");
    }
}
