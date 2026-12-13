# Stripe Connect implementation — phases 1–4

This implementation is based on the replacement `frontendz.zip` project. It preserves the existing V1–V30 migration chain and existing platform Resend/email settings. Tenant Stripe opt-in is added in V32.

## Payment architecture

- **CRM subscription billing:** remains on the platform Stripe account and continues to use the existing `vendor_customer_id` / `vendor_subscription_id` fields and `/api/billing/webhook` endpoint.
- **Business customer payments:** each tenant has a separate Stripe Express connected account (`tenants.stripe_account_id`, stored on the tenant row whose primary key is `tenants.id`). Each tenant also has its own `tenants.stripe_enabled` opt-in flag. Online and Terminal PaymentIntents are created in that connected account context using Stripe direct charges. No platform application fee is set; Stripe processing fees are charged to the connected business account.
- Card numbers and CVC are entered/handled by Stripe.js Payment Element or Stripe Terminal hardware. They are never stored by the CRM.

## Included endpoints

Authenticated:
- `GET /api/stripe/connect/status` — returns the tenant opt-in, connected-account ID and refreshes connected-account capability status.
- `PUT /api/stripe/connect/settings` — saves the tenant-specific Stripe enabled/disabled setting.
- `POST /api/stripe/connect/onboarding-link` — creates an Express account if needed and returns a Stripe-hosted onboarding URL, or an Express Dashboard login link for an already-submitted account.
- `POST /api/stripe/payments/online-intent` — creates a PaymentIntent for the exact outstanding balance of a tenant-owned invoice.
- `POST /api/stripe/payments/terminal` — creates a `card_present` PaymentIntent and asks the specified connected-account reader to process it.

Public webhook (Stripe signature verified):
- `POST /api/stripe/connect/webhook` — connected-account `payment_intent.succeeded` events only. It checks the event's connected account against the tenant mapping, checks metadata/customer/invoice/amount/currency, posts a CARD payment through the existing BillingService, and stores the processor reference. Webhook event IDs and PaymentIntent IDs are unique to protect against retries.

The original platform webhook remains at `POST /api/billing/webhook` and continues to handle platform subscription billing.

## Configuration

Set these environment variables on the backend:

```bash
APP_PAYMENT_PROVIDER=stripe              # existing platform billing adapter\nAPP_STRIPE_SECRET_KEY=sk_test_...
APP_STRIPE_PUBLISHABLE_KEY=pk_test_...
APP_STRIPE_PLATFORM_WEBHOOK_SECRET=whsec_... # platform account webhook, existing billing
APP_STRIPE_CONNECT_WEBHOOK_SECRET=whsec_...  # Connect events destination
APP_STRIPE_CONNECT_RETURN_URL=https://your-frontend.example/admin/settings?tab=payments&stripe=return
APP_STRIPE_CONNECT_REFRESH_URL=https://your-frontend.example/admin/settings?tab=payments&stripe=refresh
```

Keep secret keys and webhook signing secrets in Secret Manager or an equivalent secret store. Never place secret keys in Angular environment files.

## Stripe Dashboard setup

1. Enable Stripe Connect and configure Express connected accounts in the platform account.
2. Register the platform webhook for the existing subscription events at `/api/billing/webhook`.
3. Register a separate **Connect** webhook destination at `/api/stripe/connect/webhook`, selecting `payment_intent.succeeded`. Use its distinct signing secret for `APP_STRIPE_CONNECT_WEBHOOK_SECRET`.
4. Enable Stripe Terminal for the platform/connected-account setup. Register a smart reader in the connected business account and copy its `tmr_...` reader ID. Create a Terminal location and register each reader to the appropriate connected business account.
5. Use test-mode keys and test connected accounts before onboarding a real business.

## Operational notes / current scope

- Initial supported currency is USD. Both online and Terminal payments are for the full outstanding invoice balance; partial payments are not enabled in this first implementation.
- Terminal processing is server-driven through the Stripe Reader API. It requires a supported network-connected smart reader registered to the tenant's connected account. Reader availability, supported hardware, account eligibility, and country support must be verified in Stripe Dashboard.
- Tenant administrators enable Stripe from **Settings → Payment Settings**. The tab stores the opt-in setting in the tenant database row and starts Stripe-hosted Express onboarding. After Stripe redirects back, the Settings tab refreshes the connected-account status. The connected account ID (`acct_...`) is stored in `tenants.stripe_account_id` against that tenant primary key. Online card entry uses Stripe.js Payment Element on the billing page. The Terminal section asks for the reader ID.
- The CRM marks an invoice paid only after a signed Connect webhook arrives. If webhook delivery is delayed, the Stripe payment may already have succeeded while the CRM still shows the previous balance; use Stripe Dashboard/webhook delivery logs and retry the event.
- Refund initiation from the CRM is not part of phases 1–4. Existing manual refunds must not be used to represent a Stripe refund. Implement a separate connected-account refund workflow before processing live refunds in the CRM.
- No platform application fee is configured. Connected businesses are responsible for their Stripe processing fees under the chosen direct-charge model.
- Migrations V31 and V32 are additive. V31 adds the tenant connected-account ID and payment references; V32 adds the tenant Stripe opt-in flag. Back up PostgreSQL and test the full V1–V32 chain on staging before production.


## Tenant onboarding behavior

1. A tenant user with `SETTINGS_VIEW` opens **Settings → Payment Settings**.
2. Enabling Stripe and saving writes `stripe_enabled=true` for the authenticated tenant.
3. Clicking **Connect Stripe Account** creates (once) a Stripe Express connected account with a tenant-specific idempotency key, stores its `acct_...` ID in `tenants.stripe_account_id`, and redirects the browser to Stripe-hosted onboarding.
4. Stripe redirects to `/admin/settings?tab=payments&stripe=return` (or the refresh URL); the Settings page reloads account status from Stripe.
5. PaymentIntent creation is rejected unless the tenant has explicitly enabled Stripe and the connected account has charges enabled. Disabling Stripe retains the connected-account ID so the business can reconnect without creating a duplicate account.

Stripe Connect Express does not issue a separate secret API key for each business. The platform secret key remains server-side; the tenant-specific identifier is the connected account ID. The CRM does not store Stripe account passwords or OAuth secret keys for tenant users.
