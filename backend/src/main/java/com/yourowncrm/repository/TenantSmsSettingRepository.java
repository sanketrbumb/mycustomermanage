package com.yourowncrm.repository;
import com.yourowncrm.model.TenantSmsSetting;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;
public interface TenantSmsSettingRepository extends JpaRepository<TenantSmsSetting, UUID> { }
