import { Component, OnInit, signal, computed } from "@angular/core";
import { CommonModule } from "@angular/common";
import { FormsModule } from "@angular/forms";
import { ActivatedRoute, RouterLink } from "@angular/router";
import { HttpClient } from "@angular/common/http";
import { MatSnackBar, MatSnackBarModule } from "@angular/material/snack-bar";
import { environment } from "../../../../environments/environment";
import { AuthService } from "../../../core/services/auth.service";
import { NavLabelService } from "../../../core/services/nav-label.service";
import { AdminService } from "../../../core/services/admin.service";
import { BillingService } from "../../../core/services/billing.service";
import { ChargeCode, ReminderTemplate, SupportedLanguage, VisitStatus } from "../../../shared/models/admin.model";

/** All customisable nav routes with built-in defaults */
const NAV_DEFAULTS = [
  { group: "Operations",  route: "/schedule",             label: "Schedule",       icon: "📅" },
  { group: "Operations",  route: "/admin/customers",      label: "Customers",      icon: "👥" },
  { group: "Billing",     route: "/billing/invoices",     label: "Invoices",       icon: "🧾" },
  { group: "Billing",     route: "/billing/payments",     label: "Payments",       icon: "💳" },
  { group: "Billing",     route: "/billing/refunds",      label: "Refunds",        icon: "↩"  },
  { group: "Billing",     route: "/reports",              label: "Reports",        icon: "📊" },
  { group: "Admin",       route: "/admin/staff",          label: "Staff",          icon: "👤" },
  { group: "Admin",       route: "/admin/resources",      label: "Resources",      icon: "🏠" },
  { group: "Admin",       route: "/admin/visit-types",    label: "Appt Types",     icon: "🏷️" },
  { group: "Admin",       route: "/admin/visit-statuses", label: "Appt Status",    icon: "🔄" },
  { group: "Admin",       route: "/admin/locations",      label: "Locations",      icon: "📍" },
  { group: "Admin",       route: "/admin/resource-hours", label: "Resource Hours", icon: "🕐" },
  { group: "Admin",       route: "/admin/settings",       label: "Settings",       icon: "⚙️" },
];

