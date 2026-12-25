package com.yourowncrm.model;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "tenancy_admin_sessions")
public class TenancyAdminSession {

    @Id
    @Column(name = "token_id", nullable = false)
    private UUID tokenId;

    @Column(name = "admin_id", nullable = false)
    private Long adminId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "last_activity_at", nullable = false)
    private Instant lastActivityAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    public UUID getTokenId() { return tokenId; }
    public void setTokenId(UUID v) { this.tokenId = v; }
    public Long getAdminId() { return adminId; }
    public void setAdminId(Long v) { this.adminId = v; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant v) { this.createdAt = v; }
    public Instant getLastActivityAt() { return lastActivityAt; }
    public void setLastActivityAt(Instant v) { this.lastActivityAt = v; }
    public Instant getExpiresAt() { return expiresAt; }
    public void setExpiresAt(Instant v) { this.expiresAt = v; }
}
