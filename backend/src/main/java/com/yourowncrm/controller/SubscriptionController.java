package com.yourowncrm.controller;

import com.yourowncrm.exception.BusinessException;
import com.yourowncrm.model.Tenant;
import com.yourowncrm.repository.TenantRepository;
import com.yourowncrm.security.JwtTokenProvider;
import com.yourowncrm.security.TenantSubdomainResolver;
import jakarta.servlet.http.HttpServletRequest;
import com.yourowncrm.service.payment.GatewayFactory;
import com.yourowncrm.service.payment.PaymentGatewayService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

/**
 * Vendor-agnostic subscription management API.
 *
 * The frontend talks to these endpoints exclusively.
 * Zero vendor-specific code or imports here — all gateway calls
 * go through PaymentGatewayService (the abstraction layer).
 *
 * Routes:
 *   POST /api/subscriptions/checkout   — create a checkout session → redirect URL
 *   POST /api/subscriptions/cancel     — cancel at period end
 *   POST /api/subscriptions/reactivate — un-cancel
 *   GET  /api/subscriptions/status     — current subscription state
 *   GET  /api/subscriptions/portal     — vendor's self-serve billing portal URL
 */
@RestController
@RequestMapping("/api/subscriptions")
@PreAuthorize("hasAuthority('SUBSCRIPTION_MANAGE')")
public class SubscriptionController {

    private static final Logger log = LoggerFactory.getLogger(SubscriptionController.class);

    private final GatewayFactory          gatewayFactory;
    private final TenantRepository        tenantRepo;
    private final JwtTokenProvider        jwt;
    private final TenantSubdomainResolver subdomainResolver;

    @Value("${app.frontend.url:http://localhost:4200}")
    private String frontendUrl;

    @Value("${app.subscription.plans.starter:plan_starter}") private String starterPlanId;
    @Value("${app.subscription.plans.growth:plan_growth}") private String growthPlanId;
    @Value("${app.subscription.plans.pro:plan_pro}") private String proPlanId;
    @Value("${app.payment.provider}") private String paymentProvider;

    @Autowired
    public SubscriptionController(GatewayFactory gatewayFactory,
                                  TenantRepository tenantRepo,
                                  JwtTokenProvider jwt,
                                  TenantSubdomainResolver subdomainResolver) {
        this.gatewayFactory    = gatewayFactory;
        this.tenantRepo        = tenantRepo;
        this.jwt               = jwt;
        this.subdomainResolver = subdomainResolver;
    }

    /**
     * Start a subscription checkout flow.
     * Returns a URL — the frontend redirects the user's browser to this URL.
     * For Stripe: hosted checkout page on stripe.com
     * For Razorpay: order ID for checkout.js to open
     * For PayPal: PayPal approval URL
     * For NoOp: the successUrl directly (for local dev)
     */
    @PostMapping("/checkout")
    public Map<String, Object> createCheckout(
            @RequestHeader("Authorization") String token,
            @RequestBody CheckoutBody req,
            HttpServletRequest httpRequest) {

        UUID tenantId = jwt.getTenantId(token.substring(7));
        Tenant tenant = tenantRepo.findById(tenantId)
            .orElseThrow(() -> new BusinessException("Tenant not found"));

        String approvedPlanName = approvedPlanName(req.planId());
        PaymentGatewayService gateway = gatewayFactory.get();

        // Ensure the tenant has a customer record with the gateway
        String vendorCustomerId = gateway.ensureCustomer(
            tenantId.toString(), req.email(), tenant.getName());

        // Save vendor customer ID back to tenant (so we can look it up later)
        tenant.setVendorCustomerId(vendorCustomerId);
        tenantRepo.save(tenant);

        String baseUrl = subdomainResolver.resolveTenantBaseUrl(tenant.getSlug(), httpRequest, frontendUrl);

        var session = gateway.createCheckoutSession(new PaymentGatewayService.CheckoutRequest(
            tenantId.toString(),
            vendorCustomerId,
            req.planId(),
            "Subscription to " + approvedPlanName,
            null, // null = subscription pricing (amount comes from the plan)
            "usd",
            baseUrl + "/settings/billing?success=true",
            baseUrl + "/settings/billing?cancelled=true",
            Map.of("tenantId", tenantId.toString(), "plan", req.planId())
        ));

        log.info("Checkout session created for tenant {} plan {}", tenantId, approvedPlanName);
        return Map.of(
            "checkoutUrl",  session.checkoutUrl(),
            "sessionId",    session.sessionId(),
            "clientSecret", session.clientSecret() != null ? session.clientSecret() : "",
            "vendor",       session.vendor()
        );
    }