@Component({
  selector: "app-settings",
  standalone: true,
  imports: [CommonModule, FormsModule, RouterLink, MatSnackBarModule],
  template: `
    <div>
      <div class="page-header">
        <div>
          <div class="page-title">IAM & Settings</div>
          <div class="page-subtitle">Security policy, permissions and system configuration</div>
        </div>
      </div>

      <!-- Tab bar -->
      <div class="tab-bar">
        <button class="tab-btn" [class.active]="tab() === 'general'"  (click)="tab.set('general')">
          ⚙️ General
        </button>
        <button class="tab-btn" [class.active]="tab() === 'security'" (click)="tab.set('security')">
          🔒 Security Policy
        </button>
        @if (auth.can('MODIFY_MENUS') || auth.isSuperAdmin()) {
          <button class="tab-btn" [class.active]="tab() === 'menus'"  (click)="openMenuTab()">
            🏷️ Menu Labels
          </button>
        }
        <button class="tab-btn" [class.active]="tab() === 'providers'" (click)="openProvidersTab()">
          💬 SMS Settings
        </button>
        <button class="tab-btn" [class.active]="tab() === 'email'" (click)="openEmailSettingsTab()">
          📧 Email Notifications
        </button>
        <button class="tab-btn" [class.active]="tab() === 'payments'" (click)="openStripeSettingsTab()">
          💳 Payment Settings
        </button>
        @if (((emailNotificationsEnabled() && emailSettingLoaded() && !emailSettingDirty()) || (smsEnabled() && smsSettingsLoaded()))) {
          <button class="tab-btn" [class.active]="tab() === 'emailTemplates'" (click)="openEmailTemplatesTab()">
            📝 Reminder Templates
          </button>
        }
      </div>

      <!-- ── Tab: General ─────────────────────────────────────────────── -->
      @if (tab() === 'general') {
        <div class="card" style="padding:24px;margin-top:16px;">
          @if (loading()) {
            <div style="text-align:center;padding:40px;color:var(--ink-light);">Loading…</div>
          } @else {
            <h4 class="sect">Practice Branding</h4>
            <div class="g2">
              <div class="form-group">
                <label class="form-label">Practice Name</label>
                <input class="form-control" [(ngModel)]="practiceName"/>
              </div>
            </div>

            <h4 class="sect" style="margin-top:24px;">Session</h4>
            <div class="g2">
              <div class="form-group">
                <label class="form-label">Auto-logout after inactivity</label>
                <div style="display:flex;align-items:center;gap:10px;">
                  <input type="number" class="form-control" [(ngModel)]="idleTimeoutMinutes"
                         min="1" max="1440" step="5" style="width:110px;"/>
                  <span style="font-size:13px;color:var(--ink-light);">minutes</span>
                </div>
                <div style="font-size:11px;color:var(--ink-light);margin-top:4px;">
                  Users are signed out after this many minutes with no activity.
                  A warning appears 60 seconds before. Default: 60 min.
                </div>
              </div>
            </div>

            <div style="margin-top:20px;padding:16px;background:var(--jade-mist);border-radius:var(--radius);font-size:13px;color:var(--jade);display:flex;justify-content:space-between;align-items:center;flex-wrap:wrap;gap:12px;">
              <span>ℹ️ Manage role permissions and access levels in the Roles panel.</span>
              <a class="btn btn-outline btn-sm" routerLink="/admin/roles">Configure Roles →</a>
            </div>

            <div style="margin-top:20px;display:flex;justify-content:flex-end;">
              <button class="btn btn-primary" (click)="save()" [disabled]="saving()">
                {{ saving() ? "Saving…" : "Save General Settings" }}
              </button>
            </div>
          }
        </div>
      }

      <!-- ── Tab: Security Policy ─────────────────────────────────────── -->
      @if (tab() === 'security') {
        <div class="card" style="padding:24px;margin-top:16px;">
          <h4 class="sect">Password Policy</h4>
          <div class="g2">
            <div class="form-group">
              <label class="form-label">Minimum Password Length</label>
              <input type="number" class="form-control" [(ngModel)]="minPassword" min="4" max="32"/>
            </div>
            <div class="form-group">
              <label class="form-label">Lock Account After (failed attempts)</label>
              <input type="number" class="form-control" [(ngModel)]="maxFails" min="1" max="20"/>
            </div>
          </div>
          <div style="margin-top:20px;display:flex;justify-content:flex-end;">
            <button class="btn btn-primary" (click)="save()" [disabled]="saving()">
              {{ saving() ? "Saving…" : "Save Security Policy" }}
            </button>
          </div>
        </div>
      }

      <!-- ── Tab: Menu Labels ──────────────────────────────────────────── -->
      @if (tab() === 'menus') {
        <div class="card" style="padding:24px;margin-top:16px;">
          <p style="font-size:13px;color:var(--ink-light);margin-bottom:20px;">
            Customise the sidebar menu names for your practice.
            Leave the field blank to keep the built-in default.
            Changes are visible immediately after saving.
          </p>

          @for (group of navGroups(); track group) {
            <div style="margin-bottom:24px;">
              <div class="group-title">{{ group }}</div>
              @for (item of navByGroup(group); track item.route) {
                <div class="label-row">
                  <div class="label-default">
                    <span style="font-size:16px;">{{ item.icon }}</span>
                    <span style="font-size:13px;font-weight:600;">{{ item.label }}</span>
                    <span style="font-size:11px;color:var(--ink-light);">(default)</span>
                  </div>
                  <div class="label-inputs">
                    <input class="form-control" style="width:160px;font-size:13px;padding:5px 8px;"
                           [placeholder]="item.label"
                           [(ngModel)]="menuDrafts[item.route].label"
                           (ngModelChange)="menuDirty[item.route] = true"/>
                    <input class="form-control" style="width:50px;font-size:16px;padding:5px 6px;text-align:center;"
                           [placeholder]="item.icon"
                           [(ngModel)]="menuDrafts[item.route].icon"
                           (ngModelChange)="menuDirty[item.route] = true"/>
                    <button class="btn btn-primary btn-sm"
                            [disabled]="!menuDirty[item.route] || menuSaving() === item.route"
                            (click)="saveMenuLabel(item)">
                      {{ menuSaving() === item.route ? "…" : "Save" }}
                    </button>
                    @if (isMenuCustomised(item.route)) {
                      <button class="btn btn-ghost btn-sm"
                              style="color:var(--ink-light);"
                              (click)="resetMenuLabel(item)">
                        Reset
                      </button>
                    }
                  </div>
                </div>
              }
            </div>
          }
        </div>
      }

      <!-- ── Tab: Tenant-owned Stripe payment settings ───────────────────── -->
      @if (tab() === 'payments') {
        <div class="card" style="padding:24px;margin-top:16px;">
          <h4 class="sect">💳 Your business Stripe account</h4>
          <p style="font-size:13px;color:var(--ink-light);margin-bottom:18px;">
            Enter API credentials issued by this business's Stripe account. Credentials are encrypted before they are stored and are never displayed again after saving.
          </p>
          @if (stripeSettingsLoaded()) {
            <div style="display:flex;align-items:center;justify-content:space-between;gap:16px;flex-wrap:wrap;padding:16px;background:var(--stone);border-radius:var(--radius);">
              <div>
                <div style="font-weight:600;font-size:14px;">Enable Stripe payments</div>
                <div style="font-size:12px;color:var(--ink-light);margin-top:4px;">Payments are processed directly in this business's Stripe account.</div>
              </div>
              <label style="display:flex;align-items:center;gap:8px;font-size:13px;font-weight:600;cursor:pointer;">
                <input type="checkbox" [ngModel]="stripeEnabledDraft()" (ngModelChange)="setStripeEnabledDraft($event)"/>
                {{ stripeEnabledDraft() ? 'Enabled' : 'Disabled' }}
              </label>
            </div>
            <div style="display:flex;justify-content:flex-end;margin-top:12px;">
              <button class="btn btn-primary" (click)="saveStripeSettings()" [disabled]="!stripeSettingsDirty() || savingStripeSettings()">
                {{ savingStripeSettings() ? 'Saving…' : 'Save Payment Settings' }}
              </button>
            </div>
            <div style="margin-top:22px;border-top:1px solid var(--stone-mid);padding-top:20px;">
              <h4 class="sect" style="margin:0 0 10px;">✨ Tenancy Features</h4>
              <div style="padding:16px;background:var(--stone);border-radius:var(--radius);">
                <div style="display:flex;align-items:center;justify-content:space-between;gap:16px;flex-wrap:wrap;">
                  <div>
                    <div style="font-weight:600;font-size:14px;">Add Tips in Payment (<code>ADD_TIPS</code>)</div>
                    <div style="font-size:12px;color:var(--ink-light);margin-top:4px;">Show a Tips field on payment screens, include tips in Stripe/manual payments and invoice totals, and exclude tips from service discounts.</div>
                  </div>
                  <label style="display:flex;align-items:center;gap:8px;font-size:13px;font-weight:600;cursor:pointer;">
                    <input type="checkbox" [ngModel]="addTipsDraft()" (ngModelChange)="setAddTipsDraft($event)"/>
                    {{ addTipsDraft() ? 'Enabled' : 'Disabled' }}
                  </label>
                </div>
                <div style="margin-top:12px;padding-top:12px;border-top:1px solid var(--stone-mid);display:flex;align-items:center;justify-content:space-between;gap:16px;flex-wrap:wrap;">
                  <div>
                    <div style="font-weight:600;font-size:13px;">Charge Code for Tips</div>
                    <div style="font-size:12px;color:var(--ink-light);margin-top:2px;">Charge code populated on the invoice Tips line item (falls back to <code>TIP</code> when unset).</div>
                  </div>
                  <select class="form-control" style="width:280px;max-width:100%;font-size:13px;"
                          [ngModel]="tipChargeCodeIdDraft()" (ngModelChange)="setTipChargeCodeDraft($event)">
                    <option [ngValue]="null">— Default (TIP) —</option>
                    @for (cc of chargeCodes(); track cc.id) {
                      <option [ngValue]="cc.id">{{ cc.code }} — {{ cc.description }}</option>
                    }
                  </select>
                </div>
              </div>
              <div style="display:flex;justify-content:flex-end;margin-top:10px;">
                <button class="btn btn-primary" (click)="saveAddTipsFeature()" [disabled]="!addTipsDirty() || savingAddTips()">
                  {{ savingAddTips() ? 'Saving…' : 'Save Feature Setting' }}
                </button>
              </div>
            </div>
            <div style="margin-top:22px;border-top:1px solid var(--stone-mid);padding-top:20px;">
              <div style="display:flex;align-items:center;justify-content:space-between;gap:12px;flex-wrap:wrap;">
                <div>
                  <h4 class="sect" style="margin:0 0 5px;">Stripe credentials</h4>
                  <div style="font-size:12px;color:var(--ink-light);">{{ stripeCredentialsConfigured() ? 'Credentials saved. Secret values are hidden.' : 'No Stripe credentials have been saved.' }}</div>
                </div>
                <span style="font-size:12px;font-weight:700;padding:5px 10px;border-radius:20px;background:{{ stripeAuthenticated() ? 'var(--jade-mist)' : 'var(--stone)' }};color:{{ stripeAuthenticated() ? 'var(--jade)' : 'var(--ink-light)' }};">
                  {{ stripeAuthenticated() ? 'Authenticated' : 'Not authenticated' }}
                </span>
              </div>
              @if (stripeCredentialsConfigured()) {
                <div style="font-size:13px;margin-top:12px;line-height:1.8;">
                  <div>Stripe account: <strong>{{ stripeAccountId() || 'Verified' }}</strong></div>
                  <div>Mode: <strong>{{ stripeKeyMode() }}</strong></div>
                  <div>Secret key: <strong>••••{{ stripeSecretLast4() }}</strong></div>
                  <div>Webhook signing secret: <strong>{{ stripeWebhookConfigured() ? 'Saved (hidden)' : 'Not configured' }}</strong></div>
                  @if (stripeLastAuthenticatedAt()) { <div>Last authentication: <strong>{{ stripeLastAuthenticatedAt() | date:'medium' }}</strong></div> }
                </div>
              }
              <div style="display:flex;gap:10px;flex-wrap:wrap;margin-top:16px;">
                <button class="btn btn-primary" (click)="openStripeCredentialsModal()">{{ stripeCredentialsConfigured() ? 'Replace Stripe Credentials' : 'Enter Stripe Credentials' }}</button>
                <button class="btn btn-outline btn-sm" (click)="refreshStripeStatus()" [disabled]="loadingStripeStatus()">{{ loadingStripeStatus() ? 'Refreshing…' : 'Refresh status' }}</button>
              </div>
              <p style="font-size:12px;color:var(--ink-light);margin-top:12px;">Stripe keys are encrypted at rest. The application never sends saved secret values back to the browser. To change credentials, enter new values in the secure popup.</p>
            </div>
            <div style="margin-top:22px;border-top:1px solid var(--stone-mid);padding-top:18px;">
              <h4 class="sect">Connection activity</h4>
              <div style="font-size:12px;color:var(--ink-light);line-height:1.8;">
                @for (entry of stripeActivity(); track $index) { <div>• {{ entry }}</div> }
                @if (stripeActivity().length === 0) { <div>No Stripe activity recorded yet.</div> }
              </div>
            </div>
          } @else {
            <div style="padding:28px;text-align:center;color:var(--ink-light);">Loading Stripe settings…</div>
          }
        </div>

        @if (showStripeCredentialsModal()) {
          <div style="position:fixed;inset:0;z-index:1200;background:rgba(15,23,42,.58);display:flex;align-items:center;justify-content:center;padding:18px;" (click)="closeStripeCredentialsModal()">
            <div class="card" style="width:min(620px,100%);max-height:90vh;overflow:auto;padding:24px;box-shadow:0 24px 80px rgba(0,0,0,.28);" (click)="$event.stopPropagation()">
              <div style="display:flex;justify-content:space-between;align-items:center;gap:12px;">
                <div><h3 style="margin:0;font-size:19px;">Connect your Stripe account</h3><p style="margin:5px 0 0;font-size:12px;color:var(--ink-light);">Credentials are validated with Stripe and encrypted before saving.</p></div>
                <button class="btn btn-ghost btn-sm" type="button" (click)="closeStripeCredentialsModal()">✕</button>
              </div>
              <div style="margin-top:18px;display:grid;gap:14px;">
                <div class="form-group"><label class="form-label">Publishable key</label><input class="form-control" autocomplete="off" spellcheck="false" placeholder="pk_test_… or pk_live_…" [(ngModel)]="stripeCredentialDraft.publishableKey" /></div>
                <div class="form-group"><label class="form-label">Secret key</label><input class="form-control" type="password" autocomplete="new-password" spellcheck="false" placeholder="sk_test_… or sk_live_…" [(ngModel)]="stripeCredentialDraft.secretKey" /></div>
                <div class="form-group"><label class="form-label">Webhook signing secret</label><input class="form-control" type="password" autocomplete="new-password" spellcheck="false" placeholder="whsec_…" [(ngModel)]="stripeCredentialDraft.webhookSecret" /></div>
              </div>
              <div style="padding:12px;background:var(--stone);border-radius:8px;margin-top:16px;font-size:12px;color:var(--ink-light);line-height:1.6;">
                Use keys from the same Stripe account and mode. In Stripe Dashboard, create a webhook endpoint for <strong>{{ stripeWebhookEndpoint() }}</strong> and subscribe to <strong>payment_intent.succeeded</strong>. Copy its signing secret here. Never share these values with anyone.
              </div>
              <div style="margin-top:14px;font-size:11px;color:var(--ink-light);">Authentication activity</div>
              <div style="max-height:76px;overflow:auto;font-size:11px;color:var(--ink-light);margin-top:4px;">
                @for (entry of stripeActivity().slice(0, 3); track $index) { <div>• {{ entry }}</div> }
                @if (stripeActivity().length === 0) { <div>Credential authentication attempts will be recorded here.</div> }
              </div>
              @if (stripeCredentialError()) { <div style="margin-top:12px;color:var(--danger,#b42318);font-size:13px;">{{ stripeCredentialError() }}</div> }
              <div style="display:flex;justify-content:flex-end;gap:10px;margin-top:20px;">
                <button class="btn btn-outline" type="button" (click)="closeStripeCredentialsModal()" [disabled]="savingStripeCredentials()">Cancel</button>
                <button class="btn btn-primary" type="button" (click)="saveAndAuthenticateStripe()" [disabled]="savingStripeCredentials()">
                  {{ savingStripeCredentials() ? 'Authenticating and saving…' : 'Authenticate & Save' }}
                </button>
              </div>
              <p style="font-size:11px;color:var(--ink-light);margin:14px 0 0;">For security, saved secret values cannot be viewed or copied later. Enter new values to replace them.</p>
            </div>
          </div>
        }
      }

      <!-- ── Tab: Tenant SMS subscription settings ───────────────────────── -->
      @if (tab() === 'providers') {
        <div class="card" style="padding:24px;margin-top:16px;">
          <h4 class="sect">💬 SMS Notifications</h4>
          @if (!smsSettingsLoaded()) {
            <div style="padding:24px;text-align:center;color:var(--ink-light);">Loading SMS settings…</div>
          } @else {
            <div style="padding:16px;background:var(--stone);border-radius:var(--radius);margin-bottom:16px;">
              <label class="checkbox-label" style="display:flex;align-items:center;gap:10px;font-size:14px;font-weight:600;cursor:pointer;">
                <input type="checkbox" [ngModel]="smsEnabledDraft()" (ngModelChange)="smsEnabledDraft.set($event)" [disabled]="savingSmsSettings()"/>
                <span>Enable SMS notification service</span>
              </label>
              <p style="font-size:12px;color:var(--ink-light);margin:8px 0 0 26px;">
                Messages are sent through the centrally managed Your Own CRM Telnyx account. Your business does not need its own Telnyx account or API key.
              </p>
            </div>
            <div class="g2">
              <div class="form-group">
                <label class="form-label">Assigned business phone number</label>
                <input class="form-control" [value]="smsSenderNumber() || 'Not assigned yet'" readonly/>
              </div>
              <div class="form-group">
                <label class="form-label">Included monthly SMS allowance</label>
                <input class="form-control" value="500 SMS segments per month" readonly/>
              </div>
            </div>
            <p style="font-size:12px;color:var(--ink-light);margin:8px 0 16px;">The allowance resets monthly. Individual message usage and provider costs are not displayed here. Long messages may count as multiple SMS segments.</p>
            <div style="display:flex;justify-content:flex-end;">
              <button class="btn btn-primary" (click)="saveSmsProvider()" [disabled]="smsEnabledDraft() === smsEnabled() || savingSmsSettings()">
                {{ savingSmsSettings() ? 'Saving…' : 'Save SMS Settings' }}
              </button>
            </div>
          }
        </div>
      }

      <!-- ── Tab: Email Notifications ───────────────────────────────────── -->
      @if (tab() === 'email') {
        <div class="card" style="padding:24px;margin-top:16px;">
          <h4 class="sect" style="margin-top:0;">Email notification service</h4>
          @if (!emailSettingLoaded()) {
            <div style="padding:24px;text-align:center;color:var(--ink-light);">Loading email settings…</div>
          } @else {
            <div style="padding:16px;background:var(--jade-mist);border-radius:var(--radius);margin-bottom:20px;">
              <label class="checkbox-label" style="display:flex;align-items:center;gap:10px;font-size:14px;font-weight:600;cursor:pointer;">
                <input type="checkbox" [ngModel]="emailNotificationsDraft()" (ngModelChange)="setEmailNotificationsDraft($event)" [disabled]="savingEmailSetting()" />
                <span>Enable Email notification service</span>
              </label>
              <p style="font-size:12px;color:var(--ink-light);margin:8px 0 0 26px;">
                When enabled, this business can send emails using the central Your Own CRM Resend account. When disabled, all tenant email sending is skipped.
              </p>
            </div>
            <div style="display:flex;justify-content:flex-end;gap:10px;margin-bottom:20px;">
              <button class="btn btn-primary" (click)="saveEmailSettings()" [disabled]="!emailSettingDirty() || savingEmailSetting()">
                {{ savingEmailSetting() ? "Saving…" : "Save Email Settings" }}
              </button>
            </div>
            @if (emailNotificationsEnabled() && !emailSettingDirty()) {
              <div style="padding:14px;background:#f0fdf4;border:1px solid #bbf7d0;border-radius:var(--radius);">
                <div style="font-weight:700;color:#166534;margin-bottom:4px;">Email notifications are enabled</div>
                <p style="font-size:13px;color:#166534;margin:0 0 10px;">Emails are sent through the centrally managed Resend account. Your business does not need its own Resend account or API key.</p>
                <button class="btn btn-outline" (click)="openTestEmailModal()">⚡ Send Test Email</button>
              </div>
            }
            @if (!emailNotificationsEnabled() && !emailSettingDirty()) {
              <p style="font-size:13px;color:var(--ink-light);margin:0;">Email notifications are disabled for this business. Enable the checkbox and save to activate email delivery.</p>
            }
            @if (emailSettingDirty()) {
              <p style="font-size:12px;color:#92400e;margin:0;">You have unsaved changes. Save settings before sending a test email or editing reminder templates.</p>
            }
          }
        </div>
      }

      <!-- ── Tab: Reminder Templates (available only after saved opt-in) ─── -->
      @if (tab() === 'emailTemplates' && ((emailNotificationsEnabled() && emailSettingLoaded() && !emailSettingDirty()) || (smsEnabled() && smsSettingsLoaded()))) {
        <div class="card" style="padding:24px;margin-top:16px;">
          <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:16px;">
            <div>
              <h4 class="sect" style="margin:0;">Multilingual Appointment Reminder Templates</h4>
              <p style="font-size:12px;color:var(--ink-light);margin-top:4px;">
                Create and manage reminder templates in multiple languages (English, Spanish, etc.) fetched from backend.
              </p>
            </div>
            <div style="display:flex;gap:10px;">
              <button class="btn btn-outline" (click)="triggerRemindersNow()" [disabled]="triggeringReminders()">
                {{ triggeringReminders() ? "Checking…" : "⚡ Trigger Reminders Now" }}
              </button>
              <button class="btn btn-primary" (click)="openTemplateModal()">+ Create Template</button>
            </div>
          </div>

          <table class="crm-table">
            <thead>
              <tr>
                <th>Template Name</th>
                <th>Channel</th>
                <th>Language</th>
                <th>Appointment Status</th>
                <th>Schedule Timing</th>
                <th>Subject / Content Preview</th>
                <th>Status</th>
                <th>Actions</th>
              </tr>
            </thead>
            <tbody>
              @for (t of templates(); track t.id) {
                <tr>
                  <td><strong>{{ t.name }}</strong></td>
                  <td>
                    <span class="badge" [ngClass]="t.channel === 'EMAIL' ? 'badge-info' : 'badge-success'">
                      {{ t.channel === 'EMAIL' ? '📧 Email' : '💬 SMS' }}
                    </span>
                  </td>
                  <td>
                    <span class="badge" style="background:#e0e7ff;color:#3730a3;">
                      {{ getLanguageName(t.languageCode) }} ({{ t.languageCode }})
                    </span>
                  </td>
                  <td>
                    <span class="badge" style="background:#f1f5f9;color:#334155;">
                      {{ getVisitStatusName(t.visitStatusId) }}
                    </span>
                  </td>
                  <td>
                    <span class="badge" style="background:#fef3c7;color:#92400e;">
                      ⏰ {{ formatTiming(t) }}
                    </span>
                  </td>
                  <td style="max-width:250px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;">
                    @if (t.subject) { <strong>[{{ t.subject }}]</strong> }
                    {{ t.body }}
                  </td>
                  <td>
                    <span class="badge" [ngClass]="t.active ? 'badge-success' : 'badge-danger'">
                      {{ t.active ? 'Active' : 'Inactive' }}
                    </span>
                  </td>
                  <td>
                    <button class="btn btn-ghost btn-sm btn-icon" (click)="openTemplateModal(t)">✏️</button>
                    <button class="btn btn-ghost btn-sm btn-icon" (click)="deleteTemplate(t)" style="color:var(--danger);">🗑️</button>
                  </td>
                </tr>
              }
              @if (!templates().length) {
                <tr>
                  <td colspan="8" style="text-align:center;padding:32px;color:var(--ink-light);">
                    No reminder templates created yet. Click "+ Create Template" to add one.
                  </td>
                </tr>
              }
            </tbody>
          </table>
        </div>
      }

      <!-- ── Template Edit Modal ────────────────────────────────────────── -->
      @if (showTemplateModal()) {
        <div class="crm-overlay" (click)="closeTemplateModal()">
          <div class="card" style="width:min(600px, 94vw);padding:24px;background:#fff;" (click)="$event.stopPropagation()">
            <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:16px;border-bottom:1px solid var(--stone-mid);padding-bottom:10px;">
              <h3 style="margin:0;font-size:18px;color:var(--jade);">
                {{ editingTemplate() ? "Edit Reminder Template" : "New Reminder Template" }}
              </h3>
              <button class="close-btn" (click)="closeTemplateModal()" style="border:none;background:none;font-size:18px;cursor:pointer;">✕</button>
            </div>

            <div class="g2">
              <div class="form-group" style="grid-column:1/-1;">
                <label class="form-label">Template Name *</label>
                <input class="form-control" [(ngModel)]="templateForm.name" placeholder="e.g. 24-Hour Appointment Reminder" />
              </div>
              <div class="form-group">
                <label class="form-label">Communication Channel *</label>
                <select class="form-control" [(ngModel)]="templateForm.channel">
                  <option value="EMAIL">Email</option>
                  <option value="SMS">SMS Text</option>
                </select>
              </div>
              <div class="form-group">
                <label class="form-label">Language *</label>
                <select class="form-control" [(ngModel)]="templateForm.languageCode">
                  @for (l of languages(); track l.code) {
                    <option [value]="l.code">{{ l.name }} ({{ l.code }})</option>
                  }
                </select>
              </div>
              <div class="form-group" style="grid-column:1/-1;">
                <label class="form-label">Appointment Status</label>
                <select class="form-control" [(ngModel)]="templateForm.visitStatusId">
                  <option [ngValue]="null">Any Non-Terminal Status (Default)</option>
                  @for (s of visitStatuses(); track s.id) {
                    <option [ngValue]="s.id">{{ s.name }}</option>
                  }
                </select>
              </div>

              <!-- Reminder Lead Time / Schedule Frequency -->
              <div class="form-group" style="grid-column:1/-1;">
                <label class="form-label">Reminder Lead Time / Schedule Frequency *</label>
                <div style="display:flex;gap:8px;align-items:center;">
                  <input type="number" class="form-control" style="width:100px;" [(ngModel)]="templateForm.timingValue" min="1" max="365" />
                  <select class="form-control" style="width:160px;" [(ngModel)]="templateForm.timingUnit">
                    <option value="MINUTES">Minutes Before</option>
                    <option value="HOURS">Hours Before</option>
                    <option value="DAYS">Days Before</option>
                    <option value="WEEKS">Weeks Before</option>
                  </select>
                  <span style="font-size:12px;color:var(--ink-light);">before appointment</span>
                </div>
                <div style="display:flex;gap:6px;margin-top:8px;">
                  <button type="button" class="btn btn-ghost btn-sm" (click)="setTimingPreset(2, 'HOURS')">2 Hours</button>
                  <button type="button" class="btn btn-ghost btn-sm" (click)="setTimingPreset(24, 'HOURS')">24 Hours</button>
                  <button type="button" class="btn btn-ghost btn-sm" (click)="setTimingPreset(48, 'HOURS')">48 Hours</button>
                  <button type="button" class="btn btn-ghost btn-sm" (click)="setTimingPreset(1, 'WEEKS')">1 Week</button>
                </div>
              </div>

              @if (templateForm.channel === 'EMAIL') {
                <div class="form-group" style="grid-column:1/-1;">
                  <label class="form-label">Email Subject Line *</label>
                  <input class="form-control" [(ngModel)]="templateForm.subject" placeholder="Reminder: Your upcoming appointment at {location_name}" />
                </div>
              }
              <div class="form-group" style="grid-column:1/-1;">
                <label class="form-label">Message Body *</label>
                <textarea class="form-control" rows="5" [(ngModel)]="templateForm.body" placeholder="Hi {customer_name}, this is a reminder for your appointment on {appointment_date} at {appointment_time}."></textarea>
                <div style="font-size:11px;color:var(--ink-light);margin-top:6px;">
                  Available placeholders: <code>&#123;customer_name&#125;</code>, <code>&#123;appointment_date&#125;</code>, <code>&#123;appointment_time&#125;</code>, <code>&#123;location_name&#125;</code>, <code>&#123;staff_name&#125;</code>
                </div>
              </div>
              <div class="form-group" style="grid-column:1/-1;">
                <label class="checkbox-label" style="display:flex;align-items:center;gap:6px;font-size:13px;cursor:pointer;">
                  <input type="checkbox" [(ngModel)]="templateForm.active" />
                  <span>Active Template</span>
                </label>
              </div>
            </div>

            <div style="margin-top:20px;display:flex;justify-content:flex-end;gap:10px;">
              <button class="btn btn-ghost" (click)="closeTemplateModal()">Cancel</button>
              <button class="btn btn-primary" (click)="saveTemplate()" [disabled]="savingTemplate()">
                {{ savingTemplate() ? "Saving…" : "Save Template" }}
              </button>
            </div>
          </div>
        </div>
      }

      <!-- ── Send Test Email Modal ───────────────────────────────────────── -->
      @if (showTestEmailModal()) {
        <div class="crm-overlay" (click)="closeTestEmailModal()">
          <div class="card" style="width:min(480px, 94vw);padding:24px;background:#fff;" (click)="$event.stopPropagation()">
            <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:16px;border-bottom:1px solid var(--stone-mid);padding-bottom:10px;">
              <h3 style="margin:0;font-size:18px;color:var(--jade);">
                ⚡ Test Email Dispatch
              </h3>
              <button class="close-btn" (click)="closeTestEmailModal()" style="border:none;background:none;font-size:18px;cursor:pointer;">✕</button>
            </div>

            <p style="font-size:13px;color:var(--ink-light);margin-bottom:16px;">
              Send a test email through the centrally managed Your Own CRM Resend account. No customer API key is required.
            </p>

            <div class="form-group">
              <label class="form-label">Recipient Email Address *</label>
              <input class="form-control" type="email" [(ngModel)]="testRecipientEmail" placeholder="your-email@example.com" />
            </div>

            <div style="margin-top:20px;display:flex;justify-content:flex-end;gap:10px;">
              <button class="btn btn-ghost" (click)="closeTestEmailModal()">Cancel</button>
              <button class="btn btn-primary" (click)="sendTestEmail()" [disabled]="testingEmail()">
                {{ testingEmail() ? "Sending…" : "Send Test Email" }}
              </button>
            </div>
          </div>
        </div>
      }
    </div>
  `,
  styles: [`
    .tab-bar { display:flex; gap:4px; border-bottom:2px solid var(--stone-mid); margin-top:4px; }
    .tab-btn  { padding:9px 18px; border:none; background:none; font-size:13px; font-weight:600;
                color:var(--ink-light); cursor:pointer; border-bottom:2px solid transparent;
                margin-bottom:-2px; transition:all .15s; border-radius:var(--radius) var(--radius) 0 0; }
    .tab-btn:hover  { color:var(--jade); background:var(--jade-mist); }
    .tab-btn.active { color:var(--jade); border-bottom-color:var(--jade); background:var(--jade-mist); }

    .sect { color:var(--jade); margin-bottom:14px; font-size:14px; }
    .g2   { display:grid; grid-template-columns:1fr 1fr; gap:16px; }

    .group-title { font-size:10px; font-weight:700; text-transform:uppercase; letter-spacing:.08em;
                   color:var(--jade); padding-bottom:6px; margin-bottom:10px;
                   border-bottom:1.5px solid var(--jade-mist); }
    .label-row   { display:flex; align-items:center; justify-content:space-between;
                   padding:8px 12px; background:var(--stone); border-radius:var(--radius);
                   margin-bottom:6px; gap:16px; flex-wrap:wrap; }
    .label-default { display:flex; align-items:center; gap:8px; min-width:160px; }
    .label-inputs  { display:flex; align-items:center; gap:6px; }
  `]
})
export class SettingsComponent implements OnInit {
  tab = signal<'general' | 'security' | 'menus' | 'providers' | 'email' | 'emailTemplates' | 'payments'>('general');

