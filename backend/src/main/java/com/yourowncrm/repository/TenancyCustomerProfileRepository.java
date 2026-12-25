package com.yourowncrm.repository;

import com.yourowncrm.model.TenancyCustomerProfile;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface TenancyCustomerProfileRepository extends JpaRepository<TenancyCustomerProfile, UUID> {
}