    /** Cancel at end of billing period (no immediate access loss) */
    @PostMapping("/cancel")
    public Map<String, String> cancel(@RequestHeader("Authorization") String token) {
        UUID tenantId = jwt.getTenantId(token.substring(7));
        Tenant tenant = tenantRepo.findById(tenantId)
            .orElseThrow(() -> new BusinessException("Tenant not found"));

        if (tenant.getVendorSubscriptionId() == null) {
            throw new BusinessException("No active subscription found for this account.");
        }

        gatewayFactory.get().cancelSubscription(tenant.getVendorSubscriptionId(), false);
        tenant.setSubscriptionStatus("CANCEL_PENDING");
        tenantRepo.save(tenant);

        log.info("Subscription cancellation requested for tenant {}", tenantId);
        return Map.of("status", "cancel_scheduled",
            "message", "Your subscription will end at the next billing date.");
    }

    /** Get current subscription status */
    @GetMapping("/status")
    public Map<String, Object> status(@RequestHeader("Authorization") String token) {
        UUID tenantId = jwt.getTenantId(token.substring(7));
        Tenant tenant = tenantRepo.findById(tenantId)
            .orElseThrow(() -> new BusinessException("Tenant not found"));

        return Map.of(
            "status",              tenant.getSubscriptionStatus() != null ? tenant.getSubscriptionStatus() : "NONE",
            "planId",              tenant.getPlanId() != null ? tenant.getPlanId() : "",
            "currentPeriodEnd",    tenant.getCurrentPeriodEnd() != null ? tenant.getCurrentPeriodEnd() : "",
            "vendorCustomerId",    tenant.getVendorCustomerId() != null ? tenant.getVendorCustomerId() : "",
            "trialEndsAt",         tenant.getTrialEndsAt() != null ? tenant.getTrialEndsAt() : "",
            "vendor",              paymentProvider
        );
    }

    /** Get the gateway's self-serve customer portal URL */
    @GetMapping("/portal")
    public Map<String, String> portal(@RequestHeader("Authorization") String token) {
        UUID tenantId = jwt.getTenantId(token.substring(7));
        Tenant tenant = tenantRepo.findById(tenantId)
            .orElseThrow(() -> new BusinessException("Tenant not found"));

        if (tenant.getVendorCustomerId() == null) {
            throw new BusinessException("No billing account found. Please subscribe first.");
        }

        String url = gatewayFactory.get().getCustomerPortalUrl(
            tenant.getVendorCustomerId(),
            frontendUrl + "/settings/billing"
        );
        return Map.of("portalUrl", url);
    }

    private String approvedPlanName(String requestedPlanId) {
        if (requestedPlanId == null || requestedPlanId.isBlank()) {
            throw new BusinessException("A subscription plan must be selected.");
        }
        if (requestedPlanId.equals(starterPlanId)) return "Starter";
        if (requestedPlanId.equals(growthPlanId)) return "Growth";
        if (requestedPlanId.equals(proPlanId)) return "Pro";
        throw new BusinessException("The selected subscription plan is not available.");
    }

    public record CheckoutBody(String planId, String planName, String email) {}
}
