package com.yourowncrm.controller;

import com.yourowncrm.dto.response.AuditLogResponse;
import com.yourowncrm.exception.BusinessException;
import com.yourowncrm.exception.ResourceNotFoundException;
import com.yourowncrm.repository.AppointmentRepository;
import com.yourowncrm.repository.ChargeCodeRepository;
import com.yourowncrm.repository.CustomerRepository;
import com.yourowncrm.repository.DiscountCodeRepository;
import com.yourowncrm.repository.InsuranceRepository;
import com.yourowncrm.repository.InvoiceRepository;
import com.yourowncrm.repository.PaymentRepository;
import com.yourowncrm.repository.RefundRepository;
import com.yourowncrm.security.JwtTokenProvider;
import com.yourowncrm.security.Permission;
import com.yourowncrm.security.PermissionService;
import com.yourowncrm.service.impl.AuditLogService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

@RestController
@RequestMapping("/api/audit-logs")
public class AuditLogController {

    private final AuditLogService       auditLogService;
    private final AppointmentRepository appointmentRepo;
    private final CustomerRepository    customerRepo;
    private final InvoiceRepository     invoiceRepo;
    private final PaymentRepository     paymentRepo;
    private final RefundRepository      refundRepo;
    private final ChargeCodeRepository  chargeCodeRepo;
    private final DiscountCodeRepository discountCodeRepo;
    private final InsuranceRepository   insuranceRepo;
    private final PermissionService     permissionService;
    private final JwtTokenProvider      jwtProvider;

    public AuditLogController(AuditLogService auditLogService,
                              AppointmentRepository appointmentRepo,
                              CustomerRepository customerRepo,
                              InvoiceRepository invoiceRepo,
                              PaymentRepository paymentRepo,
                              RefundRepository refundRepo,
                              ChargeCodeRepository chargeCodeRepo,
                              DiscountCodeRepository discountCodeRepo,
                              PermissionService permissionService,
                              JwtTokenProvider jwtProvider) {
        this(auditLogService, appointmentRepo, customerRepo, invoiceRepo, paymentRepo, refundRepo,
                chargeCodeRepo, discountCodeRepo, null, permissionService, jwtProvider);
    }

    @Autowired
    public AuditLogController(AuditLogService auditLogService,
                              AppointmentRepository appointmentRepo,
                              CustomerRepository customerRepo,
                              InvoiceRepository invoiceRepo,
                              PaymentRepository paymentRepo,
                              RefundRepository refundRepo,
                              ChargeCodeRepository chargeCodeRepo,
                              DiscountCodeRepository discountCodeRepo,
                              InsuranceRepository insuranceRepo,
                              PermissionService permissionService,
                              JwtTokenProvider jwtProvider) {
        this.auditLogService   = auditLogService;
        this.appointmentRepo   = appointmentRepo;
        this.customerRepo      = customerRepo;
        this.invoiceRepo       = invoiceRepo;
        this.paymentRepo       = paymentRepo;
        this.refundRepo        = refundRepo;
        this.chargeCodeRepo    = chargeCodeRepo;
        this.discountCodeRepo  = discountCodeRepo;
        this.insuranceRepo     = insuranceRepo;
        this.permissionService = permissionService;
        this.jwtProvider       = jwtProvider;
    }

    @GetMapping
    public List<AuditLogResponse> listForEntity(
            @RequestHeader("Authorization") String token,
            @RequestParam String entityType,
            @RequestParam(required = false) Long entityId) {
        String jwt = token.substring(7);
        UUID tenantId = jwtProvider.getTenantId(jwt);
        Long userId   = jwtProvider.getUserId(jwt);
        String type   = entityType.trim().toUpperCase(Locale.ROOT);

        switch (type) {
            case "APPOINTMENT" -> {
                permissionService.requireAny(tenantId, userId,
                        Permission.SCHEDULE_VIEW,
                        Permission.APPOINTMENT_VIEW_ANY,
                        Permission.APPOINTMENT_VIEW_OWN);
                if (entityId != null && !appointmentRepo.existsByIdAndTenantId(entityId, tenantId)) {
                    throw new ResourceNotFoundException("Appointment", entityId);
                }
            }
            case "CUSTOMER" -> {
                permissionService.require(tenantId, userId, Permission.CUSTOMER_VIEW);
                if (entityId != null && !customerRepo.existsByIdAndTenantId(entityId, tenantId)) {
                    throw new ResourceNotFoundException("Customer", entityId);
                }
            }
            case "INVOICE" -> {
                permissionService.require(tenantId, userId, Permission.BILLING_VIEW);
                if (entityId != null && !invoiceRepo.existsByIdAndTenantId(entityId, tenantId)) {
                    throw new ResourceNotFoundException("Invoice", entityId);
                }
            }
            case "PAYMENT" -> {
                permissionService.require(tenantId, userId, Permission.BILLING_VIEW);
                if (entityId != null && !paymentRepo.existsByIdAndTenantId(entityId, tenantId)) {
                    throw new ResourceNotFoundException("Payment", entityId);
                }
            }
            case "REFUND" -> {
                permissionService.require(tenantId, userId, Permission.BILLING_VIEW);
                if (entityId != null && !refundRepo.existsByIdAndTenantId(entityId, tenantId)) {
                    throw new ResourceNotFoundException("Refund", entityId);
                }
            }
            case "CHARGE_CODE" -> {
                permissionService.requireAny(tenantId, userId,
                        Permission.LIBRARY_VIEW, Permission.LIBRARY_MANAGE);
                if (entityId != null && !chargeCodeRepo.existsByIdAndTenantId(entityId, tenantId)) {
                    throw new ResourceNotFoundException("ChargeCode", entityId);
                }
            }
            case "DISCOUNT_CODE" -> {
                permissionService.requireAny(tenantId, userId,
                        Permission.LIBRARY_VIEW, Permission.LIBRARY_MANAGE);
                if (entityId != null && !discountCodeRepo.existsByIdAndTenantId(entityId, tenantId)) {
                    throw new ResourceNotFoundException("DiscountCode", entityId);
                }
            }
            case "INSURANCE" -> {
                permissionService.requireAny(tenantId, userId,
                        Permission.LIBRARY_VIEW, Permission.LIBRARY_MANAGE);
                if (entityId != null && insuranceRepo != null && !insuranceRepo.existsByIdAndTenantId(entityId, tenantId)) {
                    throw new ResourceNotFoundException("Insurance", entityId);
                }
            }
            default -> throw new BusinessException("Unsupported audit entityType: " + entityType);
        }

        return entityId != null
                ? auditLogService.getLogsForEntity(tenantId, type, entityId)
                : auditLogService.getLogsForEntityType(tenantId, type);
    }
}
