package com.yourowncrm;

import com.yourowncrm.dto.request.AppointmentRequest;
import com.yourowncrm.dto.request.InvoiceRequest;
import com.yourowncrm.dto.request.PaymentRequest;
import com.yourowncrm.dto.response.InvoiceResponse;
import com.yourowncrm.dto.response.ReportSummary;
import com.yourowncrm.exception.BusinessException;
import com.yourowncrm.exception.ResourceNotFoundException;
import com.yourowncrm.model.*;
import com.yourowncrm.model.enums.EntityType;
import com.yourowncrm.model.enums.InvoiceStatus;
import com.yourowncrm.model.enums.PaymentMethod;
import com.yourowncrm.model.enums.TenantFeatureKey;
import com.yourowncrm.model.enums.UserRole;
import com.yourowncrm.repository.*;
import com.yourowncrm.service.impl.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TenantIsolationServiceTest {

        private static final UUID TENANT_A = UUID.fromString("11111111-1111-1111-1111-111111111111");
        private static final UUID TENANT_B = UUID.fromString("22222222-2222-2222-2222-222222222222");

        @Mock
        private AppointmentRepository appointmentRepo;
        @Mock
        private ResourceRepository resourceRepo;
        @Mock
        private UserRepository userRepo;
        @Mock
        private VisitStatusRepository statusRepo;
        @Mock
        private VisitTypeRepository visitTypeRepo;
        @Mock
        private LocationRepository locationRepo;
        @Mock
        private CustomerRepository customerRepo;
        @Mock
        private ResourceScheduleRepository scheduleRepo;
        @Mock
        private ApptChargeRepository apptChargeRepo;
        @Mock
        private AuditLogService auditLogService;

        @InjectMocks
        private AppointmentServiceImpl appointmentService;

        @Mock
        private InvoiceRepository invoiceRepo;
        @Mock
        private PaymentRepository paymentRepo;
        @Mock
        private ChargeCodeRepository chargeCodeRepo;
        @Mock
        private RefundRepository refundRepo;
        @Mock
        private DiscountCodeRepository discountCodeRepo;
        @Mock
        private TenantFeatureService tenantFeatureService;

        @InjectMocks
        private BillingServiceImpl billingService;

        @InjectMocks
        private ResourceServiceImpl resourceService;
        @InjectMocks
        private VisitTypeServiceImpl visitTypeService;
        @InjectMocks
        private LocationServiceImpl locationService;

        @Mock
        private TenantRepository tenantRepo;
        @Mock
        private RoleRepository roleRepo;
        @Mock
        private PasswordEncoder passwordEncoder;
        @InjectMocks
        private UserServiceImpl userService;

        @Mock
        private ReminderTemplateRepository reminderTemplateRepo;
        @Mock
        private EmailService emailService;
        @InjectMocks
        private ReminderSchedulerService reminderSchedulerService;

        @Mock
        private TenantStripeSettingsRepository stripeSettingsRepo;
        @Mock
        private com.yourowncrm.service.impl.GoogleCloudKmsService kmsService;
        @Mock
        private org.springframework.core.env.Environment springEnv;
        @InjectMocks
        private TenantStripeSettingsService tenantStripeSettingsService;

        @AfterEach
        void clearSecurityContext() {
                SecurityContextHolder.clearContext();
        }

        // ── Appointments ─────────────────────────────────────────────────────────

        @Test
        void appointmentCreate_rejectsCrossTenantCustomer() {
                AppointmentRequest req = validApptRequest();
                when(customerRepo.findByIdAndTenantId(req.getCustomerId(), TENANT_A)).thenReturn(Optional.empty());

                assertThrows(ResourceNotFoundException.class,
                                () -> appointmentService.create(TENANT_A, 1L, req));
                verify(appointmentRepo, never()).save(any());
        }

        @Test
        void appointmentCreate_rejectsCrossTenantResource() {
                AppointmentRequest req = validApptRequest();
                req.setResourceId(99L);
                when(customerRepo.findByIdAndTenantId(req.getCustomerId(), TENANT_A))
                                .thenReturn(Optional.of(customer(TENANT_A, 10L)));
                when(resourceRepo.findByIdAndTenantId(99L, TENANT_A)).thenReturn(Optional.empty());

                assertThrows(ResourceNotFoundException.class,
                                () -> appointmentService.create(TENANT_A, 1L, req));
                verify(appointmentRepo, never()).save(any());
        }

        @Test
        void appointmentCreate_rejectsCrossTenantStaffLocationVisitTypeAndStatus() {
                AppointmentRequest req = validApptRequest();
                req.setResourceId(20L);
                req.setStaffResourceId(30L);
                req.setStaffId(40L);
                req.setLocationId(50L);
                req.setVisitTypeId(60L);

                when(customerRepo.findByIdAndTenantId(10L, TENANT_A)).thenReturn(Optional.of(customer(TENANT_A, 10L)));
                when(resourceRepo.findByIdAndTenantId(20L, TENANT_A)).thenReturn(Optional.of(resource(TENANT_A, 20L)));
                when(userRepo.findByIdAndTenantId(30L, TENANT_A))
                                .thenReturn(Optional.of(user(TENANT_A, 30L, UserRole.STAFF)));
                when(userRepo.findByIdAndTenantId(40L, TENANT_A)).thenReturn(Optional.empty());

                assertThrows(ResourceNotFoundException.class,
                                () -> appointmentService.create(TENANT_A, 1L, req));

                when(userRepo.findByIdAndTenantId(40L, TENANT_A))
                                .thenReturn(Optional.of(user(TENANT_A, 40L, UserRole.STAFF)));
                when(locationRepo.findByIdAndTenantId(50L, TENANT_A)).thenReturn(Optional.empty());
                assertThrows(ResourceNotFoundException.class,
                                () -> appointmentService.create(TENANT_A, 1L, req));

                when(locationRepo.findByIdAndTenantId(50L, TENANT_A)).thenReturn(Optional.of(location(TENANT_A, 50L)));
                when(visitTypeRepo.findByIdAndTenantId(60L, TENANT_A)).thenReturn(Optional.empty());
                assertThrows(ResourceNotFoundException.class,
                                () -> appointmentService.create(TENANT_A, 1L, req));

                when(visitTypeRepo.findByIdAndTenantId(60L, TENANT_A))
                                .thenReturn(Optional.of(visitType(TENANT_A, 60L)));
                when(statusRepo.findByIdAndTenantId(70L, TENANT_A)).thenReturn(Optional.empty());
                assertThrows(ResourceNotFoundException.class,
                                () -> appointmentService.create(TENANT_A, 1L, req));

                verify(appointmentRepo, never()).save(any());
        }

        @Test
        void appointmentCreate_usesTenantScopedScheduleConflictAndChargeDeletionQueries() {
                AppointmentRequest req = validApptRequest();
                req.setResourceId(20L);
                req.setVisitTypeId(60L);

                when(scheduleRepo.findEffectiveSchedules(eq(TENANT_A), eq(EntityType.RESOURCE), eq(20L),
                                any(DayOfWeek.class), eq(req.getApptDate()))).thenReturn(List.of());
                when(appointmentRepo.findConflictingByResource(eq(TENANT_A), eq(20L), eq(req.getApptDate()),
                                eq(req.getStartTime()), eq(req.getEndTime()), eq(-1L))).thenReturn(List.of());
                when(appointmentRepo.findActiveByCustomerAndDate(eq(TENANT_A), eq(10L), eq(req.getApptDate()), eq(-1L)))
                                .thenReturn(List.of());

                when(customerRepo.findByIdAndTenantId(10L, TENANT_A)).thenReturn(Optional.of(customer(TENANT_A, 10L)));
                when(resourceRepo.findByIdAndTenantId(20L, TENANT_A)).thenReturn(Optional.of(resource(TENANT_A, 20L)));
                VisitType vt = visitType(TENANT_A, 60L);
                when(visitTypeRepo.findByIdAndTenantId(60L, TENANT_A)).thenReturn(Optional.of(vt));
                VisitStatus vs = visitStatus(TENANT_A, 70L);
                when(statusRepo.findByIdAndTenantId(70L, TENANT_A)).thenReturn(Optional.of(vs));
                when(userRepo.findByIdAndTenantId(1L, TENANT_A))
                                .thenReturn(Optional.of(user(TENANT_A, 1L, UserRole.MANAGER)));
                when(appointmentRepo.save(any(Appointment.class))).thenAnswer(inv -> {
                        Appointment saved = inv.getArgument(0);
                        saved.setId(500L);
                        return saved;
                });

                appointmentService.create(TENANT_A, 1L, req);

                verify(scheduleRepo).findEffectiveSchedules(eq(TENANT_A), eq(EntityType.RESOURCE), eq(20L),
                                any(DayOfWeek.class), eq(req.getApptDate()));
                verify(appointmentRepo).findConflictingByResource(eq(TENANT_A), eq(20L), eq(req.getApptDate()),
                                eq(req.getStartTime()), eq(req.getEndTime()), eq(-1L));
                verify(apptChargeRepo).deleteByAppointmentIdAndTenantIdAndSource(500L, TENANT_A, "VISIT_TYPE");
                verify(auditLogService).record(eq(TENANT_A), eq("CREATED"), eq("APPOINTMENT"), eq(500L), eq(1L),
                                isNull(),
                                anyMap());
        }

        @Test
        void appointmentCreate_rejectsInactiveCustomer() {
                AppointmentRequest req = validApptRequest();
                Customer inactive = customer(TENANT_A, 10L);
                inactive.setActive(false);
                when(customerRepo.findByIdAndTenantId(10L, TENANT_A)).thenReturn(Optional.of(inactive));

                BusinessException ex = assertThrows(BusinessException.class,
                                () -> appointmentService.create(TENANT_A, 1L, req));
                assertTrue(ex.getMessage().contains("inactive"));
                verify(appointmentRepo, never()).save(any());
        }

        @Test
        void appointmentUpdateAndCancel_recordAuditLogs() {
                Customer cust = customer(TENANT_A, 10L);
                VisitStatus booked = visitStatus(TENANT_A, 70L);
                VisitStatus checkedIn = visitStatus(TENANT_A, 71L);
                checkedIn.setName("Checked In");
                VisitStatus cancelled = visitStatus(TENANT_A, 72L);
                cancelled.setName("Cancelled");
                cancelled.setTerminal(true);
                cancelled.setChargeable(false);

                Appointment existing = new Appointment();
                existing.setId(500L);
                existing.setTenantId(TENANT_A);
                existing.setCustomer(cust);
                existing.setVisitStatus(booked);
                existing.setApptDate(LocalDate.of(2026, 12, 1));
                existing.setStartTime(LocalTime.of(9, 0));
                existing.setEndTime(LocalTime.of(9, 30));

                AppointmentRequest req = validApptRequest();
                req.setVisitStatusId(71L);
                req.setNotes("Rescheduled");

                when(appointmentRepo.findByIdAndTenantId(500L, TENANT_A)).thenReturn(Optional.of(existing));
                when(appointmentRepo.findActiveByCustomerAndDate(eq(TENANT_A), eq(10L), eq(req.getApptDate()), eq(-1L)))
                                .thenReturn(List.of());
                when(customerRepo.findByIdAndTenantId(10L, TENANT_A)).thenReturn(Optional.of(cust));
                when(statusRepo.findByIdAndTenantId(71L, TENANT_A)).thenReturn(Optional.of(checkedIn));
                when(appointmentRepo.save(any(Appointment.class))).thenAnswer(inv -> inv.getArgument(0));

                appointmentService.update(TENANT_A, 500L, 2L, req);
                verify(auditLogService).record(eq(TENANT_A), eq("UPDATED"), eq("APPOINTMENT"), eq(500L), eq(2L),
                                anyMap(),
                                anyMap());

                when(statusRepo.findByTenantIdAndNameIgnoreCase(TENANT_A, "Cancelled"))
                                .thenReturn(Optional.of(cancelled));
                appointmentService.cancel(TENANT_A, 500L, 3L);
                assertEquals(3L, existing.getDeletedBy());
                assertNotNull(existing.getDeletedAt());
                verify(auditLogService).record(eq(TENANT_A), eq("DELETED"), eq("APPOINTMENT"), eq(500L), eq(3L),
                                anyMap(),
                                anyMap());
        }

        @Test
        void appointmentUpdate_ignoresEquivalentChargeAmountScaleDifference() {
                Customer cust = customer(TENANT_A, 10L);
                VisitStatus booked = visitStatus(TENANT_A, 70L);

                AppointmentRequest req = validApptRequest();
                req.setChargeAmount(new BigDecimal("100"));

                Appointment existing = new Appointment();
                existing.setId(501L);
                existing.setTenantId(TENANT_A);
                existing.setCustomer(cust);
                existing.setVisitStatus(booked);
                existing.setApptDate(req.getApptDate());
                existing.setStartTime(req.getStartTime());
                existing.setEndTime(req.getEndTime());
                existing.setChargeAmount(new BigDecimal("100.00"));

                when(appointmentRepo.findByIdAndTenantId(501L, TENANT_A)).thenReturn(Optional.of(existing));
                when(appointmentRepo.findActiveByCustomerAndDate(eq(TENANT_A), eq(10L), eq(req.getApptDate()), eq(-1L)))
                                .thenReturn(List.of());
                when(customerRepo.findByIdAndTenantId(10L, TENANT_A)).thenReturn(Optional.of(cust));
                when(statusRepo.findByIdAndTenantId(70L, TENANT_A)).thenReturn(Optional.of(booked));
                when(appointmentRepo.save(any(Appointment.class))).thenAnswer(inv -> inv.getArgument(0));

                appointmentService.update(TENANT_A, 501L, 2L, req);

                assertEquals(new BigDecimal("100.00"), existing.getChargeAmount());
                verify(auditLogService, never()).record(any(), any(), any(), any(), any(), any(), any());
        }

        @Test
        void appointmentUpdate_rejectsChangingCustomerOnSavedAppointment() {
                Customer cust = customer(TENANT_A, 10L);
                VisitStatus booked = visitStatus(TENANT_A, 70L);

                Appointment existing = new Appointment();
                existing.setId(502L);
                existing.setTenantId(TENANT_A);
                existing.setCustomer(cust);
                existing.setVisitStatus(booked);
                existing.setApptDate(LocalDate.of(2026, 12, 1));
                existing.setStartTime(LocalTime.of(9, 0));
                existing.setEndTime(LocalTime.of(9, 30));

                AppointmentRequest req = validApptRequest();
                req.setCustomerId(99L);

                when(appointmentRepo.findByIdAndTenantId(502L, TENANT_A)).thenReturn(Optional.of(existing));
                when(appointmentRepo.findActiveByCustomerAndDate(eq(TENANT_A), eq(99L), eq(req.getApptDate()), eq(-1L)))
                                .thenReturn(List.of());

                BusinessException ex = assertThrows(BusinessException.class,
                                () -> appointmentService.update(TENANT_A, 502L, 2L, req));
                assertTrue(ex.getMessage().contains("cannot be changed"));
                verify(appointmentRepo, never()).save(any());
        }

        // ── Billing ──────────────────────────────────────────────────────────────

        @Test
        void createInvoice_rejectsCrossTenantCustomerLocationAppointmentAndChargeCode() {
                InvoiceRequest req = validInvoiceRequest();
                Customer cust10 = customer(TENANT_A, 10L);

                // Cross-tenant customer
                when(customerRepo.findByIdAndTenantId(10L, TENANT_A)).thenReturn(Optional.empty());
                assertThrows(ResourceNotFoundException.class, () -> billingService.createInvoice(TENANT_A, req, 1L));

                // Cross-tenant appointment
                when(customerRepo.findByIdAndTenantId(10L, TENANT_A)).thenReturn(Optional.of(cust10));
                when(invoiceRepo.nextInvoiceNumber()).thenReturn(1L);
                when(userRepo.findByIdAndTenantId(1L, TENANT_A)).thenReturn(Optional.empty());
                req.setAppointmentId(77L);
                when(appointmentRepo.findByIdAndTenantIdForUpdate(77L, TENANT_A)).thenReturn(Optional.empty());
                assertThrows(ResourceNotFoundException.class, () -> billingService.createInvoice(TENANT_A, req, 1L));

                // Cross-tenant location
                Appointment appt = new Appointment();
                appt.setId(77L);
                appt.setTenantId(TENANT_A);
                appt.setCustomer(cust10);
                when(appointmentRepo.findByIdAndTenantIdForUpdate(77L, TENANT_A)).thenReturn(Optional.of(appt));
                req.setLocationId(50L);
                when(locationRepo.findByIdAndTenantId(50L, TENANT_A)).thenReturn(Optional.empty());
                assertThrows(ResourceNotFoundException.class, () -> billingService.createInvoice(TENANT_A, req, 1L));

                // Cross-tenant charge code on line item
                when(locationRepo.findByIdAndTenantId(50L, TENANT_A)).thenReturn(Optional.of(location(TENANT_A, 50L)));
                req.getLineItems().get(0).setChargeCodeId(88L);
                when(chargeCodeRepo.findByIdAndTenantId(88L, TENANT_A)).thenReturn(Optional.empty());
                assertThrows(ResourceNotFoundException.class, () -> billingService.createInvoice(TENANT_A, req, 1L));

                verify(invoiceRepo, never()).save(any());
        }

        @Test
        void postPayment_rejectsCrossTenantInvoiceCustomerAppointmentAndOverAllocation() {
                Customer cust10 = customer(TENANT_A, 10L);
                PaymentRequest req = new PaymentRequest();
                req.setCustomerId(10L);
                req.setMethod(PaymentMethod.CARD);
                req.setAmount(new BigDecimal("100.00"));
                req.setInvoiceIds(List.of(900L));

                // Cross-tenant customer
                when(customerRepo.findByIdAndTenantId(10L, TENANT_A)).thenReturn(Optional.empty());
                assertThrows(ResourceNotFoundException.class, () -> billingService.postPayment(TENANT_A, req, 1L));

                // Cross-tenant appointment
                when(customerRepo.findByIdAndTenantId(10L, TENANT_A)).thenReturn(Optional.of(cust10));
                req.setAppointmentId(888L);
                when(appointmentRepo.findByIdAndTenantIdForUpdate(888L, TENANT_A)).thenReturn(Optional.empty());
                assertThrows(ResourceNotFoundException.class, () -> billingService.postPayment(TENANT_A, req, 1L));

                // Cross-tenant invoice
                req.setAppointmentId(null);
                when(invoiceRepo.findByIdAndTenantIdForUpdate(900L, TENANT_A)).thenReturn(Optional.empty());
                assertThrows(ResourceNotFoundException.class, () -> billingService.postPayment(TENANT_A, req, 1L));

                // Over-allocation check
                Invoice inv = invoice(TENANT_A, 900L, new BigDecimal("100.00"), BigDecimal.ZERO);
                inv.setCustomer(cust10);
                req.setAllocation(Map.of(900L, new BigDecimal("150.00")));
                when(invoiceRepo.findByIdAndTenantIdForUpdate(900L, TENANT_A)).thenReturn(Optional.of(inv));
                when(paymentRepo.nextPaymentNumber()).thenReturn(1L);
                when(userRepo.findByIdAndTenantId(1L, TENANT_A)).thenReturn(Optional.empty());
                assertThrows(BusinessException.class, () -> billingService.postPayment(TENANT_A, req, 1L));

                verify(paymentRepo, never()).save(any());
        }

        @Test
        void getPayments_withoutDateBoundsReturnsAllTenantPaymentsAndSupportsOpenEndedToDate() {
                when(paymentRepo.findByTenantIdOrderByPaymentDateDesc(TENANT_A)).thenReturn(List.of());
                billingService.getPayments(TENANT_A, null, null, null);
                verify(paymentRepo).findByTenantIdOrderByPaymentDateDesc(TENANT_A);

                LocalDate to = LocalDate.of(2026, 11, 29);
                when(paymentRepo.findByDateRange(TENANT_A, LocalDate.of(1900, 1, 1), to)).thenReturn(List.of());
                billingService.getPayments(TENANT_A, null, null, to);
                verify(paymentRepo).findByDateRange(TENANT_A, LocalDate.of(1900, 1, 1), to);
        }

        @Test
        void invoiceAndPaymentMutations_recordAuditLogsIncludingVoid() {
                Customer cust = customer(TENANT_A, 10L);
                InvoiceRequest req = validInvoiceRequest();

                when(customerRepo.findByIdAndTenantId(10L, TENANT_A)).thenReturn(Optional.of(cust));
                when(invoiceRepo.nextInvoiceNumber()).thenReturn(12L);
                when(userRepo.findByIdAndTenantId(1L, TENANT_A))
                                .thenReturn(Optional.of(user(TENANT_A, 1L, UserRole.MANAGER)));
                when(invoiceRepo.save(any(Invoice.class))).thenAnswer(inv -> {
                        Invoice saved = inv.getArgument(0);
                        if (saved.getId() == null)
                                saved.setId(300L);
                        return saved;
                });

                billingService.createInvoice(TENANT_A, req, 1L);
                verify(auditLogService).record(eq(TENANT_A), eq("CREATED"), eq("INVOICE"), eq(300L), eq(1L), isNull(),
                                anyMap());

                Invoice existingInv = invoice(TENANT_A, 300L, new BigDecimal("100.00"), BigDecimal.ZERO);
                existingInv.setCustomer(cust);
                existingInv.setInvoiceNumber("INV-00012");
                existingInv.setStatus(InvoiceStatus.ISSUED);
                when(invoiceRepo.findByIdAndTenantIdForUpdate(300L, TENANT_A)).thenReturn(Optional.of(existingInv));

                InvoiceRequest editReq = validInvoiceRequest();
                editReq.setNotes("Updated note");
                billingService.updateInvoice(TENANT_A, 300L, editReq, 2L);
                verify(auditLogService).record(eq(TENANT_A), eq("UPDATED"), eq("INVOICE"), eq(300L), eq(2L), anyMap(),
                                anyMap());

                billingService.voidInvoice(TENANT_A, 300L, 3L);
                assertEquals(InvoiceStatus.VOID, existingInv.getStatus());
                verify(auditLogService).record(eq(TENANT_A), eq("DELETED"), eq("INVOICE"), eq(300L), eq(3L), anyMap(),
                                anyMap());

                PaymentRequest payReq = new PaymentRequest();
                payReq.setCustomerId(10L);
                payReq.setMethod(PaymentMethod.CASH);
                payReq.setAmount(new BigDecimal("50.00"));
                when(paymentRepo.nextPaymentNumber()).thenReturn(7L);
                when(paymentRepo.save(any(Payment.class))).thenAnswer(inv -> {
                        Payment saved = inv.getArgument(0);
                        if (saved.getId() == null)
                                saved.setId(400L);
                        return saved;
                });

                billingService.postPayment(TENANT_A, payReq, 4L);
                verify(auditLogService).record(eq(TENANT_A), eq("CREATED"), eq("PAYMENT"), eq(400L), eq(4L), isNull(),
                                anyMap());
        }

        @Test
        void invoiceDiscountCode_clampsFlatDiscountNeverNegativeAndPaymentPropagatesDiscountToInvoice() {
                Customer cust = customer(TENANT_A, 10L);

                DiscountCode bigFlat = new DiscountCode();
                bigFlat.setId(88L);
                bigFlat.setTenantId(TENANT_A);
                bigFlat.setCode("SAVE150");
                bigFlat.setDescription("$150 off");
                bigFlat.setDiscountType("FLAT");
                bigFlat.setDiscountValue(new BigDecimal("150.00"));
                bigFlat.setActive(true);

                InvoiceRequest req = validInvoiceRequest(); // gross = 100.00
                req.setDiscountCodeId(88L);

                when(customerRepo.findByIdAndTenantId(10L, TENANT_A)).thenReturn(Optional.of(cust));
                when(discountCodeRepo.findByIdAndTenantId(88L, TENANT_A)).thenReturn(Optional.of(bigFlat));
                when(invoiceRepo.nextInvoiceNumber()).thenReturn(21L);
                when(userRepo.findByIdAndTenantId(1L, TENANT_A)).thenReturn(Optional.empty());
                when(invoiceRepo.save(any(Invoice.class))).thenAnswer(inv -> {
                        Invoice saved = inv.getArgument(0);
                        if (saved.getId() == null)
                                saved.setId(301L);
                        return saved;
                });

                var invResp = billingService.createInvoice(TENANT_A, req, 1L);
                assertEquals(new BigDecimal("100.00"), invResp.getGrossAmount());
                assertEquals(new BigDecimal("0.00"), invResp.getNetAmount());
                assertEquals(new BigDecimal("100.00"), invResp.getDiscountAmount());
                assertEquals("SAVE150", invResp.getDiscountCode());

                // Now test payment discount propagation (custom adjusted flat $20 discount +
                // $50 payment -> $30 balance)
                Invoice inv = new Invoice();
                inv.setId(302L);
                inv.setTenantId(TENANT_A);
                inv.setInvoiceNumber("INV-0022");
                inv.setCustomer(cust);
                inv.setStatus(InvoiceStatus.ISSUED);
                InvoiceLineItem li = new InvoiceLineItem();
                li.setDescription("Facial");
                li.setQuantity(BigDecimal.ONE);
                li.setUnitPrice(new BigDecimal("100.00"));
                inv.setLineItems(new ArrayList<>(List.of(li)));
                inv.setGrossAmount(new BigDecimal("100.00"));
                inv.setNetAmount(new BigDecimal("100.00"));
                inv.setPaidAmount(BigDecimal.ZERO);

                DiscountCode dcPct = new DiscountCode();
                dcPct.setId(89L);
                dcPct.setTenantId(TENANT_A);
                dcPct.setCode("VIP25");
                dcPct.setDescription("VIP Discount");
                dcPct.setDiscountType("PCT");
                dcPct.setDiscountValue(new BigDecimal("25.00"));

                PaymentRequest payReq = new PaymentRequest();
                payReq.setCustomerId(10L);
                payReq.setInvoiceIds(List.of(302L));
                payReq.setMethod(PaymentMethod.CARD);
                payReq.setAmount(new BigDecimal("50.00"));
                payReq.setDiscountCodeId(89L);
                payReq.setDiscountType("PCT");
                payReq.setDiscountValue(new BigDecimal("20.00")); // user adjusted from 25% to 20%

                when(discountCodeRepo.findByIdAndTenantId(89L, TENANT_A)).thenReturn(Optional.of(dcPct));
                when(invoiceRepo.findByIdAndTenantIdForUpdate(302L, TENANT_A)).thenReturn(Optional.of(inv));
                when(paymentRepo.nextPaymentNumber()).thenReturn(9L);
                when(paymentRepo.save(any(Payment.class))).thenAnswer(invArg -> invArg.getArgument(0));

                billingService.postPayment(TENANT_A, payReq, 2L);

                assertEquals("VIP25", inv.getDiscountCode());
                assertEquals("PCT", inv.getDiscountType());
                assertEquals(new BigDecimal("20.00"), inv.getDiscountValue());
                assertEquals(new BigDecimal("80.00"), inv.getNetAmount());
                assertEquals(new BigDecimal("50.00"), inv.getPaidAmount());
                assertEquals(InvoiceStatus.PARTIAL, inv.getStatus());
        }

        // ── Resources, VisitTypes, Locations, Users, Reminders ───────────────────

        @Test
        void resourceAndVisitTypeAndLocation_rejectCrossTenantReferences() {
                when(locationRepo.findByIdAndTenantId(99L, TENANT_A)).thenReturn(Optional.empty());
                assertThrows(ResourceNotFoundException.class,
                                () -> resourceService.create(TENANT_A, Map.of("locationId", 99L, "name", "Room 1")));

                when(chargeCodeRepo.findByIdAndTenantId(99L, TENANT_A)).thenReturn(Optional.empty());
                assertThrows(ResourceNotFoundException.class,
                                () -> visitTypeService.create(TENANT_A, Map.of("name", "Facial", "chargeCodeId", 99L)));

                when(locationRepo.findByIdAndTenantId(99L, TENANT_A)).thenReturn(Optional.empty());
                assertThrows(ResourceNotFoundException.class, () -> locationService.getById(TENANT_A, 99L));
        }

        @Test
        void userService_rejectsCrossTenantLocationAndSuperAdminEscalationByManager() {
                Tenant tenant = new Tenant();
                tenant.setId(TENANT_A);
                tenant.setMinPasswordLength(6);
                when(tenantRepo.findById(TENANT_A)).thenReturn(Optional.of(tenant));

                SecurityContextHolder.getContext().setAuthentication(
                                new UsernamePasswordAuthenticationToken("mgr", null,
                                                List.of(new SimpleGrantedAuthority("ROLE_MANAGER"),
                                                                new SimpleGrantedAuthority("USER_CREATE"))));

                Map<String, Object> escalateReq = new HashMap<>();
                escalateReq.put("username", "evil");
                escalateReq.put("password", "secret123");
                escalateReq.put("firstName", "Evil");
                escalateReq.put("lastName", "User");
                escalateReq.put("role", "SUPER_ADMIN");

                assertThrows(AccessDeniedException.class, () -> userService.create(TENANT_A, escalateReq));

                Map<String, Object> crossLocReq = new HashMap<>();
                crossLocReq.put("username", "staff2");
                crossLocReq.put("password", "secret123");
                crossLocReq.put("firstName", "Staff");
                crossLocReq.put("lastName", "Two");
                crossLocReq.put("role", "STAFF");
                crossLocReq.put("locationId", 555L);
                when(locationRepo.findByIdAndTenantId(555L, TENANT_A)).thenReturn(Optional.empty());

                assertThrows(ResourceNotFoundException.class, () -> userService.create(TENANT_A, crossLocReq));
                verify(userRepo, never()).save(any());
        }

        @Test
        void reminderScheduler_manualTriggerOnlyQueriesCallingTenant() {
                Tenant tenant = new Tenant();
                tenant.setId(TENANT_A);
                when(tenantRepo.findById(TENANT_A)).thenReturn(Optional.of(tenant));
                when(reminderTemplateRepo.findByTenantId(TENANT_A)).thenReturn(List.of());
                int sent = reminderSchedulerService.checkAndSendRemindersForTenant(TENANT_A);
                assertEquals(0, sent);
                verify(reminderTemplateRepo).findByTenantId(TENANT_A);
                verify(reminderTemplateRepo, never()).findAll();
        }

        @Test
        void tenantStripeSettings_defaultsDisabledInsertsOnSaveAndTogglesExisting() {
                Tenant tenant = new Tenant();
                tenant.setId(TENANT_A);
                tenant.setStripeEnabled(true); // stale flag on tenants when no row exists in tenant_stripe_settings

                final TenantStripeSettings[] stored = new TenantStripeSettings[1];
                when(tenantRepo.findById(TENANT_A)).thenReturn(Optional.of(tenant));
                when(tenantRepo.save(any(Tenant.class))).thenAnswer(inv -> inv.getArgument(0));
                when(stripeSettingsRepo.findById(TENANT_A)).thenAnswer(inv -> Optional.ofNullable(stored[0]));
                when(stripeSettingsRepo.save(any(TenantStripeSettings.class))).thenAnswer(inv -> {
                        stored[0] = inv.getArgument(0);
                        return stored[0];
                });

                // No row in tenant_stripe_settings -> enabled is false by default
                Map<String, Object> initial = tenantStripeSettingsService.status(TENANT_A);
                assertEquals(false, initial.get("enabled"));
                assertEquals(false, initial.get("configured"));

                // Checking box and saving inserts an entry with stripe_enabled = true
                Map<String, Object> enabledResp = tenantStripeSettingsService.setEnabled(TENANT_A, 1L, true);
                assertEquals(true, enabledResp.get("enabled"));
                assertEquals(false, enabledResp.get("configured"));
                assertNotNull(stored[0]);
                assertTrue(stored[0].isStripeEnabled());

                // Unchecking box updates existing entry to stripe_enabled = false
                Map<String, Object> disabledResp = tenantStripeSettingsService.setEnabled(TENANT_A, 1L, false);
                assertEquals(false, disabledResp.get("enabled"));
                assertFalse(stored[0].isStripeEnabled());
        }

        @Test
        void postPayment_rejectsUnverifiedStripeOnlineAndTerminalMethods() {
                PaymentRequest onlineReq = new PaymentRequest();
                onlineReq.setCustomerId(10L);
                onlineReq.setMethod(PaymentMethod.STRIPE_ONLINE);
                onlineReq.setAmount(new java.math.BigDecimal("50.00"));
                assertThrows(BusinessException.class, () -> billingService.postPayment(TENANT_A, onlineReq, 1L));

                PaymentRequest terminalReq = new PaymentRequest();
                terminalReq.setCustomerId(10L);
                terminalReq.setMethod(PaymentMethod.STRIPE_TERMINAL);
                terminalReq.setAmount(new java.math.BigDecimal("50.00"));
                assertThrows(BusinessException.class, () -> billingService.postPayment(TENANT_A, terminalReq, 1L));
                verify(paymentRepo, never()).save(any());
        }

        @Test
        void stripeConnect_recordSucceededIntentSetsTransactionRefAndIdempotent() {
                Customer cust = new Customer();
                cust.setId(10L);
                cust.setTenantId(TENANT_A);
                Invoice inv = new Invoice();
                inv.setId(100L);
                inv.setTenantId(TENANT_A);
                inv.setCustomer(cust);

                com.stripe.model.PaymentIntent pi = new com.stripe.model.PaymentIntent();
                pi.setId("pi_test_123456");
                pi.setAmount(12500L);
                pi.setAmountReceived(12500L);
                pi.setCurrency("usd");
                pi.setMetadata(Map.of(
                                "tenantId", TENANT_A.toString(),
                                "customerId", "10",
                                "invoiceIds", "100",
                                "paymentMethod", "STRIPE_TERMINAL"));

                com.yourowncrm.service.BillingService mockBilling = mock(com.yourowncrm.service.BillingService.class);
                com.yourowncrm.service.payment.StripeConnectService svc = new com.yourowncrm.service.payment.StripeConnectService(
                                tenantRepo, invoiceRepo, appointmentRepo, paymentRepo, tenantStripeSettingsService,
                                mockBilling, tenantFeatureService);

                when(paymentRepo.findByTenantIdAndProcessorPaymentIntentId(TENANT_A, "pi_test_123456"))
                                .thenReturn(Optional.empty());
                when(paymentRepo.findByTenantIdAndReference(TENANT_A, "pi_test_123456"))
                                .thenReturn(Optional.empty())
                                .thenReturn(Optional.of(new Payment()));
                when(invoiceRepo.findByIdAndTenantIdForUpdate(100L, TENANT_A)).thenReturn(Optional.of(inv));
                when(paymentRepo.save(any(Payment.class))).thenAnswer(i -> i.getArgument(0));

                Payment recorded = svc.recordSucceededIntent(TENANT_A, 7L, pi);
                assertEquals("STRIPE_DIRECT", recorded.getProcessor());
                assertEquals("pi_test_123456", recorded.getProcessorPaymentIntentId());
                verify(mockBilling).postPayment(eq(TENANT_A), argThat(r -> r.isStripeVerified()
                                && r.getMethod() == PaymentMethod.STRIPE_TERMINAL
                                && "pi_test_123456".equals(r.getReference())
                                && new java.math.BigDecimal("125.00").compareTo(r.getAmount()) == 0), eq(7L));
        }

        @Test
        void stripeConnect_recordSucceededAppointmentIntentWithoutInvoice() {
                Customer cust = new Customer();
                cust.setId(10L);
                cust.setTenantId(TENANT_A);
                Appointment appt = new Appointment();
                appt.setId(500L);
                appt.setTenantId(TENANT_A);
                appt.setCustomer(cust);

                com.stripe.model.PaymentIntent pi = new com.stripe.model.PaymentIntent();
                pi.setId("pi_appt_789");
                pi.setAmount(8000L);
                pi.setAmountReceived(8000L);
                pi.setCurrency("usd");
                pi.setMetadata(Map.of(
                                "tenantId", TENANT_A.toString(),
                                "customerId", "10",
                                "appointmentId", "500",
                                "paymentMethod", "STRIPE_ONLINE"));

                com.yourowncrm.service.BillingService mockBilling = mock(com.yourowncrm.service.BillingService.class);
                com.yourowncrm.service.payment.StripeConnectService svc = new com.yourowncrm.service.payment.StripeConnectService(
                                tenantRepo, invoiceRepo, appointmentRepo, paymentRepo, tenantStripeSettingsService,
                                mockBilling, tenantFeatureService);

                when(paymentRepo.findByTenantIdAndProcessorPaymentIntentId(TENANT_A, "pi_appt_789"))
                                .thenReturn(Optional.empty());
                when(paymentRepo.findByTenantIdAndReference(TENANT_A, "pi_appt_789"))
                                .thenReturn(Optional.empty())
                                .thenReturn(Optional.of(new Payment()));
                when(appointmentRepo.findByIdAndTenantId(500L, TENANT_A)).thenReturn(Optional.of(appt));
                when(paymentRepo.save(any(Payment.class))).thenAnswer(i -> i.getArgument(0));

                Payment recorded = svc.recordSucceededIntent(TENANT_A, 7L, pi);
                assertEquals("pi_appt_789", recorded.getProcessorPaymentIntentId());
                verify(mockBilling).postPayment(eq(TENANT_A), argThat(r -> r.isStripeVerified()
                                && Long.valueOf(500L).equals(r.getAppointmentId())
                                && r.getInvoiceIds().isEmpty()
                                && r.getMethod() == PaymentMethod.STRIPE_ONLINE
                                && "pi_appt_789".equals(r.getReference())), eq(7L));
        }

        // ── Helpers ──────────────────────────────────────────────────────────────

        private AppointmentRequest validApptRequest() {
                AppointmentRequest req = new AppointmentRequest();
                req.setCustomerId(10L);
                req.setVisitStatusId(70L);
                req.setApptDate(LocalDate.of(2026, 12, 1));
                req.setStartTime(LocalTime.of(10, 0));
                req.setEndTime(LocalTime.of(11, 0));
                req.setAllowOutsideHours(false);
                req.setAllowDoubleBook(false);
                return req;
        }

        private InvoiceRequest validInvoiceRequest() {
                InvoiceRequest.LineItemRequest li = new InvoiceRequest.LineItemRequest();
                li.setDescription("Massage");
                li.setQuantity(BigDecimal.ONE);
                li.setUnitPrice(new BigDecimal("100.00"));
                InvoiceRequest req = new InvoiceRequest();
                req.setCustomerId(10L);
                req.setLineItems(List.of(li));
                return req;
        }

        private Customer customer(UUID tenantId, Long id) {
                Customer c = new Customer();
                c.setId(id);
                c.setTenantId(tenantId);
                c.setFirstName("Jane");
                c.setLastName("Doe");
                c.setActive(true);
                return c;
        }

        private Resource resource(UUID tenantId, Long id) {
                Resource r = new Resource();
                r.setId(id);
                r.setTenantId(tenantId);
                r.setName("Room A");
                r.setActive(true);
                return r;
        }

        private User user(UUID tenantId, Long id, UserRole role) {
                User u = new User();
                u.setId(id);
                u.setTenantId(tenantId);
                u.setFirstName("Staff");
                u.setLastName("Member");
                u.setRole(role);
                u.setActive(true);
                return u;
        }

        private Location location(UUID tenantId, Long id) {
                Location l = new Location();
                l.setId(id);
                l.setTenantId(tenantId);
                l.setName("Main");
                return l;
        }

        private VisitType visitType(UUID tenantId, Long id) {
                VisitType vt = new VisitType();
                vt.setId(id);
                vt.setTenantId(tenantId);
                vt.setName("Facial");
                vt.setDefaultPrice(new BigDecimal("100.00"));
                return vt;
        }

        private VisitStatus visitStatus(UUID tenantId, Long id) {
                VisitStatus vs = new VisitStatus();
                vs.setId(id);
                vs.setTenantId(tenantId);
                vs.setName("Booked");
                vs.setTerminal(false);
                vs.setChargeable(true);
                return vs;
        }

        private Invoice invoice(UUID tenantId, Long id, BigDecimal net, BigDecimal paid) {
                Invoice inv = new Invoice();
                inv.setId(id);
                inv.setTenantId(tenantId);
                inv.setInvoiceNumber("INV-0001");
                inv.setNetAmount(net);
                inv.setPaidAmount(paid);
                inv.setStatus(InvoiceStatus.ISSUED);
                return inv;
        }

        @Test
        void reminderScheduler_filtersAppointmentsByTemplateVisitStatusIncludingTerminal() {
                ReminderTemplateRepository tplRepo = mock(ReminderTemplateRepository.class);
                AppointmentRepository aRepo = mock(AppointmentRepository.class);
                MessageDeliveryRepository dRepo = mock(MessageDeliveryRepository.class);
                TenantRepository tRepo = mock(TenantRepository.class);
                EmailService eSvc = mock(EmailService.class);
                TenantEmailSettingsService emailSettings = mock(TenantEmailSettingsService.class);
                TelnyxSmsService telnyxSmsService = mock(TelnyxSmsService.class);
                TenantSmsSettingsService smsSettings = mock(TenantSmsSettingsService.class);

                ReminderSchedulerService scheduler = new ReminderSchedulerService(
                                tplRepo, aRepo, dRepo, tRepo, eSvc, emailSettings, telnyxSmsService, smsSettings);

                Tenant tenant = new Tenant();
                tenant.setId(TENANT_A);
                tenant.setTimezone("UTC");
                when(emailSettings.isEnabled(TENANT_A)).thenReturn(true);
                when(tRepo.findById(TENANT_A)).thenReturn(Optional.of(tenant));

                VisitStatus cancelled = new VisitStatus();
                cancelled.setId(9L);
                cancelled.setTenantId(TENANT_A);
                cancelled.setName("Cancelled");
                cancelled.setTerminal(true);

                VisitStatus pending = new VisitStatus();
                pending.setId(10L);
                pending.setTenantId(TENANT_A);
                pending.setName("Pending");
                pending.setTerminal(false);

                ReminderTemplate cancelTemplate = new ReminderTemplate();
                cancelTemplate.setId(101L);
                cancelTemplate.setTenantId(TENANT_A);
                cancelTemplate.setName("Cancellation Notice");
                cancelTemplate.setChannel("EMAIL");
                cancelTemplate.setLanguageCode("en");
                cancelTemplate.setSubject("Cancelled");
                cancelTemplate.setBody("Cancelled body");
                cancelTemplate.setTimingValue(48);
                cancelTemplate.setTimingUnit("HOURS");
                cancelTemplate.setVisitStatusId(9L);
                cancelTemplate.setActive(true);

                ReminderTemplate legacyTemplate = new ReminderTemplate();
                legacyTemplate.setId(102L);
                legacyTemplate.setTenantId(TENANT_A);
                legacyTemplate.setName("General Reminder");
                legacyTemplate.setChannel("EMAIL");
                legacyTemplate.setLanguageCode("en");
                legacyTemplate.setSubject("Reminder");
                legacyTemplate.setBody("Reminder body");
                legacyTemplate.setTimingValue(48);
                legacyTemplate.setTimingUnit("HOURS");
                legacyTemplate.setVisitStatusId(null);
                legacyTemplate.setActive(true);

                when(tplRepo.findByTenantId(TENANT_A)).thenReturn(List.of(cancelTemplate, legacyTemplate));

                Customer cust = customer(TENANT_A, 50L);
                cust.setEmail("pat@example.com");
                cust.setOptInEmail(true);

                java.time.ZonedDateTime soon = java.time.ZonedDateTime.now(java.time.ZoneOffset.UTC).plusHours(2);

                Appointment cancelledAppt = new Appointment();
                cancelledAppt.setId(201L);
                cancelledAppt.setTenantId(TENANT_A);
                cancelledAppt.setCustomer(cust);
                cancelledAppt.setVisitStatus(cancelled);
                cancelledAppt.setApptDate(soon.toLocalDate());
                cancelledAppt.setStartTime(soon.toLocalTime());

                Appointment pendingAppt = new Appointment();
                pendingAppt.setId(202L);
                pendingAppt.setTenantId(TENANT_A);
                pendingAppt.setCustomer(cust);
                pendingAppt.setVisitStatus(pending);
                pendingAppt.setApptDate(soon.toLocalDate());
                pendingAppt.setStartTime(soon.toLocalTime());

                when(aRepo.findByDateRange(eq(TENANT_A), any(LocalDate.class), any(LocalDate.class)))
                                .thenReturn(List.of(cancelledAppt, pendingAppt));

                when(dRepo.findForUpdate(eq(TENANT_A), anyLong(), anyLong())).thenAnswer(inv -> {
                        MessageDelivery md = new MessageDelivery();
                        md.setTenantId(inv.getArgument(0));
                        md.setAppointmentId(inv.getArgument(1));
                        md.setTemplateId(inv.getArgument(2));
                        md.setStatus("PENDING");
                        md.setAttemptCount(0);
                        return Optional.of(md);
                });
                when(eSvc.sendReminderEmail(eq(TENANT_A), eq("pat@example.com"), anyString(), anyString(), anyString()))
                                .thenReturn(true);

                int sent = scheduler.checkAndSendRemindersForTenant(TENANT_A);
                assertEquals(2, sent);
                // Cancelled appointment only triggers cancelTemplate (101), not legacyTemplate
                // (102)
                verify(dRepo).findForUpdate(TENANT_A, 201L, 101L);
                verify(dRepo, never()).findForUpdate(TENANT_A, 201L, 102L);
                // Pending appointment only triggers legacyTemplate (102), not cancelTemplate
                // (101)
                verify(dRepo).findForUpdate(TENANT_A, 202L, 102L);
                verify(dRepo, never()).findForUpdate(TENANT_A, 202L, 101L);
        }

        @Test
        void tenantSubdomainResolver_extractsTenantSlugsAndRejectsReservedOrRootHosts() {
                com.yourowncrm.security.TenantSubdomainResolver prodResolver = new com.yourowncrm.security.TenantSubdomainResolver(
                                "busaalcsm.com");
                assertEquals(Optional.of("serenity"),
                                prodResolver.extractSubdomainFromHostname("serenity.busaalcsm.com"));
                assertEquals(Optional.of("demo"), prodResolver.extractSubdomainFromHostname("demo.busaalcsm.com:443"));
                assertTrue(prodResolver.extractSubdomainFromHostname("busaalcsm.com").isEmpty());
                assertTrue(prodResolver.extractSubdomainFromHostname("www.busaalcsm.com").isEmpty());
                assertTrue(prodResolver.extractSubdomainFromHostname("api.busaalcsm.com").isEmpty());
                assertTrue(prodResolver.extractSubdomainFromHostname("a.b.busaalcsm.com").isEmpty());

                com.yourowncrm.security.TenantSubdomainResolver localResolver = new com.yourowncrm.security.TenantSubdomainResolver(
                                "");
                assertEquals(Optional.of("demo"), localResolver.extractSubdomainFromHostname("demo.localhost:4200"));
                assertTrue(localResolver.extractSubdomainFromHostname("localhost:4200").isEmpty());
        }

        @Test
        void userService_preservesPrivilegedRoleForRenamedAdminAndRejectsBlankNames() {
                SecurityContextHolder.getContext().setAuthentication(
                                new UsernamePasswordAuthenticationToken(
                                                "admin",
                                                null,
                                                List.of(new SimpleGrantedAuthority("ROLE_SUPER_ADMIN"))));
                try {
                        User target = new User();
                        target.setId(4L);
                        target.setTenantId(TENANT_A);
                        target.setUsername("admin");
                        target.setFirstName("Admin");
                        target.setLastName("User");
                        target.setRole(UserRole.SUPER_ADMIN);
                        target.setRoleName("Admin");

                        Role customAdmin = new Role();
                        customAdmin.setTenantId(TENANT_A);
                        customAdmin.setName("Admin");
                        customAdmin.setPermissions(Set.of("SUBSCRIPTION_MANAGE", "USER_EDIT"));

                        when(userRepo.findByIdAndTenantId(4L, TENANT_A)).thenReturn(Optional.of(target));
                        when(roleRepo.findByTenantIdAndName(TENANT_A, "Admin")).thenReturn(Optional.of(customAdmin));
                        when(userRepo.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

                        Map<String, Object> req = new HashMap<>();
                        req.put("firstName", "Updated");
                        req.put("lastName", "Admin");
                        req.put("role", "Admin");
                        req.put("locationId", "");

                        User saved = userService.update(TENANT_A, 4L, req);
                        assertEquals(UserRole.SUPER_ADMIN, saved.getRole());
                        assertEquals("Admin", saved.getRoleName());
                        assertNull(saved.getLocation());

                        Map<String, Object> blankFirst = new HashMap<>();
                        blankFirst.put("firstName", "   ");
                        assertThrows(BusinessException.class, () -> userService.update(TENANT_A, 4L, blankFirst));

                        // Cannot deactivate the last active SUPER_ADMIN
                        target.setActive(true);
                        when(userRepo.findByTenantId(TENANT_A)).thenReturn(List.of(target));
                        Map<String, Object> deactivateLast = new HashMap<>();
                        deactivateLast.put("active", false);
                        assertThrows(BusinessException.class, () -> userService.update(TENANT_A, 4L, deactivateLast));
                } finally {
                        SecurityContextHolder.clearContext();
                }
        }

        @Test
        void billingTips_enforceFeatureFlagExcludeDiscountsAvoidDuplicatesAndReportSeparately() {
                Customer c = customer(TENANT_A, 10L);
                Appointment appt = new Appointment();
                appt.setId(500L);
                appt.setTenantId(TENANT_A);
                appt.setCustomer(c);
                appt.setChargeAmount(new BigDecimal("100.00"));

                // Rule 1: Tenant without ADD_TIPS cannot submit a positive tip
                doThrow(new BusinessException("Add Tips feature is not enabled for this tenant."))
                                .when(tenantFeatureService)
                                .requireEnabled(eq(TENANT_A), eq(TenantFeatureKey.ADD_TIPS), anyString());
                PaymentRequest blockedTipReq = new PaymentRequest();
                blockedTipReq.setCustomerId(10L);
                blockedTipReq.setAppointmentId(500L);
                blockedTipReq.setMethod(PaymentMethod.CARD);
                blockedTipReq.setAmount(new BigDecimal("115.00"));
                blockedTipReq.setTipAmount(new BigDecimal("15.00"));
                assertThrows(BusinessException.class, () -> billingService.postPayment(TENANT_A, blockedTipReq, 7L));

                // Rule 2: Omitting tip defaults to 0.00 even when ADD_TIPS is off
                PaymentRequest zeroTipReq = new PaymentRequest();
                zeroTipReq.setCustomerId(10L);
                zeroTipReq.setMethod(PaymentMethod.CASH);
                zeroTipReq.setAmount(new BigDecimal("50.00"));
                when(customerRepo.findByIdAndTenantId(10L, TENANT_A)).thenReturn(Optional.of(c));
                when(paymentRepo.nextPaymentNumber()).thenReturn(1L, 2L, 3L);
                when(paymentRepo.save(any(Payment.class))).thenAnswer(inv -> {
                        Payment p = inv.getArgument(0);
                        if (p.getId() == null)
                                p.setId(90L);
                        return p;
                });
                billingService.postPayment(TENANT_A, zeroTipReq, 7L);
                verify(paymentRepo).save(argThat(p -> BigDecimal.ZERO.setScale(2).compareTo(p.getTipAmount()) == 0));

                // Rule 3, 4 & Discount Exclusion: Appointment payment with 10% service discount
                // + $20 tip
                reset(tenantFeatureService);
                ApptCharge charge = new ApptCharge();
                charge.setTenantId(TENANT_A);
                charge.setAppointmentId(500L);
                charge.setDescription("Facial");
                charge.setChargeCode("FAC100");
                charge.setQuantity(BigDecimal.ONE);
                charge.setUnitPrice(new BigDecimal("100.00"));
                when(appointmentRepo.findByIdAndTenantIdForUpdate(500L, TENANT_A)).thenReturn(Optional.of(appt));
                when(appointmentRepo.findByIdAndTenantId(500L, TENANT_A)).thenReturn(Optional.of(appt));
                when(apptChargeRepo.findByTenantIdAndAppointmentIdOrderBySortOrderAsc(TENANT_A, 500L))
                                .thenReturn(List.of(charge));

                Payment preInvoicePay = new Payment();
                preInvoicePay.setId(91L);
                preInvoicePay.setTenantId(TENANT_A);
                preInvoicePay.setPaymentNumber("PAY-0091");
                preInvoicePay.setCustomer(c);
                preInvoicePay.setAppointment(appt);
                preInvoicePay.setMethod(PaymentMethod.CARD);
                preInvoicePay.setDiscountType("PCT");
                preInvoicePay.setDiscountValue(new BigDecimal("10.00"));
                preInvoicePay.setTipAmount(new BigDecimal("20.00"));
                preInvoicePay.setAmount(new BigDecimal("110.00")); // $90 discounted service + $20 tip
                when(paymentRepo.findByTenantIdAndAppointmentIdForUpdate(TENANT_A, 500L))
                                .thenReturn(Optional.of(preInvoicePay));

                when(invoiceRepo.nextInvoiceNumber()).thenReturn(200L);
                Invoice[] savedInvHolder = new Invoice[1];
                when(invoiceRepo.save(any(Invoice.class))).thenAnswer(inv -> {
                        Invoice i = inv.getArgument(0);
                        if (i.getId() == null)
                                i.setId(300L);
                        savedInvHolder[0] = i;
                        return i;
                });
                when(invoiceRepo.findByIdAndTenantIdForUpdate(300L, TENANT_A))
                                .thenAnswer(inv -> Optional.of(savedInvHolder[0]));
                when(invoiceRepo.findByIdAndTenantId(300L, TENANT_A)).thenAnswer(inv -> Optional.of(savedInvHolder[0]));

                InvoiceResponse generated = billingService.generateInvoiceFromAppointment(TENANT_A, 500L, 7L);
                assertEquals(new BigDecimal("120.00"), generated.getGrossAmount());
                assertEquals(new BigDecimal("10.00"), generated.getDiscountAmount()); // 10% of $100 service ONLY
                assertEquals(new BigDecimal("110.00"), generated.getNetAmount());
                assertEquals(new BigDecimal("110.00"), generated.getPaidAmount());
                assertEquals(InvoiceStatus.PAID, generated.getStatus());
                assertEquals(1, generated.getLineItems().stream().filter(InvoiceResponse.LineItemResponse::isTip)
                                .count());
                assertEquals("TIP", generated.getLineItems().stream()
                                .filter(InvoiceResponse.LineItemResponse::isTip)
                                .findFirst().orElseThrow().getChargeCode());

                // Rule 6: Updating payment tip adjusts existing Tip line rather than
                // duplicating,
                // uses the configured Tip Charge Code when set,
                // and Rule 5: setting tip to $0 removes the Tip line completely.
                ChargeCode tipCc = new ChargeCode();
                tipCc.setId(77L);
                tipCc.setTenantId(TENANT_A);
                tipCc.setCode("GRATUITY");
                tipCc.setDescription("Staff Gratuity");
                when(tenantFeatureService.resolveTipChargeCode(TENANT_A)).thenReturn(Optional.of(tipCc));
                when(paymentRepo.findByTenantIdAndAppointmentIdForUpdate(TENANT_A, 500L))
                                .thenReturn(Optional.of(preInvoicePay));
                PaymentRequest editTipReq = new PaymentRequest();
                editTipReq.setCustomerId(10L);
                editTipReq.setAppointmentId(500L);
                editTipReq.setInvoiceIds(List.of(300L));
                editTipReq.setMethod(PaymentMethod.CARD);
                editTipReq.setDiscountType("PCT");
                editTipReq.setDiscountValue(new BigDecimal("10.00"));
                editTipReq.setTipAmount(new BigDecimal("25.00"));
                editTipReq.setAmount(new BigDecimal("115.00"));
                billingService.postPayment(TENANT_A, editTipReq, 7L);
                assertEquals(1, savedInvHolder[0].getLineItems().stream().filter(InvoiceLineItem::isTip).count());
                assertEquals("GRATUITY", savedInvHolder[0].getLineItems().stream()
                                .filter(InvoiceLineItem::isTip)
                                .findFirst().orElseThrow().getChargeCodeStr());
                assertEquals(new BigDecimal("125.00"), savedInvHolder[0].getGrossAmount());
                assertEquals(new BigDecimal("115.00"), savedInvHolder[0].getNetAmount());

                editTipReq.setTipAmount(BigDecimal.ZERO);
                editTipReq.setAmount(new BigDecimal("90.00"));
                billingService.postPayment(TENANT_A, editTipReq, 7L);
                assertEquals(0, savedInvHolder[0].getLineItems().stream().filter(InvoiceLineItem::isTip).count());
                assertEquals(new BigDecimal("100.00"), savedInvHolder[0].getGrossAmount());

                // Rule 7: Reports expose totalTips, tipsBilled, and serviceCollected separately
                when(appointmentRepo.findByDateRange(eq(TENANT_A), any(), any())).thenReturn(List.of());
                when(invoiceRepo.findByDateRange(eq(TENANT_A), any(), any())).thenReturn(List.of(savedInvHolder[0]));
                Payment tipPay = new Payment();
                tipPay.setAmount(new BigDecimal("115.00"));
                tipPay.setTipAmount(new BigDecimal("25.00"));
                when(paymentRepo.findByDateRange(eq(TENANT_A), any(), any())).thenReturn(List.of(tipPay));
                when(refundRepo.findByDateRange(eq(TENANT_A), any(), any())).thenReturn(List.of());

                ReportSummary rep = billingService.getDailyReport(TENANT_A, LocalDate.of(2026, 12, 14));
                assertEquals(new BigDecimal("25.00"), rep.getTotalTips());
                assertEquals(new BigDecimal("90.00"), rep.getServiceCollected());
                assertEquals(new BigDecimal("115.00"), rep.getTotalCollected());
        }

        @Test
        void stripeConnect_forwardsTipMetadataAndRejectsTipWhenFeatureDisabled() {
                Customer cust = customer(TENANT_A, 10L);
                Invoice inv = new Invoice();
                inv.setId(100L);
                inv.setTenantId(TENANT_A);
                inv.setInvoiceNumber("INV-0100");
                inv.setCustomer(cust);
                inv.setNetAmount(new BigDecimal("100.00"));
                inv.setPaidAmount(BigDecimal.ZERO);
                inv.setStatus(InvoiceStatus.ISSUED);

                com.stripe.model.PaymentIntent pi = new com.stripe.model.PaymentIntent();
                pi.setId("pi_tip_123");
                pi.setAmount(11500L);
                pi.setAmountReceived(11500L);
                pi.setCurrency("usd");
                pi.setMetadata(Map.of(
                                "tenantId", TENANT_A.toString(),
                                "customerId", "10",
                                "invoiceIds", "100",
                                "paymentMethod", "STRIPE_ONLINE",
                                "tipAmount", "15.00"));

                com.yourowncrm.service.BillingService mockBilling = mock(com.yourowncrm.service.BillingService.class);
                com.yourowncrm.service.payment.StripeConnectService svc = new com.yourowncrm.service.payment.StripeConnectService(
                                tenantRepo, invoiceRepo, appointmentRepo, paymentRepo, tenantStripeSettingsService,
                                mockBilling, tenantFeatureService);

                when(paymentRepo.findByTenantIdAndProcessorPaymentIntentId(TENANT_A, "pi_tip_123"))
                                .thenReturn(Optional.empty());
                when(paymentRepo.findByTenantIdAndReference(TENANT_A, "pi_tip_123"))
                                .thenReturn(Optional.empty())
                                .thenReturn(Optional.of(new Payment()));
                when(invoiceRepo.findByIdAndTenantIdForUpdate(100L, TENANT_A)).thenReturn(Optional.of(inv));
                when(paymentRepo.save(any(Payment.class))).thenAnswer(i -> i.getArgument(0));

                svc.recordSucceededIntent(TENANT_A, 7L, pi);
                verify(mockBilling).postPayment(eq(TENANT_A),
                                argThat(r -> new BigDecimal("115.00").compareTo(r.getAmount()) == 0
                                                && new BigDecimal("15.00").compareTo(r.getTipAmount()) == 0),
                                eq(7L));

                // Disabled tenant cannot create online intent with positive tip
                doThrow(new BusinessException("Add Tips feature is not enabled for this tenant."))
                                .when(tenantFeatureService)
                                .requireEnabled(eq(TENANT_A), eq(TenantFeatureKey.ADD_TIPS), anyString());

                var details = new com.yourowncrm.service.payment.StripeConnectService.IntentDetails(
                                100L, List.of(100L), null, new BigDecimal("115.00"), new BigDecimal("15.00"),
                                null, null, null, null, null);
                BusinessException tipEx = assertThrows(BusinessException.class,
                                () -> svc.createOnlinePaymentIntent(TENANT_A, details));
                assertTrue(tipEx.getMessage().contains("Add Tips"));
        }

        @Test
        void userService_loginAndCreateAreCaseInsensitive() {
                Tenant tenant = new Tenant();
                tenant.setId(TENANT_A);
                tenant.setName("Holistic Heal");
                tenant.setSlug("holistic-heal");
                tenant.setMaxFailedLogins(5);
                tenant.setMinPasswordLength(6);
                tenant.setIdleTimeoutMinutes(60);

                User u = new User();
                u.setId(3L);
                u.setTenantId(TENANT_A);
                u.setUsername("testk");
                u.setFirstName("Test");
                u.setLastName("User");
                u.setRole(UserRole.SUPER_ADMIN);
                u.setPasswordHash("hashed");
                u.setActive(true);
                u.setLocked(false);

                com.yourowncrm.security.JwtTokenProvider jwt = mock(com.yourowncrm.security.JwtTokenProvider.class);
                UserSessionRepository sessionRepo = mock(UserSessionRepository.class);
                UserServiceImpl authService = new UserServiceImpl(
                                userRepo, tenantRepo, locationRepo, roleRepo, passwordEncoder, jwt, sessionRepo);

                when(tenantRepo.findBySlug("holistic-heal")).thenReturn(Optional.of(tenant));
                when(userRepo.findByTenantIdAndUsernameIgnoreCase(TENANT_A, "TestK")).thenReturn(Optional.of(u));
                when(passwordEncoder.matches("secret123", "hashed")).thenReturn(true);
                when(userRepo.save(any(User.class))).thenAnswer(i -> i.getArgument(0));
                when(jwt.generateToken(3L, "testk", "SUPER_ADMIN", TENANT_A)).thenReturn("jwt-tok");
                when(jwt.getTokenId("jwt-tok")).thenReturn(UUID.randomUUID());
                when(jwt.getExpiration("jwt-tok")).thenReturn(new Date(System.currentTimeMillis() + 3600_000));

                com.yourowncrm.dto.request.LoginRequest loginReq = new com.yourowncrm.dto.request.LoginRequest();
                loginReq.setTenantSlug("Holistic-Heal");
                loginReq.setUsername(" TestK ");
                loginReq.setPassword("secret123");

                var authRes = authService.login(loginReq);
                assertEquals("testk", authRes.getUsername());
                assertEquals("jwt-tok", authRes.getAccessToken());

                // Creating with different casing should be rejected as duplicate
                Map<String, Object> dupReq = new HashMap<>();
                dupReq.put("username", "TestK");
                dupReq.put("password", "secret123");
                dupReq.put("firstName", "Test");
                dupReq.put("lastName", "Dup");
                assertThrows(BusinessException.class, () -> authService.create(TENANT_A, dupReq));
        }
}
