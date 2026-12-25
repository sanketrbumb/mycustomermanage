package com.yourowncrm.repository;

import com.yourowncrm.model.TenancyAdminAccount;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface TenancyAdminAccountRepository extends JpaRepository<TenancyAdminAccount, Long> {
    Optional<TenancyAdminAccount> findByUsernameHash(String usernameHash);
}
