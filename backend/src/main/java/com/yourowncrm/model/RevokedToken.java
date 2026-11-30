package com.yourowncrm.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "revoked_tokens")
public class RevokedToken {
    @Id
    private UUID id;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "revoked_at", nullable = false)
    private Instant revokedAt = Instant.now();

    protected RevokedToken() { }

    public RevokedToken(UUID id, Instant expiresAt) {
        this.id = id;
        this.expiresAt = expiresAt;
        this.revokedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getRevokedAt() { return revokedAt; }
}
