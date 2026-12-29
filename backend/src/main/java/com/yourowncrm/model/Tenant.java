package com.yourowncrm.model;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "tenants")
public class Tenant {

    @Id
    private UUID id;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(nullable = false, unique = true, length = 60)
    private String slug;

    @Column(name = "logo_url", columnDefinition = "TEXT")
    private String logoUrl;

    // Original fields that DataSeeder uses
    @Column(nullable = false, length = 60)
    private String timezone = "America/New_York";

    @Column(name = "currency_code", nullable = false, length = 3)
    private String currencyCode = "USD";

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", insertable = false, updatable = false)
    private Instant updatedAt;

    // ── Subscription / billing fields (added by V8 migration) ────────────────

    @Column(name = "vendor_customer_id", length = 100)
    private String vendorCustomerId;

    @Column(name = "vendor_subscription_id", length = 100)
    private String vendorSubscriptionId;

    @Column(name = "subscription_status", length = 20)
    private String subscriptionStatus = "TRIALING";

    @Column(name = "plan_id", length = 100)
    private String planId;

    @Column(name = "trial_ends_at")
    private LocalDate trialEndsAt;

    @Column(name = "current_period_end")
    private LocalDate currentPeriodEnd;

    // Stripe Connect account for this tenant's own customer payments.
    // Deliberately separate from vendorCustomerId/vendorSubscriptionId (platform billing).
    @Column(name = "stripe_account_id", length = 100)
    private String stripeAccountId;

    @Column(name = "stripe_charges_enabled", nullable = false)
    private boolean stripeChargesEnabled = false;

    @Column(name = "stripe_payouts_enabled", nullable = false)
    private boolean stripePayoutsEnabled = false;

    @Column(name = "stripe_details_submitted", nullable = false)
    private boolean stripeDetailsSubmitted = false;

    @Column(name = "stripe_enabled", nullable = false)
    private boolean stripeEnabled = false;

    public Tenant() {}

    // ── Core getters / setters ────────────────────────────────────────────────

    public UUID    getId()                    { return id; }
    public void    setId(UUID v)              { this.id = v; }

    public String  getName()                  { return name; }
    public void    setName(String v)          { this.name = v; }

    public String  getSlug()                  { return slug; }
    public void    setSlug(String v)          { this.slug = v; }

    public String  getLogoUrl()               { return logoUrl; }
    public void    setLogoUrl(String v)       { this.logoUrl = v; }

    public String  getTimezone()              { return timezone; }
    public void    setTimezone(String v)      { this.timezone = v; }

    public String  getCurrencyCode()          { return currencyCode; }
    public void    setCurrencyCode(String v)  { this.currencyCode = v; }

    public boolean isActive()                 { return active; }
    public void    setActive(boolean v)       { this.active = v; }

    public Instant getCreatedAt()             { return createdAt; }
    public Instant getUpdatedAt()             { return updatedAt; }

    // ── Subscription getters / setters ────────────────────────────────────────

    public String    getVendorCustomerId()              { return vendorCustomerId; }
    public void      setVendorCustomerId(String v)      { this.vendorCustomerId = v; }

    public String    getVendorSubscriptionId()          { return vendorSubscriptionId; }
    public void      setVendorSubscriptionId(String v)  { this.vendorSubscriptionId = v; }

    public String    getSubscriptionStatus()            { return subscriptionStatus; }
    public void      setSubscriptionStatus(String v)    { this.subscriptionStatus = v; }

    public String    getPlanId()                        { return planId; }
    public void      setPlanId(String v)                { this.planId = v; }

    public LocalDate getTrialEndsAt()                   { return trialEndsAt; }
    public void      setTrialEndsAt(LocalDate v)        { this.trialEndsAt = v; }

    public LocalDate getCurrentPeriodEnd()              { return currentPeriodEnd; }
    public void      setCurrentPeriodEnd(LocalDate v)   { this.currentPeriodEnd = v; }

    public String getStripeAccountId() { return stripeAccountId; }
    public void setStripeAccountId(String v) { this.stripeAccountId = v; }
    public boolean isStripeChargesEnabled() { return stripeChargesEnabled; }
    public void setStripeChargesEnabled(boolean v) { this.stripeChargesEnabled = v; }
    public boolean isStripePayoutsEnabled() { return stripePayoutsEnabled; }
    public void setStripePayoutsEnabled(boolean v) { this.stripePayoutsEnabled = v; }
    public boolean isStripeDetailsSubmitted() { return stripeDetailsSubmitted; }
    public void setStripeDetailsSubmitted(boolean v) { this.stripeDetailsSubmitted = v; }
    public boolean isStripeEnabled() { return stripeEnabled; }
    public void setStripeEnabled(boolean v) { this.stripeEnabled = v; }

    // ── Password Policy settings ─────────────────────────────────────────────
    @Column(name = "min_password_length", nullable = false)
    private int minPasswordLength = 6;

    @Column(name = "max_failed_logins", nullable = false)
    private int maxFailedLogins = 5;

    public int getMinPasswordLength() { return minPasswordLength; }
    public void setMinPasswordLength(int v) { this.minPasswordLength = v; }

    public int getMaxFailedLogins() { return maxFailedLogins; }
    public void setMaxFailedLogins(int v) { this.maxFailedLogins = v; }

    // ── Idle session timeout ─────────────────────────────────────────────────
    @Column(name = "idle_timeout_minutes", nullable = false)
    private int idleTimeoutMinutes = 60;

    public int  getIdleTimeoutMinutes()      { return idleTimeoutMinutes; }
    public void setIdleTimeoutMinutes(int v) { this.idleTimeoutMinutes = v; }

    // ── Configured Charge Code for Tips ──────────────────────────────────────
    @Column(name = "tip_charge_code_id")
    private Long tipChargeCodeId;

    public Long getTipChargeCodeId()         { return tipChargeCodeId; }
    public void setTipChargeCodeId(Long v)   { this.tipChargeCodeId = v; }

    // ── Visit Note Type (default SOAP) ───────────────────────────────────────
    @Column(name = "visit_note_type", nullable = false, length = 64)
    private String visitNoteType = "SOAP";

    public String getVisitNoteType()         { return visitNoteType; }
    public void setVisitNoteType(String v)   { this.visitNoteType = v; }
}
