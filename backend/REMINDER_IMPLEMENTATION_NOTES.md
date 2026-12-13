# Appointment reminder and email implementation

## Reminder delivery behavior

- `message_deliveries` is the delivery source of truth. A delivery is tracked independently for each appointment and reminder template.
- The scheduler runs once per minute, uses each tenant's configured IANA timezone (UTC if missing/invalid), and evaluates the appointment start minus the configured lead time.
- Candidate date range follows the largest configured lead time, up to a defensive ten-year limit.
- Terminal/cancelled and soft-deleted appointments are skipped. Email requires customer `opt_in_email`, a valid email address, and the tenant-level Email notification service to be enabled.
- SMS requires customer `opt_in_sms` and a phone number, but is recorded as `UNSUPPORTED` until an SMS provider is implemented; it is never reported as sent.
- Language variants with the same template name/channel select the customer's preferred language, then English as fallback.
- Email is marked `SENT` only after Resend returns a successful 2xx response. Failed attempts are recorded and retried with backoff, up to five attempts.
- Reminder template values and placeholders are HTML-escaped before insertion into the email body.
- Provider configuration responses do not serialize `config_json`, which may contain API secrets.

## Email configuration and tenant opt-in

- `platform_email_settings` contains the single central Resend provider, sender address, sender name, KMS key resource name, and encrypted API key ciphertext.
- `GoogleCloudKmsService` uses Google Application Default Credentials to decrypt the key. On Cloud Run, grant the service account `roles/cloudkms.cryptoKeyEncrypterDecrypter` on the configured KMS key.
- Follow `../CENTRAL_RESEND_DATABASE_SETUP.md` to encrypt and provision the central Resend API key in PostgreSQL. The API key and sender identity are not read from Java environment variables.
- `tenant_email_settings` contains the independent `email_enabled` flag. Missing rows default to disabled. Tenant users change it in **Settings → Email Settings**.
- The backend checks tenant enablement for reminder, invoice, welcome, and test email sends. The scheduler skips email templates for disabled tenants. Template API calls are rejected while the tenant email service is disabled.
- The Angular Email Settings page shows template configuration only after the tenant enables email. SMS provider configuration remains separate.
- Legacy `ExternalProvider` email fields and provider adapter code remain in the project for future extension, but they are not used for current email delivery.

## Migrations

Apply Flyway migrations in order, including:
- `V28__message_delivery_tracking.sql` for delivery records.
- `V30__tenant_email_opt_in_and_platform_resend_settings.sql` for tenant email preferences and central encrypted Resend settings.

## Important remaining limitations

- SMS is not integrated. `UNSUPPORTED` delivery records are deliberate and do not represent successful sends.
- The provider call is synchronous while the delivery row is locked and the surrounding scheduler transaction is open. A production-scale follow-up should separate delivery claiming and provider I/O into an outbox/worker flow and reconcile ambiguous network timeouts using provider idempotency support.
- A provider 2xx response means the provider accepted the request; it does not prove final inbox delivery. Delivery webhooks/status reconciliation are not included.
- This source update has not been compiled or run against PostgreSQL in the current environment; run the Maven build, Flyway migration, Angular production build, and an end-to-end Resend test before deployment.
