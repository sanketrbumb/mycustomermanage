package com.yourowncrm.security;

import com.yourowncrm.repository.RevokedTokenRepository;
import com.yourowncrm.repository.UserSessionRepository;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;

@Component
public class RevokedTokenCleanup {
    private final RevokedTokenRepository repository;
    private final UserSessionRepository sessionRepository;

    public RevokedTokenCleanup(RevokedTokenRepository repository, UserSessionRepository sessionRepository) {
        this.repository = repository;
        this.sessionRepository = sessionRepository;
    }

    @Scheduled(cron = "0 23 3 * * *", zone = "UTC")
    @Transactional
    public void deleteExpiredRevocations() {
        Instant now = Instant.now();
        repository.deleteExpired(now);
        sessionRepository.deleteExpired(now);
    }
}
