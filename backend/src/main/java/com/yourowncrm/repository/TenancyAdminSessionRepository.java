package com.yourowncrm.repository;

import com.yourowncrm.model.TenancyAdminSession;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

public interface TenancyAdminSessionRepository extends JpaRepository<TenancyAdminSession, UUID> {
    @Modifying
    @Transactional
    @Query("UPDATE TenancyAdminSession s SET s.lastActivityAt = :now WHERE s.tokenId = :tokenId")
    void touch(@Param("tokenId") UUID tokenId, @Param("now") Instant now);

    @Modifying
    @Transactional
    void deleteByAdminId(Long adminId);
}
