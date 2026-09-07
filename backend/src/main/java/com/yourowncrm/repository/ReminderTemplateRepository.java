package com.yourowncrm.repository;

import com.yourowncrm.model.ReminderTemplate;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ReminderTemplateRepository extends JpaRepository<ReminderTemplate, Long> {
    List<ReminderTemplate> findByTenantId(UUID tenantId);
    List<ReminderTemplate> findByTenantIdAndChannel(UUID tenantId, String channel);
    List<ReminderTemplate> findByTenantIdAndLanguageCode(UUID tenantId, String languageCode);
    Optional<ReminderTemplate> findByTenantIdAndChannelAndLanguageCodeAndName(UUID tenantId, String channel, String languageCode, String name);
}
