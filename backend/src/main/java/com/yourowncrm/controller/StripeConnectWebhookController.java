package com.yourowncrm.controller;

import com.stripe.exception.SignatureVerificationException;
import com.stripe.model.Event;
import com.stripe.model.PaymentIntent;
import com.stripe.model.StripeObject;
import com.stripe.net.Webhook;
import com.yourowncrm.model.StripeWebhookEvent;
import com.yourowncrm.repository.StripeWebhookEventRepository;
import com.yourowncrm.service.impl.TenantStripeSettingsService;
import com.yourowncrm.service.payment.StripeConnectService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

@RestController
@RequestMapping("/api/stripe")
public class StripeConnectWebhookController {
    private static final Logger log = LoggerFactory.getLogger(StripeConnectWebhookController.class);
    private final TenantStripeSettingsService settings;
    private final StripeWebhookEventRepository events;
    private final StripeConnectService stripeConnectService;

    public StripeConnectWebhookController(
            TenantStripeSettingsService settings,
            StripeWebhookEventRepository events,
            StripeConnectService stripeConnectService) {
        this.settings = settings;
        this.events = events;
        this.stripeConnectService = stripeConnectService;
    }

    @PostMapping("/webhook/{tenantId}")
    @Transactional
    public ResponseEntity<Void> receive(
            @PathVariable UUID tenantId,
            @RequestBody byte[] rawBody,
            @RequestHeader(value = "Stripe-Signature", required = false) String signature) {
        if (signature == null) return ResponseEntity.badRequest().build();
        final Event event;
        try {
            String webhookSecret = settings.credentials(tenantId).webhookSecret();
            event = Webhook.constructEvent(new String(rawBody, StandardCharsets.UTF_8), signature, webhookSecret);
        } catch (SignatureVerificationException | IllegalArgumentException ex) {
            log.warn("Rejected Stripe webhook for tenant {} due to invalid signature/payload", tenantId);
            return ResponseEntity.badRequest().build();
        } catch (RuntimeException ex) {
            log.warn("Stripe webhook received for tenant without configured credentials: {}", tenantId);
            return ResponseEntity.badRequest().build();
        }
        if (!"payment_intent.succeeded".equals(event.getType())) return ResponseEntity.ok().build();
        if (events.existsByEventId(event.getId())) return ResponseEntity.ok().build();
        StripeObject object = event.getDataObjectDeserializer().getObject().orElse(null);
        if (!(object instanceof PaymentIntent pi)) return ResponseEntity.status(500).build();
        try {
            stripeConnectService.recordSucceededIntent(tenantId, null, pi);
            events.save(new StripeWebhookEvent(event.getId(), event.getType(), null));
            log.info("Recorded Stripe payment event {} for tenant {}", event.getId(), tenantId);
            return ResponseEntity.ok().build();
        } catch (RuntimeException ex) {
            log.error("Stripe webhook processing failed; Stripe should retry. eventId={} tenantId={}", event.getId(), tenantId, ex);
            throw new IllegalStateException("Stripe webhook processing failed", ex);
        }
    }
}
