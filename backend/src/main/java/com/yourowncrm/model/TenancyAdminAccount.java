package com.yourowncrm.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "tenancy_admin_accounts")
public class TenancyAdminAccount {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "username_hash", nullable = false, unique = true, length = 64)
    private String usernameHash;

    @Column(name = "username_ciphertext", nullable = false, columnDefinition = "BYTEA")
    private byte[] usernameCiphertext;

    @Column(name = "kms_key_name", length = 512)
    private String kmsKeyName;

    @Column(name = "password_hash", nullable = false, length = 255)
    private String passwordHash;

    @Column(name = "must_reset_password", nullable = false)
    private boolean mustResetPassword = true;

    @Column(name = "password_updated_at")
    private Instant passwordUpdatedAt;

    @Column(name = "fail_count", nullable = false)
    private short failCount = 0;

    @Column(nullable = false)
    private boolean locked = false;

    @Column(name = "last_login_at")
    private Instant lastLoginAt;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", insertable = false, updatable = false)
    private Instant updatedAt;

    public Long getId() { return id; }
    public String getUsernameHash() { return usernameHash; }
    public void setUsernameHash(String v) { this.usernameHash = v; }
    public byte[] getUsernameCiphertext() { return usernameCiphertext; }
    public void setUsernameCiphertext(byte[] v) { this.usernameCiphertext = v; }
    public String getKmsKeyName() { return kmsKeyName; }
    public void setKmsKeyName(String v) { this.kmsKeyName = v; }
    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String v) { this.passwordHash = v; }
    public boolean isMustResetPassword() { return mustResetPassword; }
    public void setMustResetPassword(boolean v) { this.mustResetPassword = v; }
    public Instant getPasswordUpdatedAt() { return passwordUpdatedAt; }
    public void setPasswordUpdatedAt(Instant v) { this.passwordUpdatedAt = v; }
    public short getFailCount() { return failCount; }
    public void setFailCount(short v) { this.failCount = v; }
    public boolean isLocked() { return locked; }
    public void setLocked(boolean v) { this.locked = v; }
    public Instant getLastLoginAt() { return lastLoginAt; }
    public void setLastLoginAt(Instant v) { this.lastLoginAt = v; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
