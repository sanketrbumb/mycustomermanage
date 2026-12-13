package com.yourowncrm.service.impl;

import com.google.cloud.kms.v1.DecryptRequest;
import com.google.cloud.kms.v1.EncryptRequest;
import com.google.cloud.kms.v1.KeyManagementServiceClient;
import com.google.protobuf.ByteString;
import org.springframework.stereotype.Service;

@Service
public class GoogleCloudKmsService {
    public byte[] encrypt(String keyName, String plaintext) {
        if (keyName == null || keyName.isBlank()) throw new IllegalStateException("Google Cloud KMS key name is not configured");
        try (KeyManagementServiceClient client = KeyManagementServiceClient.create()) {
            return client.encrypt(EncryptRequest.newBuilder()
                    .setName(keyName)
                    .setPlaintext(ByteString.copyFromUtf8(plaintext))
                    .build()).getCiphertext().toByteArray();
        } catch (Exception ex) {
            throw new IllegalStateException("Unable to encrypt the credential with Google Cloud KMS", ex);
        }
    }

    public String decrypt(String keyName, byte[] ciphertext) {
        if (keyName == null || keyName.isBlank() || ciphertext == null || ciphertext.length == 0)
            throw new IllegalStateException("Central Resend credentials are not fully configured");
        try (KeyManagementServiceClient client = KeyManagementServiceClient.create()) {
            return client.decrypt(DecryptRequest.newBuilder()
                    .setName(keyName)
                    .setCiphertext(ByteString.copyFrom(ciphertext))
                    .build()).getPlaintext().toStringUtf8();
        } catch (Exception ex) {
            throw new IllegalStateException("Unable to decrypt the credential with Google Cloud KMS", ex);
        }
    }
}
