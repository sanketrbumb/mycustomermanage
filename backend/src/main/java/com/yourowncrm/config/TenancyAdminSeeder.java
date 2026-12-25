package com.yourowncrm.config;

import com.yourowncrm.model.TenancyAdminAccount;
import com.yourowncrm.repository.TenancyAdminAccountRepository;
import com.yourowncrm.service.impl.CredentialEncryptionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * Seeds the initial Tenancy Admin account on first startup when no account exists.
 * The initial password must be reset immediately upon first login.
 */
@Component
public class TenancyAdminSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(TenancyAdminSeeder.class);
    private static final String INITIAL_USERNAME = "Adminbusaal";
    private static final String INITIAL_PASSWORD = "T3n@ntsett";

    private final TenancyAdminAccountRepository adminRepo;
    private final PasswordEncoder passwordEncoder;
    private final CredentialEncryptionService encryptionService;

    public TenancyAdminSeeder(
            TenancyAdminAccountRepository adminRepo,
            PasswordEncoder passwordEncoder,
            CredentialEncryptionService encryptionService) {
        this.adminRepo = adminRepo;
        this.passwordEncoder = passwordEncoder;
        this.encryptionService = encryptionService;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (adminRepo.count() > 0) {
            return;
        }
        var encryptedUsername = encryptionService.encrypt(INITIAL_USERNAME);
        TenancyAdminAccount account = new TenancyAdminAccount();
        account.setUsernameHash(encryptionService.sha256Hex(INITIAL_USERNAME.toLowerCase(Locale.ROOT)));
        account.setUsernameCiphertext(encryptedUsername.ciphertext());
        account.setKmsKeyName(encryptedUsername.keyName());
        account.setPasswordHash(passwordEncoder.encode(INITIAL_PASSWORD));
        account.setMustResetPassword(true);
        adminRepo.save(account);
        log.info("Seeded initial Tenancy Admin account (password reset enforced on first login).");
    }
}
