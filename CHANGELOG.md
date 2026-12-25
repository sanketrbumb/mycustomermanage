# Changelog
All notable changes to Your Own CRM are documented here.
Format: [Version] — Date — Description

---

## [1.4.0] — 2026-12-22 — Tenancy Admin Portal, Dynamic Customer Labels & Visit Notes Enhancements

### Added
- **Company-Only Tenancy Admin Portal** (`/tenancy-admin/login`, `/tenancy-admin/reset-password`, `/tenancy-admin`)
  - Isolated `tenancy_admin_accounts`, `tenancy_admin_sessions`, and encrypted `tenancy_customer_profiles` tables (`V48__tenancy_admin_and_visit_note_types.sql`) inaccessible to tenants.
  - Shared `CredentialEncryptionService` (Google Cloud KMS outside `dev`/`local`; AES-256-GCM locally) and `TenancyAdminSeeder` seeding initial `Adminbusaal` credentials with enforced password reset on first login.
  - Dedicated `TENANCY_ADMIN` JWT flow (`JwtTokenProvider`, `JwtAuthenticationFilter`, `TenancyAdminAuthController`, `TenancyAdminAuthService`, `TenancyAdminService` frontend guard/interceptor).
  - Home page choosing between **Select Existing Tenant** and **Create New Tenant** (reusing the 3-step `SignupComponent` wizard internally), plus Tenant Management page (`/tenancy-admin/tenants/:tenantId`) for CRM enablement, encrypted customer details, `ADD_TIPS` + tip charge code, SMS settings (`smsEnabled`, E.164 phone number, encrypted Telnyx API key), and `Visit Note Type` (`visit_note_types` catalog with `SOAP` default).
