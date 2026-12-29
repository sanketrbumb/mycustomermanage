package com.yourowncrm;

import com.yourowncrm.config.RoleSeeder;
import com.yourowncrm.controller.*;
import com.yourowncrm.dto.request.CustomerUpdateRequest;
import com.yourowncrm.exception.BusinessException;
import com.yourowncrm.exception.ResourceNotFoundException;
import com.yourowncrm.model.*;
import com.yourowncrm.model.enums.EntityType;
import com.yourowncrm.repository.*;
import com.yourowncrm.security.JwtTokenProvider;
import com.yourowncrm.security.Permission;
import com.yourowncrm.security.PermissionService;
import com.yourowncrm.service.AppointmentService;
import com.yourowncrm.service.impl.AuditLogService;
import com.yourowncrm.service.impl.EmailService;
import com.yourowncrm.service.impl.ReminderSchedulerService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TenantIsolationControllerTest {

    private static final UUID TENANT_A = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final String TOKEN_A  = "Bearer token-a";

    @Mock private JwtTokenProvider           jwtProvider;
    @Mock private CustomerRepository         customerRepo;
    @Mock private CustomerPictureRepository  pictureRepo;
    @Mock private AppointmentService         appointmentService;
    @Mock private AppointmentNotesRepository notesRepo;
    @Mock private AppointmentRepository      apptRepo;
    @Mock private ApptChargeRepository       chargeRepo;
    @Mock private PaymentRepository          paymentRepo;
    @Mock private InvoiceRepository          invoiceRepo;
    @Mock private RefundRepository           refundRepo;
    @Mock private ChargeCodeRepository       chargeCodeRepo;
    @Mock private DiscountCodeRepository     discountCodeRepo;
    @Mock private ResourceScheduleRepository scheduleRepo;
    @Mock private LocationRepository         locationRepo;
    @Mock private ResourceRepository         resourceRepo;
    @Mock private UserRepository             userRepo;
    @Mock private ExternalProviderRepository providerRepo;
    @Mock private ReminderTemplateRepository templateRepo;
    @Mock private VisitStatusRepository      visitStatusRepo;
    @Mock private EmailService               emailService;
    @Mock private ReminderSchedulerService   schedulerService;
    @Mock private com.yourowncrm.service.impl.TenantEmailSettingsService tenantEmailSettingsService;
    @Mock private com.yourowncrm.service.impl.TenantSmsSettingsService tenantSmsSettingsService;
    @Mock private TenantRepository           tenantRepo;
    @Mock private PasswordEncoder            passwordEncoder;
    @Mock private com.yourowncrm.security.RateLimiter rateLimiter;
    @Mock private RoleSeeder                 roleSeeder;
    @Mock private AuditLogService            auditLogService;
    @Mock private PermissionService          permissionService;

    private CustomerController         customerController;
    private AppointmentController      appointmentController;
    private ResourceScheduleController scheduleController;
    private ReminderAdminController    reminderAdminController;
    private PublicController           publicController;
    private AuditLogController         auditLogController;
    private RefundController           refundController;
    private ChargeCodeController       chargeCodeController;
    private DiscountCodeController     discountCodeController;

    @BeforeEach
    void setUp() {
        lenient().when(jwtProvider.getTenantId("token-a")).thenReturn(TENANT_A);
        lenient().when(jwtProvider.getUserId("token-a")).thenReturn(42L);

        customerController = new CustomerController(customerRepo, pictureRepo, jwtProvider, auditLogService);
        appointmentController = new AppointmentController(
                appointmentService, jwtProvider, notesRepo, apptRepo, chargeRepo, paymentRepo, customerRepo, permissionService);
        scheduleController = new ResourceScheduleController(
                scheduleRepo, locationRepo, resourceRepo, userRepo, jwtProvider);
        reminderAdminController = new ReminderAdminController(
                providerRepo, templateRepo, visitStatusRepo, jwtProvider, emailService, schedulerService, tenantEmailSettingsService, tenantSmsSettingsService);
        publicController = new PublicController(tenantRepo);
        auditLogController = new AuditLogController(
                auditLogService, apptRepo, customerRepo, invoiceRepo, paymentRepo, refundRepo,
                chargeCodeRepo, discountCodeRepo, permissionService, jwtProvider);
        refundController = new RefundController(
                refundRepo, paymentRepo, userRepo, invoiceRepo, jwtProvider, auditLogService);
        chargeCodeController = new ChargeCodeController(
                chargeCodeRepo, jwtProvider, auditLogService);
        discountCodeController = new DiscountCodeController(
                discountCodeRepo, jwtProvider, auditLogService);
    }

    @Test
    void customerController_blocksCrossTenantAccessAndPreservesServerAuditFields() {
        when(customerRepo.findByIdAndTenantId(999L, TENANT_A)).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class,
                () -> customerController.getById(TOKEN_A, 999L));

        Customer existing = new Customer();
        existing.setId(5L);
        existing.setTenantId(TENANT_A);
        existing.setFirstName("Old");
        existing.setLastName("Name");
        existing.setCreatedBy(7L);
        Instant deletedAt = Instant.parse("2026-01-01T00:00:00Z");
        existing.setDeletedAt(deletedAt);
        existing.setDeletedBy(8L);
        when(customerRepo.findByIdAndTenantId(5L, TENANT_A)).thenReturn(Optional.of(existing));
        when(customerRepo.save(any(Customer.class))).thenAnswer(inv -> inv.getArgument(0));

        CustomerUpdateRequest req = new CustomerUpdateRequest();
        req.setFirstName("New");
        req.setLastName("Name");
        req.setActive(true);

        Customer updated = customerController.update(TOKEN_A, 5L, req);

        assertEquals(5L, updated.getId());
        assertEquals(TENANT_A, updated.getTenantId());
        assertEquals(7L, updated.getCreatedBy());
        assertEquals(42L, updated.getUpdatedBy());
        assertEquals(deletedAt, updated.getDeletedAt());
        assertEquals(8L, updated.getDeletedBy());
        assertEquals("New", updated.getFirstName());
        verify(auditLogService).record(eq(TENANT_A), eq("UPDATED"), eq("CUSTOMER"), eq(5L), eq(42L), anyMap(), anyMap());
    }

    @Test
    void customerController_recordsCreateAuditLogAndPassesActiveOnlyFilter() {
        when(customerRepo.save(any(Customer.class))).thenAnswer(inv -> {
            Customer saved = inv.getArgument(0);
            saved.setId(77L);
            return saved;
        });

        CustomerUpdateRequest req = new CustomerUpdateRequest();
        req.setFirstName("Jane");
        req.setLastName("Doe");
        req.setPhone("555-0100");
        var createdResp = customerController.create(TOKEN_A, req);
        assertEquals(201, createdResp.getStatusCode().value());
        verify(auditLogService).record(eq(TENANT_A), eq("CREATED"), eq("CUSTOMER"), eq(77L), eq(42L), isNull(), anyMap());

        when(customerRepo.search(eq(TENANT_A), eq("%jane%"), eq(true), any()))
                .thenReturn(org.springframework.data.domain.Page.empty());
        customerController.search(TOKEN_A, "jane", true);
        verify(customerRepo).search(eq(TENANT_A), eq("%jane%"), eq(true), any());
    }

    @Test
    void auditLogController_enforcesPermissionsAndTenantOwnership() {
        when(apptRepo.existsByIdAndTenantId(999L, TENANT_A)).thenReturn(false);
        assertThrows(ResourceNotFoundException.class,
                () -> auditLogController.listForEntity(TOKEN_A, "APPOINTMENT", 999L));
        verify(auditLogService, never()).getLogsForEntity(any(), any(), any());

        when(customerRepo.existsByIdAndTenantId(5L, TENANT_A)).thenReturn(true);
        auditLogController.listForEntity(TOKEN_A, "customer", 5L);
        verify(permissionService).require(TENANT_A, 42L, Permission.CUSTOMER_VIEW);
        verify(auditLogService).getLogsForEntity(TENANT_A, "CUSTOMER", 5L);

        assertThrows(BusinessException.class,
                () -> auditLogController.listForEntity(TOKEN_A, "UNKNOWN", 1L));
    }

    @Test
    void appointmentController_blocksCrossTenantNotesAndCharges() {
        when(apptRepo.findByIdAndTenantId(888L, TENANT_A)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class,
                () -> appointmentController.getNotes(TOKEN_A, 888L));
        verify(notesRepo, never()).findByAppointmentIdAndTenantId(any(), any());

        assertThrows(ResourceNotFoundException.class,
                () -> appointmentController.saveNotes(TOKEN_A, 888L, new AppointmentNotes()));
        verify(notesRepo, never()).save(any());

        assertThrows(ResourceNotFoundException.class,
                () -> appointmentController.getCharges(TOKEN_A, 888L));
        verify(chargeRepo, never()).findByTenantIdAndAppointmentIdOrderBySortOrderAsc(any(), any());

        assertThrows(ResourceNotFoundException.class,
                () -> appointmentController.saveCharges(TOKEN_A, 888L, List.of()));
        verify(chargeRepo, never()).deleteByAppointmentIdAndTenantIdAndSource(any(), any(), any());
    }

    @Test
    void appointmentController_rejectsMismatchedPatientIdOnNotesAndCharges() {
        // Isolate patient-ID validation from appointment ownership/permission checks.
        when(permissionService.has(TENANT_A, 42L, Permission.APPOINTMENT_EDIT_ANY)).thenReturn(true);
        Customer realPatient = new Customer();
        realPatient.setId(55L);
        realPatient.setTenantId(TENANT_A);

        Appointment appt = new Appointment();
        appt.setId(101L);
        appt.setTenantId(TENANT_A);
        appt.setCustomer(realPatient);
        when(apptRepo.findByIdAndTenantId(101L, TENANT_A)).thenReturn(Optional.of(appt));

        AppointmentNotes badNote = new AppointmentNotes();
        badNote.setCustomerId(999L);
        badNote.setChiefComplaint("Back pain");
        assertThrows(BusinessException.class,
                () -> appointmentController.saveNotes(TOKEN_A, 101L, badNote));
        verify(notesRepo, never()).save(any());

        Map<String, Object> badCharge = Map.of(
                "customerId", 999L,
                "description", "Extra session",
                "qty", 1,
                "unitPrice", 25
        );
        assertThrows(BusinessException.class,
                () -> appointmentController.saveCharges(TOKEN_A, 101L, List.of(badCharge)));
        verify(chargeRepo, never()).save(any());
    }

    @Test
    void resourceScheduleController_blocksCrossTenantDeleteAndCrossTenantLocationOrEntity() {
        when(scheduleRepo.findByIdAndTenantId(777L, TENANT_A)).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class,
                () -> scheduleController.delete(TOKEN_A, 777L));
        verify(scheduleRepo, never()).delete(any());
        verify(scheduleRepo, never()).deleteById(any());

        when(resourceRepo.existsByIdAndTenantId(50L, TENANT_A)).thenReturn(false);
        assertThrows(ResourceNotFoundException.class,
                () -> scheduleController.getForEntity(TOKEN_A, "RESOURCE", 50L));

        when(resourceRepo.existsByIdAndTenantId(50L, TENANT_A)).thenReturn(true);
        when(locationRepo.findByIdAndTenantId(999L, TENANT_A)).thenReturn(Optional.empty());
        Map<String, Object> body = Map.of(
                "entityType", "RESOURCE",
                "entityId", 50L,
                "dayOfWeek", "MONDAY",
                "open", true,
                "openTime", "09:00",
                "closeTime", "17:00",
                "locationId", 999L,
                "startDate", "2026-11-28"
        );
        assertThrows(BusinessException.class, () -> scheduleController.save(TOKEN_A, body));
        verify(scheduleRepo, never()).save(any());
    }

    @Test
    void reminderAdminController_triggersOnlyCurrentTenant() {
        when(schedulerService.checkAndSendRemindersForTenant(TENANT_A)).thenReturn(2);
        var resp = reminderAdminController.triggerRemindersNow(TOKEN_A);
        assertEquals(200, resp.getStatusCode().value());
        assertEquals(2, resp.getBody().get("sentCount"));
        verify(schedulerService).checkAndSendRemindersForTenant(TENANT_A);
        verify(schedulerService, never()).checkAndSendReminders();
    }

    @Test
    void tenancyAdminController_createTenantSeedsDefaultRolesAndSetsRoleName() {
        var profileRepo = mock(TenancyCustomerProfileRepository.class);
        var smsRepo = mock(TenantSmsSettingRepository.class);
        var noteTypeRepo = mock(VisitNoteTypeRepository.class);
        var encryption = mock(com.yourowncrm.service.impl.CredentialEncryptionService.class);
        when(encryption.encrypt(anyString())).thenReturn(
                new com.yourowncrm.service.impl.CredentialEncryptionService.EncryptedPayload(new byte[]{1, 2, 3}, "LOCAL_AES_GCM"));
        var featureSvc = new com.yourowncrm.service.impl.TenantFeatureService(
                mock(TenantFeatureRepository.class), auditLogService);
        var resolver = new com.yourowncrm.security.TenantSubdomainResolver("");
        var tenancySvc = new com.yourowncrm.service.impl.TenancyAdminService(
                tenantRepo, userRepo, roleSeeder, passwordEncoder, resolver,
                profileRepo, featureSvc, chargeCodeRepo, smsRepo, noteTypeRepo,
                encryption, new com.fasterxml.jackson.databind.ObjectMapper());
        var tenancyCtrl = new TenancyAdminController(tenancySvc, jwtProvider);

        TenancyAdminController.SignupRequest req = new TenancyAdminController.SignupRequest();
        req.setOrgName("Acme Spa");
        req.setOrgSlug("acme-spa");
        req.setFirstName("Alice");
        req.setLastName("Admin");
        req.setEmail("alice@acme.com");
        req.setUsername("alice");
        req.setPassword("SecurePass123");

        when(tenantRepo.existsBySlug("acme-spa")).thenReturn(false);
        when(userRepo.existsByUsernameIgnoreCase("alice")).thenReturn(false);
        when(tenantRepo.save(any(Tenant.class))).thenAnswer(inv -> inv.getArgument(0));
        when(passwordEncoder.encode("SecurePass123")).thenReturn("hashed");

        tenancyCtrl.createTenant(TOKEN_A, req, new MockHttpServletRequest());

        verify(roleSeeder).seedDefaultRolesFor(any(UUID.class));
        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        verify(userRepo).save(userCaptor.capture());
        assertEquals("SUPER_ADMIN", userCaptor.getValue().getRoleName());
        verify(profileRepo).save(any(TenancyCustomerProfile.class));
    }

    @Test
    void auditLogController_supportsBillingEntitiesAndEntityTypeListings() {
        when(invoiceRepo.existsByIdAndTenantId(10L, TENANT_A)).thenReturn(true);
        auditLogController.listForEntity(TOKEN_A, "INVOICE", 10L);
        verify(permissionService).require(TENANT_A, 42L, Permission.BILLING_VIEW);
        verify(auditLogService).getLogsForEntity(TENANT_A, "INVOICE", 10L);

        when(paymentRepo.existsByIdAndTenantId(99L, TENANT_A)).thenReturn(false);
        assertThrows(ResourceNotFoundException.class,
                () -> auditLogController.listForEntity(TOKEN_A, "PAYMENT", 99L));

        auditLogController.listForEntity(TOKEN_A, "REFUND", null);
        verify(auditLogService).getLogsForEntityType(TENANT_A, "REFUND");
    }

    @Test
    void refundController_recordsCreatedAndDeletedAuditLogs() {
        Customer cust = new Customer();
        cust.setId(5L);
        cust.setFirstName("Jane");
        cust.setLastName("Doe");

        Payment payment = new Payment();
        payment.setId(15L);
        payment.setTenantId(TENANT_A);
        payment.setPaymentNumber("PAY-00015");
        payment.setCustomer(cust);
        payment.setAmount(new java.math.BigDecimal("80.00"));

        when(paymentRepo.findByIdAndTenantIdForUpdate(15L, TENANT_A)).thenReturn(Optional.of(payment));
        when(refundRepo.totalRefundedForPayment(TENANT_A, 15L)).thenReturn(java.math.BigDecimal.ZERO);
        when(refundRepo.nextRefundNumber()).thenReturn(3L);
        when(userRepo.findByIdAndTenantId(42L, TENANT_A)).thenReturn(Optional.empty());
        when(refundRepo.save(any(Refund.class))).thenAnswer(inv -> {
            Refund r = inv.getArgument(0);
            org.springframework.test.util.ReflectionTestUtils.setField(r, "id", 81L);
            return r;
        });

        RefundController.RefundRequest req = new RefundController.RefundRequest();
        req.paymentId = 15L;
        req.amount = new java.math.BigDecimal("25.00");
        req.reason = "Duplicate payment";
        refundController.issue(TOKEN_A, req);
        verify(auditLogService).record(eq(TENANT_A), eq("CREATED"), eq("REFUND"), eq(81L), eq(42L), isNull(), anyMap());

        Refund existingRefund = new Refund();
        org.springframework.test.util.ReflectionTestUtils.setField(existingRefund, "id", 81L);
        existingRefund.setTenantId(TENANT_A);
        existingRefund.setRefundNumber("REF-00003");
        existingRefund.setPayment(payment);
        existingRefund.setAmount(new java.math.BigDecimal("25.00"));
        when(refundRepo.findByIdAndTenantIdForUpdate(81L, TENANT_A)).thenReturn(Optional.of(existingRefund));

        refundController.voidRefund(TOKEN_A, 81L);
        verify(auditLogService).record(eq(TENANT_A), eq("DELETED"), eq("REFUND"), eq(81L), eq(42L), isNull(), anyMap());
    }

    @Test
    void chargeCodeController_enforcesTenantIsolationDuplicateCheckAndAuditLogs() {
        ChargeCodeController.ChargeCodeRequest req = new ChargeCodeController.ChargeCodeRequest();
        req.setCode("CPT-100");
        req.setDescription("Facial Treatment");
        req.setUnit("1");
        req.setUnitPrice(new java.math.BigDecimal("120.00"));

        when(chargeCodeRepo.findByTenantIdAndCodeIgnoreCase(TENANT_A, "CPT-100")).thenReturn(Optional.empty());
        when(chargeCodeRepo.save(any(ChargeCode.class))).thenAnswer(inv -> {
            ChargeCode saved = inv.getArgument(0);
            if (saved.getId() == null) saved.setId(55L);
            return saved;
        });

        var createdResp = chargeCodeController.create(TOKEN_A, req);
        assertEquals(201, createdResp.getStatusCode().value());
        verify(auditLogService).record(eq(TENANT_A), eq("CREATED"), eq("CHARGE_CODE"), eq(55L), eq(42L), isNull(), anyMap());

        ChargeCode existing = createdResp.getBody();
        when(chargeCodeRepo.findByTenantIdAndCodeIgnoreCase(TENANT_A, "CPT-100")).thenReturn(Optional.of(existing));
        assertThrows(BusinessException.class, () -> chargeCodeController.create(TOKEN_A, req));

        when(chargeCodeRepo.findByIdAndTenantId(55L, TENANT_A)).thenReturn(Optional.of(existing));
        ChargeCodeController.ChargeCodeRequest updateReq = new ChargeCodeController.ChargeCodeRequest();
        updateReq.setCode("CPT-100");
        updateReq.setDescription("Deluxe Facial");
        updateReq.setUnit("2");
        updateReq.setUnitPrice(new java.math.BigDecimal("150.00"));
        chargeCodeController.update(TOKEN_A, 55L, updateReq);
        verify(auditLogService).record(eq(TENANT_A), eq("UPDATED"), eq("CHARGE_CODE"), eq(55L), eq(42L), anyMap(), anyMap());

        chargeCodeController.delete(TOKEN_A, 55L);
        verify(chargeCodeRepo).delete(existing);
        verify(auditLogService).record(eq(TENANT_A), eq("DELETED"), eq("CHARGE_CODE"), eq(55L), eq(42L), isNull(), anyMap());

        when(chargeCodeRepo.findByIdAndTenantId(999L, TENANT_A)).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, () -> chargeCodeController.delete(TOKEN_A, 999L));

        auditLogController.listForEntity(TOKEN_A, "CHARGE_CODE", null);
        verify(permissionService).requireAny(TENANT_A, 42L, Permission.LIBRARY_VIEW, Permission.LIBRARY_MANAGE);
        verify(auditLogService).getLogsForEntityType(TENANT_A, "CHARGE_CODE");
    }

    @Test
    void discountCodeController_enforcesTenantIsolationValidationAndAuditLogs() {
        DiscountCodeController.DiscountCodeRequest badPct = new DiscountCodeController.DiscountCodeRequest();
        badPct.setCode("BAD150");
        badPct.setDescription("Too high pct");
        badPct.setDiscountType("PCT");
        badPct.setDiscountValue(new java.math.BigDecimal("150.00"));
        assertThrows(BusinessException.class, () -> discountCodeController.create(TOKEN_A, badPct));

        DiscountCodeController.DiscountCodeRequest req = new DiscountCodeController.DiscountCodeRequest();
        req.setCode("SAVE20");
        req.setDescription("Save $20");
        req.setDiscountType("FLAT");
        req.setDiscountValue(new java.math.BigDecimal("20.00"));

        when(discountCodeRepo.findByTenantIdAndCodeIgnoreCase(TENANT_A, "SAVE20")).thenReturn(Optional.empty());
        when(discountCodeRepo.save(any(DiscountCode.class))).thenAnswer(inv -> {
            DiscountCode dc = inv.getArgument(0);
            if (dc.getId() == null) dc.setId(65L);
            return dc;
        });

        var created = discountCodeController.create(TOKEN_A, req);
        assertEquals(201, created.getStatusCode().value());
        verify(auditLogService).record(eq(TENANT_A), eq("CREATED"), eq("DISCOUNT_CODE"), eq(65L), eq(42L), isNull(), anyMap());

        DiscountCode existing = created.getBody();
        when(discountCodeRepo.findByIdAndTenantId(65L, TENANT_A)).thenReturn(Optional.of(existing));
        DiscountCodeController.DiscountCodeRequest edit = new DiscountCodeController.DiscountCodeRequest();
        edit.setCode("SAVE20");
        edit.setDescription("Save 15%");
        edit.setDiscountType("PCT");
        edit.setDiscountValue(new java.math.BigDecimal("15.00"));
        discountCodeController.update(TOKEN_A, 65L, edit);
        verify(auditLogService).record(eq(TENANT_A), eq("UPDATED"), eq("DISCOUNT_CODE"), eq(65L), eq(42L), anyMap(), anyMap());

        discountCodeController.delete(TOKEN_A, 65L);
        verify(discountCodeRepo).delete(existing);
        verify(auditLogService).record(eq(TENANT_A), eq("DELETED"), eq("DISCOUNT_CODE"), eq(65L), eq(42L), isNull(), anyMap());

        when(discountCodeRepo.existsByIdAndTenantId(65L, TENANT_A)).thenReturn(true);
        auditLogController.listForEntity(TOKEN_A, "DISCOUNT_CODE", 65L);
        verify(auditLogService).getLogsForEntity(TENANT_A, "DISCOUNT_CODE", 65L);
    }

    @Test
    void subdomainContextAndLogin_enforceTenantSubdomainMatch() {
        var resolver = new com.yourowncrm.security.TenantSubdomainResolver("busaalcsm.com");
        var subPublic = new PublicController(tenantRepo, resolver);

        Tenant serenity = new Tenant();
        serenity.setId(TENANT_A);
        serenity.setName("Serenity Spa");
        serenity.setSlug("serenity");
        when(tenantRepo.findBySlug("serenity")).thenReturn(Optional.of(serenity));

        MockHttpServletRequest req = new MockHttpServletRequest();
        req.addHeader("X-Forwarded-Host", "serenity.busaalcsm.com");

        Map<String, Object> ctx = subPublic.getTenantContext(null, req);
        assertEquals(true, ctx.get("subdomainDetected"));
        assertEquals("serenity", ctx.get("slug"));
        assertEquals(true, ctx.get("found"));
        assertEquals("Serenity Spa", ctx.get("practiceName"));

        com.yourowncrm.service.UserService userSvc = mock(com.yourowncrm.service.UserService.class);
        var authCtrl = new AuthController(
                userSvc,
                jwtProvider,
                mock(com.yourowncrm.repository.RevokedTokenRepository.class),
                mock(com.yourowncrm.repository.UserSessionRepository.class),
                resolver,
                rateLimiter);

        com.yourowncrm.dto.request.LoginRequest wrongTenant = new com.yourowncrm.dto.request.LoginRequest();
        wrongTenant.setTenantSlug("other-spa");
        wrongTenant.setUsername("admin");
        wrongTenant.setPassword("pass");
        assertThrows(com.yourowncrm.exception.BusinessException.class, () -> authCtrl.login(wrongTenant, req));

        com.yourowncrm.dto.request.LoginRequest matchingTenant = new com.yourowncrm.dto.request.LoginRequest();
        matchingTenant.setTenantSlug("");
        matchingTenant.setUsername("admin");
        matchingTenant.setPassword("pass");
        authCtrl.login(matchingTenant, req);
        assertEquals("serenity", matchingTenant.getTenantSlug());
        verify(userSvc).login(matchingTenant);
    }

    @Test
    void customerController_enforcesEmailAndSettingsOptInForEmailReminders() {
        var custCtrl = new CustomerController(customerRepo, pictureRepo, jwtProvider, auditLogService, tenantEmailSettingsService);

        when(tenantEmailSettingsService.isEnabled(TENANT_A)).thenReturn(false);
        assertEquals(false, custCtrl.getReminderSettings(TOKEN_A).get("emailEnabled"));

        CustomerUpdateRequest req = new CustomerUpdateRequest();
        req.setFirstName("Jane");
        req.setLastName("Doe");
        req.setPhone("555-0100");
        req.setOptInEmail(true);
        req.setEmail("jane@example.com");
        assertThrows(BusinessException.class, () -> custCtrl.create(TOKEN_A, req));

        when(tenantEmailSettingsService.isEnabled(TENANT_A)).thenReturn(true);
        assertEquals(true, custCtrl.getReminderSettings(TOKEN_A).get("emailEnabled"));
        req.setEmail("   ");
        assertThrows(BusinessException.class, () -> custCtrl.create(TOKEN_A, req));

        req.setEmail("jane@example.com");
        when(customerRepo.save(any(Customer.class))).thenAnswer(inv -> {
            Customer c = inv.getArgument(0);
            c.setId(88L);
            return c;
        });
        assertEquals(201, custCtrl.create(TOKEN_A, req).getStatusCode().value());
    }

    @Test
    void customerController_enforcesSmsAndPhoneForSmsReminders() {
        var custCtrl = new CustomerController(
                customerRepo, pictureRepo, jwtProvider, auditLogService,
                tenantEmailSettingsService, tenantSmsSettingsService);

        when(tenantSmsSettingsService.isEnabled(TENANT_A)).thenReturn(false);
        assertEquals(false, custCtrl.getReminderSettings(TOKEN_A).get("smsEnabled"));

        CustomerUpdateRequest req = new CustomerUpdateRequest();
        req.setFirstName("Jane");
        req.setLastName("Doe");
        req.setPhone("555-0100");
        req.setOptInSms(true);
        assertThrows(BusinessException.class, () -> custCtrl.create(TOKEN_A, req));

        when(tenantSmsSettingsService.isEnabled(TENANT_A)).thenReturn(true);
        assertEquals(true, custCtrl.getReminderSettings(TOKEN_A).get("smsEnabled"));
        req.setPhone("   ");
        assertThrows(BusinessException.class, () -> custCtrl.create(TOKEN_A, req));

        req.setPhone("+15550100");
        when(customerRepo.save(any(Customer.class))).thenAnswer(inv -> {
            Customer c = inv.getArgument(0);
            c.setId(89L);
            return c;
        });
        assertEquals(201, custCtrl.create(TOKEN_A, req).getStatusCode().value());
    }

    @Test
    void roleController_backfillsDefaultRolesWhenEmptyAndTrimsNewRoleNames() {
        RoleRepository roleRepo = mock(RoleRepository.class);
        RoleController roleCtrl = new RoleController(roleRepo, jwtProvider, roleSeeder);

        Role seededAdmin = new Role();
        org.springframework.test.util.ReflectionTestUtils.setField(seededAdmin, "id", 1L);
        seededAdmin.setTenantId(TENANT_A);
        seededAdmin.setName("SUPER_ADMIN");
        seededAdmin.setSystemRole(true);
        seededAdmin.setPermissions(Set.of(Permission.SUBSCRIPTION_MANAGE.name()));

        when(roleRepo.findByTenantIdOrderBySystemRoleDescNameAsc(TENANT_A))
                .thenReturn(List.of())
                .thenReturn(List.of(seededAdmin));
        when(roleRepo.countUsersWithRole(TENANT_A, "SUPER_ADMIN")).thenReturn(1L);

        List<RoleController.RoleResponse> listed = roleCtrl.list(TOKEN_A);
        verify(roleSeeder).seedDefaultRolesFor(TENANT_A);
        assertEquals(1, listed.size());
        assertEquals("SUPER_ADMIN", listed.get(0).name);

        RoleController.RoleRequest createReq = new RoleController.RoleRequest();
        createReq.setName("  Front Desk  ");
        createReq.setDescription("  Check-in desk  ");
        when(roleRepo.existsByTenantIdAndName(TENANT_A, "Front Desk")).thenReturn(false);
        when(roleRepo.save(any(Role.class))).thenAnswer(inv -> {
            Role r = inv.getArgument(0);
            org.springframework.test.util.ReflectionTestUtils.setField(r, "id", 2L);
            return r;
        });

        RoleController.RoleResponse created = roleCtrl.create(TOKEN_A, createReq);
        assertEquals("Front Desk", created.name);
        assertEquals("Check-in desk", created.description);
    }

    @Test
    void settingsController_readsFeaturesScopedToTenantAndBlocksSelfServiceTipsEdit() {
        TenantFeatureRepository featureRepo = mock(TenantFeatureRepository.class);
        var featureService = new com.yourowncrm.service.impl.TenantFeatureService(featureRepo, auditLogService);
        var settingsCtrl = new SettingsController(tenantRepo, jwtProvider, featureService);

        when(featureRepo.findAllByTenantId(TENANT_A)).thenReturn(List.of());
        Map<String, Object> initial = settingsCtrl.getFeatures(TOKEN_A);
        @SuppressWarnings("unchecked")
        Map<String, Boolean> initialMap = (Map<String, Boolean>) initial.get("features");
        assertEquals(false, initialMap.get("ADD_TIPS"));
        assertEquals(false, initialMap.get("ENABLE_MEMBERSHIP"));
        assertEquals(false, initialMap.get("ENABLE_INSURANCES"));
        assertEquals("SOAP", initial.get("visitNoteType"));

        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> settingsCtrl.updateFeature(TOKEN_A, "ADD_TIPS", Map.of("enabled", true)));
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> settingsCtrl.updateFeature(TOKEN_A, "ENABLE_MEMBERSHIP", Map.of("enabled", true)));
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> settingsCtrl.updateFeature(TOKEN_A, "ENABLE_INSURANCES", Map.of("enabled", true)));

        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> reminderAdminController.updateSmsSettings(TOKEN_A, Map.of("smsEnabled", true)));

        // Practice logo validation and persistence scoped to tenant
        Tenant tenant = new Tenant();
        tenant.setId(TENANT_A);
        tenant.setName("Clinic A");
        when(tenantRepo.findById(TENANT_A)).thenReturn(Optional.of(tenant));
        when(tenantRepo.save(any(Tenant.class))).thenAnswer(inv -> inv.getArgument(0));

        assertThrows(BusinessException.class, () -> settingsCtrl.updateSettings(
                TOKEN_A, Map.of("practiceLogo", "data:image/svg+xml;base64,PHN2Zz4=")));
        // Reject disguised non-PNG content carrying a PNG data URI prefix
        assertThrows(BusinessException.class, () -> settingsCtrl.updateSettings(
                TOKEN_A, Map.of("practiceLogo", "data:image/png;base64,PHNjcmlwdD5hbGVydCgxKTwvc2NyaXB0Pg==")));

        String validPng = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8Xw8AAoMBgQmS3wQAAAAASUVORK5CYII=";
        Map<String, Object> savedSettings = settingsCtrl.updateSettings(
                TOKEN_A, Map.of("practiceLogo", validPng));
        assertEquals(validPng, savedSettings.get("practiceLogo"));

        // Verify PublicController returns practiceLogo for login page branding
        tenant.setSlug("clinic-a");
        tenant.setLogoUrl(validPng);
        when(tenantRepo.findBySlug("clinic-a")).thenReturn(Optional.of(tenant));
        var publicCtrl = new PublicController(tenantRepo);
        Map<String, Object> pubRes = publicCtrl.getPracticeName("clinic-a");
        assertEquals("Clinic A", pubRes.get("practiceName"));
        assertEquals(validPng, pubRes.get("practiceLogo"));
    }

    @Test
    void insuranceController_enforcesFeatureFlagPlanTypesTenantIsolationAndDeleteGuard() {
        InsuranceRepository insRepo = mock(InsuranceRepository.class);
        CustomerInsuranceRepository custInsRepo = mock(CustomerInsuranceRepository.class);
        TenantFeatureRepository featureRepo = mock(TenantFeatureRepository.class);
        var featureService = new com.yourowncrm.service.impl.TenantFeatureService(featureRepo, auditLogService);
        var insCtrl = new InsuranceController(insRepo, custInsRepo, featureService, jwtProvider, auditLogService);

        when(featureRepo.findByTenantIdAndFeatureKey(TENANT_A, com.yourowncrm.model.enums.TenantFeatureKey.ENABLE_INSURANCES.name()))
                .thenReturn(Optional.empty());
        assertThrows(BusinessException.class,
                () -> insCtrl.list(TOKEN_A, false, ""));

        TenantFeature enabledFeature = new TenantFeature();
        enabledFeature.setTenantId(TENANT_A);
        enabledFeature.setFeatureKey(com.yourowncrm.model.enums.TenantFeatureKey.ENABLE_INSURANCES.name());
        enabledFeature.setEnabled(true);
        when(featureRepo.findByTenantIdAndFeatureKey(TENANT_A, com.yourowncrm.model.enums.TenantFeatureKey.ENABLE_INSURANCES.name()))
                .thenReturn(Optional.of(enabledFeature));

        InsuranceController.InsuranceRequest badPlanReq = new InsuranceController.InsuranceRequest();
        badPlanReq.setName("Acme Health");
        badPlanReq.setPlanType("XX");
        assertThrows(BusinessException.class, () -> insCtrl.create(TOKEN_A, badPlanReq));

        InsuranceController.InsuranceRequest validReq = new InsuranceController.InsuranceRequest();
        validReq.setName("Blue Shield");
        validReq.setAddress1("100 Main St");
        validReq.setCity("Austin");
        validReq.setState("TX");
        validReq.setZip("78701");
        validReq.setPayerId("BS123");
        validReq.setPlanType("mc");
        when(insRepo.save(any(Insurance.class))).thenAnswer(inv -> {
            Insurance saved = inv.getArgument(0);
            org.springframework.test.util.ReflectionTestUtils.setField(saved, "id", 10L);
            return saved;
        });

        var createdResp = insCtrl.create(TOKEN_A, validReq);
        assertEquals(TENANT_A, createdResp.getBody().getTenantId());
        assertEquals("MC", createdResp.getBody().getPlanType());
        assertEquals("BS123", createdResp.getBody().getPayerId());

        when(insRepo.findByIdAndTenantId(999L, TENANT_A)).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, () -> insCtrl.update(TOKEN_A, 999L, validReq));

        Insurance existing = new Insurance();
        existing.setTenantId(TENANT_A);
        existing.setName("Blue Shield");
        existing.setPlanType("MC");
        org.springframework.test.util.ReflectionTestUtils.setField(existing, "id", 10L);
        when(insRepo.findByIdAndTenantId(10L, TENANT_A)).thenReturn(Optional.of(existing));
        when(custInsRepo.existsByTenantIdAndInsuranceId(TENANT_A, 10L)).thenReturn(true);
        assertThrows(BusinessException.class, () -> insCtrl.delete(TOKEN_A, 10L));
    }

    @Test
    void customerController_subscriberInsurancesEnforceTenantAndValidation() {
        CustomerInsuranceRepository custInsRepo = mock(CustomerInsuranceRepository.class);
        InsuranceRepository insRepo = mock(InsuranceRepository.class);
        TenantFeatureRepository featureRepo = mock(TenantFeatureRepository.class);
        var featureService = new com.yourowncrm.service.impl.TenantFeatureService(featureRepo, auditLogService);
        var ctrl = new CustomerController(
                customerRepo, pictureRepo, jwtProvider, auditLogService,
                tenantEmailSettingsService, tenantSmsSettingsService,
                custInsRepo, insRepo, featureService);

        TenantFeature enabledFeature = new TenantFeature();
        enabledFeature.setTenantId(TENANT_A);
        enabledFeature.setFeatureKey(com.yourowncrm.model.enums.TenantFeatureKey.ENABLE_INSURANCES.name());
        enabledFeature.setEnabled(true);
        when(featureRepo.findByTenantIdAndFeatureKey(TENANT_A, com.yourowncrm.model.enums.TenantFeatureKey.ENABLE_INSURANCES.name()))
                .thenReturn(Optional.of(enabledFeature));

        Customer cust = new Customer();
        cust.setId(5L);
        cust.setTenantId(TENANT_A);
        when(customerRepo.findByIdAndTenantId(5L, TENANT_A)).thenReturn(Optional.of(cust));

        Insurance ins = new Insurance();
        ins.setTenantId(TENANT_A);
        ins.setName("Aetna");
        ins.setPayerId("AET1");
        ins.setPlanType("CI");
        org.springframework.test.util.ReflectionTestUtils.setField(ins, "id", 20L);
        when(insRepo.findByIdAndTenantId(20L, TENANT_A)).thenReturn(Optional.of(ins));

        CustomerController.CustomerInsuranceRequest badDates = new CustomerController.CustomerInsuranceRequest();
        badDates.setInsuranceId(20L);
        badDates.setSubscriberId("SUB-1");
        badDates.setCoverageStartDate(java.time.LocalDate.of(2026, 6, 1));
        badDates.setCoverageEndDate(java.time.LocalDate.of(2026, 5, 1));
        assertThrows(BusinessException.class, () -> ctrl.addInsurance(TOKEN_A, 5L, badDates));

        CustomerController.CustomerInsuranceRequest valid = new CustomerController.CustomerInsuranceRequest();
        valid.setInsuranceId(20L);
        valid.setSubscriberId("SUB-100");
        valid.setGroupId("GRP-9");
        valid.setCoverageStartDate(java.time.LocalDate.of(2026, 1, 1));
        valid.setCoverageEndDate(java.time.LocalDate.of(2026, 12, 31));
        valid.setCopay(new java.math.BigDecimal("25"));
        when(custInsRepo.save(any(CustomerInsurance.class))).thenAnswer(inv -> {
            CustomerInsurance ci = inv.getArgument(0);
            org.springframework.test.util.ReflectionTestUtils.setField(ci, "id", 77L);
            return ci;
        });

        var resp = ctrl.addInsurance(TOKEN_A, 5L, valid);
        assertEquals(77L, resp.getBody().get("id"));
        assertEquals("Aetna", resp.getBody().get("insuranceName"));
        assertEquals("CI", resp.getBody().get("planType"));
        assertEquals("SUB-100", resp.getBody().get("subscriberId"));
        assertEquals(new java.math.BigDecimal("25.00"), resp.getBody().get("copay"));

        when(customerRepo.findByIdAndTenantId(888L, TENANT_A)).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, () -> ctrl.listInsurances(TOKEN_A, 888L));
    }

    @Test
    void customerController_persistsConsentAndInactiveDatesAndCapturesUserInAuditLogs() {
        Customer existing = new Customer();
        existing.setId(12L);
        existing.setTenantId(TENANT_A);
        existing.setFirstName("Jane");
        existing.setLastName("Doe");
        existing.setPhone("555-0100");
        existing.setActive(true);
        existing.setConsentOnFile(false);

        when(customerRepo.findByIdAndTenantId(12L, TENANT_A)).thenReturn(Optional.of(existing));
        when(customerRepo.save(any(Customer.class))).thenAnswer(inv -> inv.getArgument(0));

        CustomerUpdateRequest req = new CustomerUpdateRequest();
        req.setFirstName("Jane");
        req.setLastName("Doe");
        req.setPhone("555-0100");
        req.setConsentOnFile(true);
        req.setConsentSignedDate(java.time.LocalDate.of(2026, 12, 20));
        req.setActive(false);
        req.setInactiveDate(java.time.LocalDate.of(2026, 12, 25));

        Customer saved = customerController.update(TOKEN_A, 12L, req);

        assertTrue(saved.isConsentOnFile());
        assertEquals(java.time.LocalDate.of(2026, 12, 20), saved.getConsentSignedDate());
        assertFalse(saved.isActive());
        assertEquals(java.time.LocalDate.of(2026, 12, 25), saved.getInactiveDate());
        assertEquals(42L, saved.getUpdatedBy());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> newCap = ArgumentCaptor.forClass(Map.class);
        verify(auditLogService).record(
                eq(TENANT_A), eq("UPDATED"), eq("CUSTOMER"), eq(12L), eq(42L), anyMap(), newCap.capture());
        assertEquals("true", newCap.getValue().get("consentOnFile"));
        assertEquals("2026-12-20", newCap.getValue().get("consentSignedDate"));
        assertEquals("false", newCap.getValue().get("active"));
        assertEquals("2026-12-25", newCap.getValue().get("inactiveDate"));
    }

    @Test
    void appointmentController_clinicalSummaryAggregatesAllergiesAndLastVisit() {
        Customer cust = new Customer();
        cust.setId(5L);
        cust.setTenantId(TENANT_A);
        cust.setAllergies("Penicillin");
        when(customerRepo.findByIdAndTenantId(5L, TENANT_A)).thenReturn(Optional.of(cust));

        Appointment current = new Appointment();
        current.setId(100L);
        current.setTenantId(TENANT_A);
        current.setCustomer(cust);
        current.setApptDate(java.time.LocalDate.of(2026, 12, 21));

        Appointment prior = new Appointment();
        prior.setId(90L);
        prior.setTenantId(TENANT_A);
        prior.setCustomer(cust);
        prior.setApptDate(java.time.LocalDate.of(2026, 12, 14));

        when(apptRepo.findByTenantIdAndCustomerIdOrderByApptDateDescStartTimeDesc(TENANT_A, 5L))
                .thenReturn(List.of(current, prior));

        AppointmentNotes currentNotes = new AppointmentNotes();
        currentNotes.setAppointmentId(100L);
        currentNotes.setTenantId(TENANT_A);
        currentNotes.setCustomerId(5L);
        currentNotes.setChiefComplaint("Today complaint");
        currentNotes.setAllergiesReaction("Penicillin"); // duplicate of profile

        AppointmentNotes priorNotes = new AppointmentNotes();
        priorNotes.setAppointmentId(90L);
        priorNotes.setTenantId(TENANT_A);
        priorNotes.setCustomerId(5L);
        priorNotes.setChiefComplaint("Neck stiffness");
        priorNotes.setAssessment("Cervical strain");
        priorNotes.setTreatment("Manual therapy");
        priorNotes.setAdditionalNotes("Stretching twice daily");
        priorNotes.setAllergiesReaction("Latex");

        when(notesRepo.findByTenantIdAndCustomerIdOrderByIdDesc(TENANT_A, 5L))
                .thenReturn(List.of(currentNotes, priorNotes));
        when(permissionService.has(TENANT_A, 42L, Permission.SCHEDULE_VIEW)).thenReturn(true);

        Map<String, Object> summary = appointmentController.getCustomerClinicalSummary(TOKEN_A, 5L, 100L);

        @SuppressWarnings("unchecked")
        List<Map<String, String>> allergies = (List<Map<String, String>>) summary.get("allergies");
        assertEquals(1, allergies.size());
        assertEquals("Penicillin", allergies.get(0).get("text"));
        assertNotEquals("Patient Profile", allergies.get(0).get("source"));
        assertEquals("Latex", summary.get("latestVisitAllergies"));

        // Reject Chief Complaint exceeding 300 characters to prevent clinical data truncation
        when(permissionService.has(TENANT_A, 42L, Permission.APPOINTMENT_EDIT_ANY)).thenReturn(true);
        when(apptRepo.findByIdAndTenantId(100L, TENANT_A)).thenReturn(Optional.of(current));
        AppointmentNotes oversizedNotes = new AppointmentNotes();
        oversizedNotes.setAppointmentId(100L);
        oversizedNotes.setCustomerId(5L);
        oversizedNotes.setChiefComplaint("x".repeat(301));
        assertThrows(com.yourowncrm.exception.BusinessException.class,
                () -> appointmentController.saveNotes(TOKEN_A, 100L, oversizedNotes));

        // Verify Vitals persistence and server-side BMI formula: 703 * weightLb / (heightIn^2)
        when(notesRepo.findByAppointmentIdAndTenantIdAndCustomerId(100L, TENANT_A, 5L))
                .thenReturn(Optional.of(currentNotes));
        when(notesRepo.save(any(AppointmentNotes.class))).thenAnswer(inv -> inv.getArgument(0));
        AppointmentNotes vitalsReq = new AppointmentNotes();
        vitalsReq.setAppointmentId(100L);
        vitalsReq.setCustomerId(5L);
        vitalsReq.setHeightIn(new java.math.BigDecimal("70"));
        vitalsReq.setWeightLb(new java.math.BigDecimal("160"));
        vitalsReq.setTemperatureF(new java.math.BigDecimal("98.6"));
        vitalsReq.setBloodPressure("120/80");
        vitalsReq.setSo2("98%");
        vitalsReq.setBmi(new java.math.BigDecimal("99.99")); // ignored; computed server-side
        AppointmentNotes savedVitals = appointmentController.saveNotes(TOKEN_A, 100L, vitalsReq);
        assertEquals(new java.math.BigDecimal("22.96"), savedVitals.getBmi());
        assertEquals("120/80", savedVitals.getBloodPressure());
        assertEquals("98%", savedVitals.getSo2());

        // When no visit notes document allergies, fall back to Patient Profile
        when(notesRepo.findByTenantIdAndCustomerIdOrderByIdDesc(TENANT_A, 5L)).thenReturn(List.of());
        Map<String, Object> fallbackSummary = appointmentController.getCustomerClinicalSummary(TOKEN_A, 5L, 100L);
        @SuppressWarnings("unchecked")
        List<Map<String, String>> fallbackAllergies = (List<Map<String, String>>) fallbackSummary.get("allergies");
        assertEquals(1, fallbackAllergies.size());
        assertEquals("Penicillin", fallbackAllergies.get(0).get("text"));
        assertEquals("Patient Profile", fallbackAllergies.get(0).get("source"));

        // Verify Regular Notes reasonForVisit persistence and clinical summary complaint extraction
        AppointmentNotes regularReq = new AppointmentNotes();
        regularReq.setAppointmentId(90L);
        regularReq.setCustomerId(5L);
        regularReq.setNoteType("REGULAR");
        regularReq.setReasonForVisit("Routine follow-up check");
        when(apptRepo.findByIdAndTenantId(90L, TENANT_A)).thenReturn(Optional.of(prior));
        when(notesRepo.findByAppointmentIdAndTenantIdAndCustomerId(90L, TENANT_A, 5L))
                .thenReturn(Optional.of(new AppointmentNotes()));
        AppointmentNotes savedRegular = appointmentController.saveNotes(TOKEN_A, 90L, regularReq);
        assertEquals("REGULAR", savedRegular.getNoteType());
        assertEquals("Routine follow-up check", savedRegular.getReasonForVisit());

        // Verify ICD-10 chronic diagnosis classification helper
        assertTrue(com.yourowncrm.diagnosis.DiagnosisSearchService.isChronicCode("I10", "Essential hypertension", "Essential (primary) hypertension"));
        assertTrue(com.yourowncrm.diagnosis.DiagnosisSearchService.isChronicCode("M545", "Chronic low back pain", "Chronic low back pain"));
        assertFalse(com.yourowncrm.diagnosis.DiagnosisSearchService.isChronicCode("J069", "Acute URI", "Acute upper respiratory infection, unspecified"));

        @SuppressWarnings("unchecked")
        Map<String, Object> lastVisit = (Map<String, Object>) summary.get("lastVisitSummary");
        assertNotNull(lastVisit);
        assertEquals(90L, lastVisit.get("appointmentId"));
        assertEquals("Neck stiffness", lastVisit.get("chiefComplaint"));
        assertEquals("Cervical strain", lastVisit.get("assessment"));
        assertTrue(String.valueOf(lastVisit.get("treatmentPlan")).contains("Manual therapy"));
        assertTrue(String.valueOf(lastVisit.get("treatmentPlan")).contains("Stretching twice daily"));
    }
}
