package com.yourowncrm.security;

import com.yourowncrm.repository.RevokedTokenRepository;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;

@Component
public class RevokedTokenCleanup {
    private final RevokedTokenRepository repository;

    public RevokedTokenCleanup(RevokedTokenRepository repository) {
        this.repository = repository;
    }

    @Scheduled(cron = "0 23 3 * * *", zone = "UTC")
    @Transactional
    public void deleteExpiredRevocations() {
        repository.deleteExpired(Instant.now());
    }
}
