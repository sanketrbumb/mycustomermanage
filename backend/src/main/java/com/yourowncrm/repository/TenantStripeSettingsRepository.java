package com.yourowncrm.repository;

import com.yourowncrm.model.TenantStripeSettings;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;

public interface TenantStripeSettingsRepository extends JpaRepository<TenantStripeSettings, UUID> { }