  // General
  practiceName       = "Your Own CRM";
  idleTimeoutMinutes = 60;
  // Security
  minPassword = 6;
  maxFails    = 5;

  saving    = signal(false);
  loading   = signal(false);

  // Menu labels tab
  menuSaving = signal<string | null>(null);
  menuDrafts: Record<string, { label: string; icon: string }> = {};
  menuDirty:  Record<string, boolean> = {};

  // External Providers
  showTestEmailModal = signal(false);
  testingEmail = signal(false);
  testRecipientEmail = '';
  // Persisted tenant setting and editable draft are deliberately separate.
  // No database row (or a failed load) must never be treated as enabled.
  emailNotificationsEnabled = signal(false);
  emailNotificationsDraft = signal(false);
  emailSettingLoaded = signal(false);
  emailSettingDirty = signal(false);
  savingEmailSetting = signal(false);
  stripeSettingsLoaded = signal(false);
  stripeEnabled = signal(false);
  stripeEnabledDraft = signal(false);
  stripeSettingsDirty = signal(false);
  savingStripeSettings = signal(false);
  addTipsEnabled = signal(false);
  addTipsDraft = signal(false);
  tipChargeCodeId = signal<number | null>(null);
  tipChargeCodeIdDraft = signal<number | null>(null);
  chargeCodes = signal<ChargeCode[]>([]);
  addTipsDirty = signal(false);
  savingAddTips = signal(false);
  connectingStripe = signal(false);
  loadingStripeStatus = signal(false);
  stripeConnected = signal(false);
  stripeChargesEnabled = signal(false);
  stripeAccountId = signal<string | null>(null);
  stripeCredentialsConfigured = signal(false);
  stripeAuthenticated = signal(false);
  stripeKeyMode = signal<string | null>(null);
  stripeSecretLast4 = signal<string | null>(null);
  stripeLastAuthenticatedAt = signal<string | null>(null);
  stripeWebhookConfigured = signal(false);
  showStripeCredentialsModal = signal(false);
  savingStripeCredentials = signal(false);
  stripeCredentialError = signal<string | null>(null);
  stripeActivity = signal<string[]>([]);
  stripeCredentialDraft = { publishableKey: '', secretKey: '', webhookSecret: '' };
  stripeTenantId = signal<string | null>(null);
  stripeWebhookEndpoint = () => `${environment.apiUrl}/stripe/webhook/${this.stripeTenantId() ?? 'TENANT_ID'}`;
  smsEnabled = signal(false);
  smsEnabledDraft = signal(false);
  smsSettingsLoaded = signal(false);
  smsSenderNumber = signal('');
  smsMonthlyLimit = signal(500);
  savingSmsSettings = signal(false);

