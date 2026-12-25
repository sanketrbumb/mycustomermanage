package com.yourowncrm;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yourowncrm.config.RoleSeeder;
import com.yourowncrm.config.TenancyAdminSeeder;
import com.yourowncrm.exception.BusinessException;
import com.yourowncrm.model.*;
import com.yourowncrm.repository.*;
import com.yourowncrm.security.JwtTokenProvider;
import com.yourowncrm.security.RateLimiter;
import com.yourowncrm.security.TenantSubdomainResolver;
import com.yourowncrm.service.impl.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TenancyAdminTest {

    @Mock private TenancyAdminAccountRepository adminRepo;
    @Mock private TenancyAdminSessionRepository sessionRepo;
    @Mock private RevokedTokenRepository revokedTokenRepo;
    @Mock private RateLimiter rateLimiter;
    @Mock private TenantRepository tenantRepo;
    @Mock private UserRepository userRepo;
    @Mock private RoleSeeder roleSeeder;
    @Mock private TenancyCustomerProfileRepository profileRepo;
    @Mock private ChargeCodeRepository chargeCodeRepo;
    @Mock private TenantSmsSettingRepository smsRepo;
    @Mock private VisitNoteTypeRepository noteTypeRepo;
    @Mock private AuditLogService auditLogService;
    @Mock private TenantFeatureRepository featureRepo;
    @Mock private GoogleCloudKmsService kmsService;

    private CredentialEncryptionService localEncryption() {
        MockEnvironment env = new MockEnvironment().withProperty("spring.profiles.active", "dev");
        env.setActiveProfiles("dev");
        return new CredentialEncryptionService(kmsService, env, "", "test-local-encryption-key-123456");
    }

    private JwtTokenProvider jwtProvider() {
        JwtTokenProvider provider = new JwtTokenProvider();
        org.springframework.test.util.ReflectionTestUtils.setField(
                provider, "jwtSecret", "test-jwt-secret-key-with-at-least-32-characters!");
        org.springframework.test.util.ReflectionTestUtils.setField(
                provider, "jwtExpirationMs", 3600_000L);
        return provider;
    }

    @Test
    void seederAndAuth_enforcesFirstTimePasswordResetWithEncryptedUsername() {
        PasswordEncoder encoder = new BCryptPasswordEncoder();
        CredentialEncryptionService enc = localEncryption();
        JwtTokenProvider jwt = jwtProvider();

        when(adminRepo.count()).thenReturn(0L);
        ArgumentCaptor<TenancyAdminAccount> savedCaptor = ArgumentCaptor.forClass(TenancyAdminAccount.class);
        when(adminRepo.save(savedCaptor.capture())).thenAnswer(inv -> {
            TenancyAdminAccount acc = inv.getArgument(0);
            org.springframework.test.util.ReflectionTestUtils.setField(acc, "id", 1L);
            return acc;
        });

        TenancyAdminSeeder seeder = new TenancyAdminSeeder(adminRepo, encoder, enc);
        seeder.run(new DefaultApplicationArguments());

        TenancyAdminAccount seeded = savedCaptor.getValue();
        assertTrue(seeded.isMustResetPassword());
        assertEquals("Adminbusaal", enc.decrypt(seeded.getUsernameCiphertext(), seeded.getKmsKeyName()));

        TenancyAdminAuthService authSvc = new TenancyAdminAuthService(
                adminRepo, sessionRepo, revokedTokenRepo, encoder, jwt, enc, rateLimiter);
        when(adminRepo.findByUsernameHash(enc.sha256Hex("adminbusaal"))).thenReturn(Optional.of(seeded));
        when(adminRepo.findById(1L)).thenReturn(Optional.of(seeded));

        Map<String, Object> loginRes = authSvc.login("Adminbusaal", "T3n@ntsett", "127.0.0.1");
        assertEquals(true, loginRes.get("mustResetPassword"));
        assertEquals("Adminbusaal", loginRes.get("username"));
        String firstToken = (String) loginRes.get("accessToken");
        assertEquals(JwtTokenProvider.TOKEN_TYPE_TENANCY_ADMIN, jwt.getTokenType(firstToken));

        assertThrows(BusinessException.class,
                () -> authSvc.resetPassword(firstToken, "T3n@ntsett", "T3n@ntsett", "T3n@ntsett"));

        Map<String, Object> resetRes = authSvc.resetPassword(
                firstToken, "T3n@ntsett", "NewSecurePass!99", "NewSecurePass!99");
        assertEquals(false, resetRes.get("mustResetPassword"));
        assertFalse(seeded.isMustResetPassword());
        assertTrue(encoder.matches("NewSecurePass!99", seeded.getPasswordHash()));
    }

    @Test
    void tenancyAdminService_encryptsCustomerProfileSmsApiKeyAndSavesVisitNoteType() {
        PasswordEncoder encoder = new BCryptPasswordEncoder();
        CredentialEncryptionService enc = localEncryption();
        TenantFeatureService featureSvc = new TenantFeatureService(featureRepo, auditLogService, tenantRepo, chargeCodeRepo);
        TenancyAdminService svc = new TenancyAdminService(
                tenantRepo, userRepo, roleSeeder, encoder, new TenantSubdomainResolver(""),
                profileRepo, featureSvc, chargeCodeRepo, smsRepo, noteTypeRepo, enc, new ObjectMapper());

        UUID tenantId = UUID.randomUUID();
        Tenant tenant = new Tenant();
        tenant.setId(tenantId);
        tenant.setName("Demo Spa");
        tenant.setSlug("demo-spa");
        tenant.setActive(true);
        tenant.setVisitNoteType("SOAP");

        when(tenantRepo.findById(tenantId)).thenReturn(Optional.of(tenant));
        when(tenantRepo.save(any(Tenant.class))).thenAnswer(inv -> inv.getArgument(0));
        when(profileRepo.findById(tenantId)).thenReturn(Optional.empty());
        when(smsRepo.findById(tenantId)).thenReturn(Optional.empty());
        when(featureRepo.findAllByTenantId(tenantId)).thenReturn(List.of());
        when(chargeCodeRepo.findByTenantIdAndActiveTrueOrderByCodeAsc(tenantId)).thenReturn(List.of());
        VisitNoteType soap = new VisitNoteType();
        soap.setCode("SOAP");
        soap.setName("SOAP Note");
        soap.setDefault(true);
        soap.setActive(true);
        when(noteTypeRepo.findAllByOrderBySortOrderAscNameAsc()).thenReturn(List.of(soap));
        when(noteTypeRepo.findById("SOAP")).thenReturn(Optional.of(soap));

        TenancyAdminService.TenantProfilePayload profileReq = new TenancyAdminService.TenantProfilePayload();
        profileReq.name = "Demo Spa Updated";
        profileReq.active = true;
        profileReq.contactName = "Jane Owner";
        profileReq.contactEmail = "jane@demospa.com";
        svc.updateTenantProfile(tenantId, 1L, profileReq);

        ArgumentCaptor<TenancyCustomerProfile> profileCaptor = ArgumentCaptor.forClass(TenancyCustomerProfile.class);
        verify(profileRepo).save(profileCaptor.capture());
        String decryptedProfile = enc.decrypt(
                profileCaptor.getValue().getDetailsCiphertext(),
                profileCaptor.getValue().getKmsKeyName());
        assertTrue(decryptedProfile.contains("Jane Owner"));

        TenancyAdminService.SmsSettingsPayload smsReq = new TenancyAdminService.SmsSettingsPayload();
        smsReq.smsEnabled = true;
        smsReq.senderNumber = "+14155550199";
        smsReq.apiKey = "KEY_super_secret_telnyx";
        smsReq.monthlySmsLimit = 500;
        svc.updateTenantSmsSettings(tenantId, 1L, smsReq);

        ArgumentCaptor<TenantSmsSetting> smsCaptor = ArgumentCaptor.forClass(TenantSmsSetting.class);
        verify(smsRepo).save(smsCaptor.capture());
        assertEquals("+14155550199", smsCaptor.getValue().getSenderNumber());
        assertEquals("KEY_super_secret_telnyx",
                enc.decrypt(smsCaptor.getValue().getApiKeyCiphertext(), smsCaptor.getValue().getKmsKeyName()));

        svc.updateTenantVisitNoteType(tenantId, 1L, "SOAP");
        assertEquals("SOAP", tenant.getVisitNoteType());
    }
}