- **Patient Clinical Snapshot & Past Visit Loading on Visit Notes**
  - `GET /api/appointments/customer/{customerId}/clinical-summary` endpoint aggregating deduplicated past allergies and **Summary from Last Visit** (Patient Complaint, Assessment, Treatment Plan).
  - Sticky 30%-width right panel in `VisitNotesPageComponent` displaying patient-specific allergies and last visit summary exclusive of the active past/present note.
  - Unsaved changes confirmation dialog (**Save**, **Don't Save**, **Cancel**) on route navigation (`canDeactivate`), Visit Date dropdown switching, and browser unload (`beforeunload`).

### Changed
- **Public Trial Signup Hidden**: Redirected `/signup` to `/login` and removed public `/api/public/signup` and `/api/public/check-slug` endpoints.
- **Settings Consolidation**: Moved `Enable Tips (ADD_TIPS)` out of CRM Payment Settings and moved `SMS Settings` out of CRM Settings into the Tenancy Admin Tenant Management page (blocking tenant self-service edits with `403`).
- **Dynamic Customer Labels**: Updated `CustomerListComponent` and `NavLabelService` (`singularLabel`, `ensureLoaded`, `clear`) so the customer list and details modal honor the `/admin/customers` menu label setting instead of hardcoding `Patients` / `Patient`.
- **Visit Notes UI**: Removed `Back to Schedule`, `Visit Notes`, `SOAP Note`, and `Appt #` labels from the header; compressed spacing below the CRM header and collapsed the Visit Notes header to one line with patient picture, Name, DOB, Gender, and top-right **Visit Date** dropdown (alerting `"Loading Past Visit Note"` before loading past notes); enlarged/bolded `Subjective`, `Objective`, `Assessment`, `Plan`, and `Charges` labels (`18px`/`800`); kept every field on its own line; and fixed **Cancel**, **Save Notes**, and **Save** in an always-visible bottom footer.

### Fixed
- Added `<base href="/">` in `frontend/src/index.html` so multi-segment routes such as `/tenancy-admin/login` resolve `main.js` and `styles.css` from `/` rather than relative subpaths.
- Enforced `tenant.isActive()` checks on tenant login (`UserServiceImpl`) and active JWT requests (`JwtAuthenticationFilter`), and updated `TelnyxSmsService` to decrypt `LOCAL_AES_GCM` tenant SMS keys locally.

---

## [1.3.0] — 2026-06-10 — Billing Module

### Added
- **Invoices screen** (`/billing/invoices`)
  - KPI stats bar: Total Invoices, Gross Billed, Collected, Outstanding
  - Invoice list with filters: search, status, date range
  - Invoice detail modal: customer autocomplete, line items, discount (none/pct/flat)
  - Live totals: Gross → Discount → Net → Paid → Balance Due
  - Quick Pay modal: amount, method, reference
  - Print invoice to new browser window
- **Payments screen** (`/billing/payments`)
  - Payments grouped by date with day totals
  - Add Payment modal: customer search, invoice picker, method, reference
  - Invoice Picker: searchable/filterable table with checkboxes, running balance
  - Payment Receipt modal with print support
  - Method pills: Card/Cash/Check/Online/ACH
- **BillingService** — full CRUD for invoices and payments, report endpoints

---

## [1.2.0] — 2026-06-10 — Schedule Module

### Added
- Day view calendar with resource and staff columns
- Mini-calendar with gold dots on appointment days
- Resource and staff sidebar checklists (opt-in/opt-out)
- Appointment booking dialog with customer autocomplete
- Availability check with conflict warning
- SOAP Notes dialog (Subjective/Objective/Assessment/Plan, Treatment, Additional Charges)
- All Visits dialog — patient full history with filters
- Right-click context menu (Edit, Visit Notes, Cancel)
- Visit status pre-selection on reopen (fixed)
- Sticky sidebar state across navigation
- Auto-refresh every 2 minutes

### Fixed
- Angular Material dialog centering (CDK overlay at body level)
- `aria-hidden` focus conflict blocking dialog open
- Staff/resource columns disappearing on navigation return
- Double-open prevention

---

## [1.1.0] — 2026-06-09 — Admin Module UAT Fixes

### Added
- Status filter (Active/Inactive) on Staff list
- Charge code dropdown on Visit Types
- DOB max=today on Customer form
- Resource Hours: checkbox-based day selection, single Add button
- Audit columns on all tables: `created_by`, `updated_by`, `deleted_by`, `deleted_at`
- V2: `appointment_notes` table (SOAP notes)
- V3: Audit columns migration
- V4: `created_by` on all master tables

### Fixed
- Staff `active` and `canBookAppts` flags not saving (missing from UserServiceImpl.update)
- Resources showing 500 (lazy-loading @JsonIgnoreProperties fix)
- Visit Status blank on appointment reopen (timing fix — patch after statuses load)
- `email NOT NULL` violation (made optional in DB and backend)
- `CHAR` vs `VARCHAR` type mismatch on `color_hex` columns
- Duplicate class errors (`AppointmentServiceImpl`, `BillingServiceImpl` in wrong folders)
- `UserController.create()` wrong argument order

---

## [1.0.0] — 2026-06-07 — Initial Full-Stack Build

### Added
- **Database**: 17-table PostgreSQL schema with Flyway migrations
- **Backend**: Spring Boot 3.2 + Java 17
  - JWT authentication with BCrypt password hashing
  - Brute-force lockout (5 attempts → locked)
  - Appointment availability check (schedule hours + double-booking)
  - Billing service: invoice generation, payment allocation
  - Reports: daily/monthly/YTD summaries
- **Frontend**: Angular 18 standalone
  - Login with JWT
  - Shell with sidebar navigation
  - Admin screens: Staff, Resources, Customers, Visit Types, Statuses, Locations, Hours, Settings
- **Design**: jade/stone/gold design system, Cormorant Garamond + DM Sans

### Security
- Inactive staff cannot log in
- Inactive staff/resources blocked from booking
- Inactive customers blocked from invoices and payments

---

## [0.9.1] — 2026-06-06 — HTML Prototype Final

### Fixed
- `buildCalendar` call stack overflow
- `DAYS` duplicate declaration
- Conflict display showing `[object Object]`
- Staff columns not updating when toggled

---

## [0.9.0] — 2026-06-06 — HTML Prototype

### Added
- Complete single-page HTML prototype (10 files)
- Schedule: day view, week view, resource/staff columns
- Admin: staff, resources, visit types, statuses, customers, locations, hours
- Billing: invoices, payments, refunds
- Reports: daily/monthly/YTD
- Design system: serenity-shared.css