  // Reminder Templates
  templates = signal<ReminderTemplate[]>([]);
  languages = signal<SupportedLanguage[]>([]);
  visitStatuses = signal<VisitStatus[]>([]);
  showTemplateModal = signal(false);
  editingTemplate = signal(false);
  triggeringReminders = signal(false);
  savingTemplate = signal(false);
  selectedTemplate: ReminderTemplate | null = null;
  templateForm: ReminderTemplate = { name: '', channel: 'EMAIL', languageCode: 'en', subject: '', body: '', timingValue: 24, timingUnit: 'HOURS', visitStatusId: null, active: true };

  navGroups = computed(() => [...new Set(NAV_DEFAULTS.map(d => d.group))]);
  navByGroup(group: string) { return NAV_DEFAULTS.filter(d => d.group === group); }

  constructor(
    private http:      HttpClient,
    private snack:     MatSnackBar,
    public  auth:      AuthService,
    public  navLabels: NavLabelService,
    private adminSvc:  AdminService,
    private billingSvc: BillingService,
    private route: ActivatedRoute
  ) {
    // Initialise drafts from current overrides
    NAV_DEFAULTS.forEach(d => {
      this.menuDrafts[d.route] = {
        label: navLabels.label(d.route, ''),
        icon:  navLabels.icon(d.route, ''),
      };
      this.menuDirty[d.route] = false;
    });
  }

