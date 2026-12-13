# Your Own CRM — Stripe Connect phases 1–4

This is a source update based on the replacement `frontendz.zip` archive. It preserves the uploaded backend project, Angular frontend, Flyway migrations V1–V30, and the existing database-backed platform Resend / tenant email settings.

## What changed

- Tenant model and V31 migration now store a Stripe connected-account ID and account readiness flags.
- Stripe Connect Express hosted onboarding is available from the new **Stripe Setup** page.
- Online card payments use a server-created connected-account PaymentIntent and Stripe.js Payment Element.
- In-person payments use Stripe Terminal server-driven smart-reader processing.
- A dedicated Connect webhook verifies the Connect endpoint signature, validates the connected account and invoice metadata, deduplicates event IDs, and records the successful payment through the existing billing service.
- Platform CRM subscription billing remains separate and continues using the existing platform Stripe customer/subscription fields and webhook.
- No card numbers or CVC values are stored by the CRM.

## Apply and run

1. Back up your PostgreSQL database.
2. Configure the Stripe test-mode environment variables listed in `STRIPE_IMPLEMENTATION.md`.
3. Run the backend from `backend/` using Java 17+ and Maven:
   ```bash
   mvn clean verify
   ```
4. Start the backend against a staging database and allow Flyway to apply V31.
5. Install frontend dependencies and run:
   ```bash
   npm ci
   npm run build
   ```
6. Open **Stripe Setup** in the CRM, connect a Stripe test account, and test both online and Terminal payments.
7. Do not switch to live keys until Connect onboarding, payment success/failure, webhook retries, invoice allocation, and reconciliation have been tested.

## Scope and known limitations

- USD only; full outstanding invoice balance only in the initial release.
- Stripe Express is the selected connected-account type for this implementation; Stripe-hosted onboarding is used.
- No application fee is configured; direct charges are created in the tenant connected-account context.
- Terminal payments require a supported network-connected smart reader registered to the correct connected account. The operator enters the reader ID in the Stripe Setup page.
- Stripe refunds are not part of these four phases. Do not use the CRM's manual refund flow to represent an actual Stripe refund.
- Java compilation, Maven tests, PostgreSQL migration execution, and live Stripe test-mode workflows still need to be run in an environment with Maven, PostgreSQL, and Stripe credentials.
