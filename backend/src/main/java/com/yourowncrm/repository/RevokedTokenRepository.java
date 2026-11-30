package com.yourowncrm.repository;

import com.yourowncrm.model.RevokedToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.stereotype.Repository;
import java.time.Instant;
import java.util.UUID;

@Repository
public interface RevokedTokenRepository extends JpaRepository<RevokedToken, UUID> {
    @Modifying
    @Transactional
    @Query(value = "INSERT INTO revoked_tokens (id, expires_at, revoked_at) VALUES (:id, :expiresAt, NOW()) ON CONFLICT (id) DO NOTHING", nativeQuery = true)
    void revoke(@Param("id") UUID id, @Param("expiresAt") Instant expiresAt);

    @Modifying
    @Query("DELETE FROM RevokedToken t WHERE t.expiresAt < :cutoff")
    int deleteExpired(@Param("cutoff") Instant cutoff);
}