  ngOnInit() {
    this.load();
    this.route.queryParamMap.subscribe(params => {
      if (params.get('tab') === 'payments' || params.has('stripe')) {
        this.openStripeSettingsTab();
      }
    });
  }

  load() {
    this.loading.set(true);
    this.http.get<any>(`${environment.apiUrl}/settings`).subscribe({
      next: res => {
        this.loading.set(false);
        this.practiceName       = res.practiceName;
        this.minPassword        = res.minPasswordLength;
        this.maxFails           = res.maxFailedLogins;
        this.idleTimeoutMinutes = res.idleTimeoutMinutes ?? 60;
      },
      error: () => {
        this.loading.set(false);
        this.snack.open("Failed to load settings.", "×", { duration: 3000 });
      }
    });
  }

  save() {
    this.saving.set(true);
    this.http.put<any>(`${environment.apiUrl}/settings`, {
      practiceName:      this.practiceName,
      minPasswordLength: this.minPassword,
      maxFailedLogins:   this.maxFails,
      idleTimeoutMinutes: this.idleTimeoutMinutes,
    }).subscribe({
      next: res => {
        this.saving.set(false);
        this.practiceName       = res.practiceName;
        this.minPassword        = res.minPasswordLength;
        this.maxFails           = res.maxFailedLogins;
        this.idleTimeoutMinutes = res.idleTimeoutMinutes ?? 60;
        this.snack.open("Settings saved.", "×", { duration: 3000 });
        this.auth.loadMe().subscribe();
      },
      error: err => {
        this.saving.set(false);
        this.snack.open(err.error?.message ?? "Failed to save.", "×", { duration: 3000 });
      }
    });
  }

  openMenuTab() {
    this.tab.set('menus');
    this.navLabels.load().subscribe(() => {
      NAV_DEFAULTS.forEach(d => {
        const customLabel = this.navLabels.label(d.route, '');
        const customIcon  = this.navLabels.icon(d.route, '');
        if (!this.menuDirty[d.route]) {
          this.menuDrafts[d.route] = { label: customLabel === d.label ? '' : customLabel, icon: customIcon === d.icon ? '' : customIcon };
        }
      });
    });
  }

  isMenuCustomised(route: string): boolean {
    return this.navLabels.all().some(o => o.route === route);
  }

  saveMenuLabel(item: typeof NAV_DEFAULTS[0]) {
    const draft = this.menuDrafts[item.route];
    const label = draft.label.trim() || item.label;   // blank → use default
    const icon  = draft.icon.trim()  || item.icon;
    this.menuSaving.set(item.route);
    this.navLabels.save(item.route, label, icon).subscribe({
      next: () => {
        this.menuSaving.set(null);
        this.menuDirty[item.route] = false;
        this.snack.open(`"${label}" saved.`, "×", { duration: 2000 });
      },
      error: () => {
        this.menuSaving.set(null);
        this.snack.open("Could not save label.", "×", { duration: 3000 });
      }
    });
  }

  resetMenuLabel(item: typeof NAV_DEFAULTS[0]) {
    this.navLabels.reset(item.route).subscribe(() => {
      this.menuDrafts[item.route] = { label: '', icon: '' };
      this.menuDirty[item.route]  = false;
      this.snack.open("Reset to default.", "×", { duration: 2000 });
    });
  }

  // ── Providers tab logic ───────────────────────────────────────────────────
  openProvidersTab() {
    this.tab.set('providers');
    this.smsSettingsLoaded.set(false);
    this.adminSvc.getTenantSmsSettings().subscribe({
      next: settings => {
        this.smsEnabled.set(!!settings.smsEnabled);
        this.smsEnabledDraft.set(!!settings.smsEnabled);
        this.smsSenderNumber.set(settings.senderNumber || '');
        this.smsMonthlyLimit.set(settings.monthlySmsLimit || 500);
        this.smsSettingsLoaded.set(true);
      },
      error: () => {
        this.smsSettingsLoaded.set(true);
        this.snack.open('Failed to load SMS settings.', '×', { duration: 3000 });
      }
    });
  }

  openTestEmailModal() {
    if (!this.emailSettingLoaded() || !this.emailNotificationsEnabled() || this.emailSettingDirty()) return;
    this.showTestEmailModal.set(true);
  }

  closeTestEmailModal() {
    this.showTestEmailModal.set(false);
  }

  sendTestEmail() {
    if (!this.testRecipientEmail || !this.testRecipientEmail.includes('@')) {
      this.snack.open("Please enter a valid recipient email address.", "×", { duration: 3000 });
      return;
    }
    this.testingEmail.set(true);
    this.adminSvc.testEmailProvider({
      toEmail: this.testRecipientEmail
    }).subscribe({
      next: res => {
        this.testingEmail.set(false);
        this.closeTestEmailModal();
        this.snack.open(res.message || "Test email sent successfully!", "×", { duration: 5000 });
      },
      error: err => {
        this.testingEmail.set(false);
        this.snack.open(err.error?.message || "Failed to send test email.", "×", { duration: 5000 });
      }
    });
  }

  triggerRemindersNow() {
    this.triggeringReminders.set(true);
    this.adminSvc.triggerRemindersNow().subscribe({
      next: res => {
        this.triggeringReminders.set(false);
        this.snack.open(res.message || "Reminder check completed.", "×", { duration: 5000 });
      },
      error: () => {
        this.triggeringReminders.set(false);
        this.snack.open("Failed to trigger reminder check.", "×", { duration: 3000 });
      }
    });
  }

  saveSmsProvider() {
    this.savingSmsSettings.set(true);
    this.adminSvc.updateTenantSmsSettings(this.smsEnabledDraft()).subscribe({
      next: settings => {
        this.smsEnabled.set(!!settings.smsEnabled);
        this.smsEnabledDraft.set(!!settings.smsEnabled);
        this.smsSenderNumber.set(settings.senderNumber || '');
        this.smsMonthlyLimit.set(settings.monthlySmsLimit || 500);
        this.savingSmsSettings.set(false);
        this.snack.open('SMS settings saved.', '×', { duration: 3000 });
      },
      error: err => {
        this.savingSmsSettings.set(false);
        this.snack.open(err.error?.message || 'Failed to save SMS settings.', '×', { duration: 4000 });
      }
    });
  }

  // ── Tenant Stripe settings ─────────────────────────────────────────────────
  openStripeSettingsTab() {
    this.tab.set('payments');
    this.stripeSettingsLoaded.set(false);
    this.billingSvc.getStripeActivity().subscribe({
      next: rows => this.stripeActivity.set((rows || []).slice(0, 8).map((r: any) => `${r.createdAt ? new Date(r.createdAt).toLocaleString() : ''}: ${String(r.action || 'Stripe activity').replaceAll('_', ' ').toLowerCase()}`)),
      error: () => this.stripeActivity.set([])
    });
    this.adminSvc.getChargeCodes(true).subscribe({
      next: rows => this.chargeCodes.set(rows || []),
      error: () => this.chargeCodes.set([])
    });
    this.loadTenantFeatureSettings();
    this.billingSvc.getStripeConnectStatus().subscribe({
      next: status => {
        const enabled = status?.enabled === true;
        this.stripeEnabled.set(enabled);
        this.stripeEnabledDraft.set(enabled);
        this.stripeSettingsDirty.set(false);
        this.applyStripeStatus(status);
        this.stripeSettingsLoaded.set(true);
      },
      error: err => {
        this.stripeSettingsLoaded.set(false);
        this.snack.open(err.error?.message ?? 'Could not load Stripe settings.', '×', { duration: 4500 });
      }
    });
  }

  private loadTenantFeatureSettings() {
    this.billingSvc.getTenantFeatures().subscribe({
      next: res => {
        const tipOn = res?.features?.['ADD_TIPS'] === true;
        const ccId = res?.tipChargeCodeId ?? null;
        this.addTipsEnabled.set(tipOn);
        this.addTipsDraft.set(tipOn);
        this.tipChargeCodeId.set(ccId);
        this.tipChargeCodeIdDraft.set(ccId);
        this.addTipsDirty.set(false);
      },
      error: () => {
        this.addTipsEnabled.set(false);
        this.addTipsDraft.set(false);
        this.tipChargeCodeId.set(null);
        this.tipChargeCodeIdDraft.set(null);
        this.addTipsDirty.set(false);
      }
    });
  }

  setStripeEnabledDraft(enabled: boolean) {
    this.stripeEnabledDraft.set(enabled === true);
    this.stripeSettingsDirty.set(this.stripeEnabledDraft() !== this.stripeEnabled());
  }

  setAddTipsDraft(enabled: boolean) {
    this.addTipsDraft.set(enabled === true);
    this.updateAddTipsDirty();
  }

  setTipChargeCodeDraft(chargeCodeId: number | null) {
    this.tipChargeCodeIdDraft.set(chargeCodeId ?? null);
    this.updateAddTipsDirty();
  }

  private updateAddTipsDirty() {
    this.addTipsDirty.set(
      this.addTipsDraft() !== this.addTipsEnabled()
      || this.tipChargeCodeIdDraft() !== this.tipChargeCodeId()
    );
  }

  saveAddTipsFeature() {
    if (!this.addTipsDirty() || this.savingAddTips()) return;
    this.savingAddTips.set(true);
    this.billingSvc.updateTenantFeature('ADD_TIPS', this.addTipsDraft(), this.tipChargeCodeIdDraft()).subscribe({
      next: res => {
        const enabled = res?.features?.['ADD_TIPS'] === true;
        const ccId = res?.tipChargeCodeId ?? null;
        this.addTipsEnabled.set(enabled);
        this.addTipsDraft.set(enabled);
        this.tipChargeCodeId.set(ccId);
        this.tipChargeCodeIdDraft.set(ccId);
        this.addTipsDirty.set(false);
        this.savingAddTips.set(false);
        this.snack.open(enabled ? 'Tip settings saved and enabled.' : 'Tip settings saved (disabled).', '×', { duration: 3500 });
      },
      error: err => {
        this.savingAddTips.set(false);
        this.snack.open(err.error?.message ?? 'Could not update tenant feature.', '×', { duration: 4500 });
      }
    });
  }

  saveStripeSettings() {
    if (!this.stripeSettingsLoaded() || !this.stripeSettingsDirty() || this.savingStripeSettings()) return;
    this.savingStripeSettings.set(true);
    this.billingSvc.updateStripeSettings(this.stripeEnabledDraft()).subscribe({
      next: status => {
        this.stripeEnabled.set(status?.enabled === true);
        this.stripeEnabledDraft.set(status?.enabled === true);
        this.stripeSettingsDirty.set(false);
        this.applyStripeStatus(status);
        this.savingStripeSettings.set(false);
        this.snack.open(this.stripeEnabled() ? 'Stripe payments enabled for this business.' : 'Stripe payments disabled for this business.', '×', { duration: 3500 });
      },
      error: err => {
        this.savingStripeSettings.set(false);
        this.snack.open(err.error?.message ?? 'Could not save Stripe settings.', '×', { duration: 5000 });
      }
    });
  }

  refreshStripeStatus() {
    this.loadingStripeStatus.set(true);
    this.loadTenantFeatureSettings();
    this.billingSvc.getStripeConnectStatus().subscribe({
      next: status => {
        this.applyStripeStatus(status);
        this.loadingStripeStatus.set(false);
        this.snack.open('Stripe account status refreshed.', '×', { duration: 2500 });
      },
      error: err => {
        this.loadingStripeStatus.set(false);
        this.snack.open(err.error?.message ?? 'Unable to refresh Stripe status.', '×', { duration: 4500 });
      }
    });
  }

  private applyStripeStatus(status: any) {
    this.stripeTenantId.set(status?.tenantId ?? null);
    this.stripeConnected.set(status?.configured === true);
    this.stripeChargesEnabled.set(status?.authenticated === true);
    this.stripeAccountId.set(status?.accountId ?? null);
    this.stripeCredentialsConfigured.set(status?.configured === true);
    this.stripeAuthenticated.set(status?.authenticated === true);
    this.stripeKeyMode.set(status?.keyMode ?? null);
    this.stripeSecretLast4.set(status?.secretKeyLast4 ?? null);
    this.stripeLastAuthenticatedAt.set(status?.lastAuthenticatedAt ?? null);
    this.stripeWebhookConfigured.set(status?.webhookConfigured === true);
  }

  openStripeCredentialsModal() {
    this.stripeCredentialDraft = { publishableKey: '', secretKey: '', webhookSecret: '' };
    this.stripeCredentialError.set(null);
    this.showStripeCredentialsModal.set(true);
  }

  closeStripeCredentialsModal() {
    if (this.savingStripeCredentials()) return;
    this.showStripeCredentialsModal.set(false);
    this.stripeCredentialDraft = { publishableKey: '', secretKey: '', webhookSecret: '' };
  }

  saveAndAuthenticateStripe() {
    const draft = this.stripeCredentialDraft;
    if (!draft.publishableKey.trim() || !draft.secretKey.trim() || !draft.webhookSecret.trim()) {
      this.stripeCredentialError.set('Enter all three Stripe credential values.'); return;
    }
    this.savingStripeCredentials.set(true);
    this.stripeCredentialError.set(null);
    this.billingSvc.saveStripeCredentials(draft).subscribe({
      next: status => {
        this.applyStripeStatus(status);
        this.savingStripeCredentials.set(false);
        this.showStripeCredentialsModal.set(false);
        this.stripeCredentialDraft = { publishableKey: '', secretKey: '', webhookSecret: '' };
        this.stripeActivity.update(rows => [`${new Date().toLocaleString()}: Stripe credentials authenticated and encrypted successfully.`, ...rows].slice(0, 8));
        this.snack.open('Stripe authenticated. Credentials encrypted and saved for this business.', '×', { duration: 4500 });
      },
      error: err => {
        this.savingStripeCredentials.set(false);
        this.stripeCredentialError.set(err.error?.message ?? 'Stripe authentication failed. Verify the keys and try again.');
        this.stripeActivity.update(rows => [`${new Date().toLocaleString()}: Stripe authentication failed. Credentials were not saved.`, ...rows].slice(0, 8));
      }
    });
  }

  // ── Email Settings tab logic ───────────────────────────────────────────────
  openEmailSettingsTab() {
    this.tab.set('email');
    this.emailSettingLoaded.set(false);
    this.emailSettingDirty.set(false);
    this.adminSvc.getTenantEmailSettings().subscribe({
      next: settings => {
        const enabled = settings?.emailEnabled === true;
        this.emailNotificationsEnabled.set(enabled);
        this.emailNotificationsDraft.set(enabled);
        this.emailSettingLoaded.set(true);
        this.emailSettingDirty.set(false);
        if (enabled) this.loadEmailTemplates();
        else this.templates.set([]);
      },
      error: err => {
        this.emailNotificationsEnabled.set(false);
        this.emailNotificationsDraft.set(false);
        this.emailSettingLoaded.set(false);
        this.emailSettingDirty.set(false);
        this.snack.open(err.error?.message ?? "Failed to load email settings. Email remains disabled until settings can be loaded.", "×", { duration: 4000 });
      }
    });
  }

  setEmailNotificationsDraft(enabled: boolean) {
    this.emailNotificationsDraft.set(enabled === true);
    this.emailSettingDirty.set(this.emailNotificationsDraft() !== this.emailNotificationsEnabled());
  }

  saveEmailSettings() {
    if (!this.emailSettingLoaded() || !this.emailSettingDirty() || this.savingEmailSetting()) return;
    const requestedValue = this.emailNotificationsDraft();
    this.savingEmailSetting.set(true);
    this.adminSvc.updateTenantEmailSettings(requestedValue).subscribe({
      next: settings => {
        const savedValue = settings?.emailEnabled === true;
        this.emailNotificationsEnabled.set(savedValue);
        this.emailNotificationsDraft.set(savedValue);
        this.emailSettingDirty.set(false);
        this.savingEmailSetting.set(false);
        if (savedValue) {
          this.loadEmailTemplates();
        } else {
          this.templates.set([]);
          this.closeTemplateModal();
          this.closeTestEmailModal();
          if (this.tab() === 'emailTemplates') this.tab.set('email');
        }
        this.snack.open(savedValue ? "Email notification setting saved and enabled." : "Email notification setting saved and disabled.", "×", { duration: 3500 });
      },
      error: err => {
        // Keep the persisted state unchanged and do not expose test/template actions.
        this.savingEmailSetting.set(false);
        this.snack.open(err.error?.message ?? "Could not save email settings. The previous saved setting is unchanged.", "×", { duration: 5000 });
      }
    });
  }

  openEmailTemplatesTab() {
    const emailReady = this.emailSettingLoaded() && this.emailNotificationsEnabled() && !this.emailSettingDirty();
    const smsReady = this.smsSettingsLoaded() && this.smsEnabled();
    if (!emailReady && !smsReady) {
      this.tab.set(this.smsEnabled() ? 'providers' : 'email');
      return;
    }
    this.tab.set('emailTemplates');
    this.loadEmailTemplates();
  }

  loadEmailTemplates() {
    this.adminSvc.getSupportedLanguages().subscribe(langs => this.languages.set(langs));
    this.adminSvc.getVisitStatuses().subscribe(statuses => this.visitStatuses.set(statuses));
    this.adminSvc.getReminderTemplates().subscribe({
      next: templates => this.templates.set(templates),
      error: err => this.snack.open(err.error?.message ?? "Failed to load reminder templates.", "×", { duration: 3000 })
    });
  }

  getVisitStatusName(id?: number | null): string {
    if (id == null) return "Any Non-Terminal";
    const found = this.visitStatuses().find(s => s.id === id);
    return found ? found.name : `#${id}`;
  }

  getLanguageName(code: string): string {
    const found = this.languages().find(l => l.code === code);
    return found ? found.name : code;
  }

  formatTiming(t: ReminderTemplate): string {
    const val = t.timingValue ?? 24;
    const unit = (t.timingUnit ?? 'HOURS').toLowerCase();
    return `${val} ${unit} before`;
  }

  setTimingPreset(val: number, unit: string) {
    this.templateForm.timingValue = val;
    this.templateForm.timingUnit = unit;
  }

  openTemplateModal(t?: ReminderTemplate) {
    this.editingTemplate.set(!!t);
    this.selectedTemplate = t ?? null;
    if (t) {
      this.templateForm = {
        ...t,
        timingValue: t.timingValue ?? 24,
        timingUnit: t.timingUnit ?? 'HOURS',
        visitStatusId: t.visitStatusId ?? null
      };
    } else {
      this.templateForm = { name: '', channel: 'EMAIL', languageCode: 'en', subject: '', body: '', timingValue: 24, timingUnit: 'HOURS', visitStatusId: null, active: true };
    }
    this.showTemplateModal.set(true);
  }

  closeTemplateModal() {
    this.showTemplateModal.set(false);
  }

  saveTemplate() {
    if (!this.templateForm.name || !this.templateForm.body) {
      this.snack.open("Please fill in template name and body.", "×", { duration: 3000 });
      return;
    }
    this.savingTemplate.set(true);
    this.adminSvc.saveReminderTemplate(this.templateForm).subscribe({
      next: () => {
        this.savingTemplate.set(false);
        this.closeTemplateModal();
        this.snack.open("Reminder template saved.", "×", { duration: 3000 });
        this.loadEmailTemplates();
      },
      error: err => {
        this.savingTemplate.set(false);
        this.snack.open(err.error?.message ?? "Failed to save template.", "×", { duration: 3000 });
      }
    });
  }

  deleteTemplate(t: ReminderTemplate) {
    if (!t.id || !confirm(`Delete template "${t.name}"?`)) return;
    this.adminSvc.deleteReminderTemplate(t.id).subscribe({
      next: () => {
        this.snack.open("Template deleted.", "×", { duration: 2000 });
        this.loadEmailTemplates();
      },
      error: () => this.snack.open("Failed to delete template.", "×", { duration: 3000 })
    });
  }
}

