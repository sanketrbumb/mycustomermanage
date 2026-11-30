import { Component, OnInit, signal, computed } from "@angular/core";
import { CommonModule } from "@angular/common";
import { FormsModule } from "@angular/forms";
import { RouterLink } from "@angular/router";
import { HttpClient } from "@angular/common/http";
import { MatSnackBar, MatSnackBarModule } from "@angular/material/snack-bar";
import { environment } from "../../../../environments/environment";
import { AuthService } from "../../../core/services/auth.service";
import { NavLabelService } from "../../../core/services/nav-label.service";
import { AdminService } from "../../../core/services/admin.service";
import { ExternalProvider, ReminderTemplate, SupportedLanguage } from "../../../shared/models/admin.model";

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
          ✉️ Email/SMS Providers
        </button>
        <button class="tab-btn" [class.active]="tab() === 'templates'" (click)="openTemplatesTab()">
          📋 Reminder Templates
        </button>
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

      <!-- ── Tab: Email / SMS Providers ─────────────────────────────────── -->
      @if (tab() === 'providers') {
        <div class="card" style="padding:24px;margin-top:16px;">
          <p style="font-size:13px;color:var(--ink-light);margin-bottom:20px;">
            Link external email service providers (SMTP/SendGrid) or SMS gateways (Twilio/AWS SNS) to send bulk automated appointment reminders.
          </p>

          <!-- Email Provider Section -->
          <h4 class="sect">📧 External Email Service Provider</h4>
          <div class="g2">
            <div class="form-group">
              <label class="form-label">Provider Type / Name</label>
              <select class="form-control" [(ngModel)]="emailProvider.providerName">
                <option value="Resend">Resend API (Resend.com)</option>
                <option value="SendGrid">SendGrid API</option>
                <option value="SMTP">SMTP Server</option>
                <option value="AWS SES">AWS SES</option>
                <option value="Mailgun">Mailgun API</option>
              </select>
            </div>
            <div class="form-group">
              <label class="form-label">From / Sender Email Address *</label>
              <input class="form-control" [(ngModel)]="emailConfig.fromEmail" placeholder="onboarding@resend.dev" />
            </div>

            @if (emailProvider.providerName === 'Resend') {
              <div class="form-group" style="grid-column:1/-1;">
                <label class="form-label">Resend API Key *</label>
                <input type="password" class="form-control" [(ngModel)]="emailConfig.apiKey" placeholder="re_xxxxxxxxxxxx" />
                <div style="font-size:11px;color:var(--ink-light);margin-top:4px;">
                  Obtain or manage your API keys at <a href="https://resend.com/api-keys" target="_blank" style="color:var(--jade);">resend.com/api-keys</a>.
                </div>
              </div>
              <div class="form-group">
                <label class="form-label">Sender Display Name</label>
                <input class="form-control" [(ngModel)]="emailConfig.fromName" placeholder="Your Own CRM" />
              </div>
            } @else if (emailProvider.providerName === 'SendGrid') {
              <div class="form-group" style="grid-column:1/-1;">
                <label class="form-label">SendGrid API Key *</label>
                <input type="password" class="form-control" [(ngModel)]="emailConfig.apiKey" placeholder="SG.xxxxxxxx" />
              </div>
            } @else if (emailProvider.providerName === 'SMTP') {
              <div class="form-group">
                <label class="form-label">SMTP Host / Server</label>
                <input class="form-control" [(ngModel)]="emailConfig.host" placeholder="smtp.mailprovider.com" />
              </div>
              <div class="form-group">
                <label class="form-label">SMTP Port</label>
                <input type="number" class="form-control" [(ngModel)]="emailConfig.port" placeholder="587" />
              </div>
              <div class="form-group">
                <label class="form-label">Username / Account</label>
                <input class="form-control" [(ngModel)]="emailConfig.username" placeholder="username" />
              </div>
              <div class="form-group">
                <label class="form-label">Password / Secret</label>
                <input type="password" class="form-control" [(ngModel)]="emailConfig.password" placeholder="••••••••••••" />
              </div>
            }
          </div>

          @if (emailProvider.providerName === 'Resend') {
            <div style="margin-top:12px;padding:12px;background:#f0fdf4;border:1px solid #bbf7d0;border-radius:var(--radius);font-size:12px;color:#166534;">
              ⚡ <strong>Resend API Integration Ready:</strong> By default, test emails use <code>onboarding&#64;resend.dev</code>. To send emails to external recipients, verify your practice domain under <a href="https://resend.com/domains" target="_blank" style="color:#15803d;font-weight:bold;">resend.com/domains</a>.
            </div>
          }

          <div style="margin-top:16px;display:flex;justify-content:space-between;align-items:center;flex-wrap:wrap;gap:10px;">
            <label class="checkbox-label" style="display:flex;align-items:center;gap:6px;font-size:13px;cursor:pointer;">
              <input type="checkbox" [(ngModel)]="emailProvider.active" />
              <span>Enable Email Service Provider</span>
            </label>
            <div style="display:flex;gap:10px;">
              <button class="btn btn-outline" (click)="openTestEmailModal()">⚡ Send Test Email</button>
              <button class="btn btn-primary" (click)="saveEmailProvider()" [disabled]="savingProvider() === 'EMAIL'">
                {{ savingProvider() === 'EMAIL' ? "Saving…" : "Save Email Provider" }}
              </button>
            </div>
          </div>

          <hr style="margin:24px 0;border:0;border-top:1px solid var(--stone-mid);" />

          <!-- SMS Provider Section -->
          <h4 class="sect">💬 External SMS Text Service Provider</h4>
          <div class="g2">
            <div class="form-group">
              <label class="form-label">Provider Name</label>
              <select class="form-control" [(ngModel)]="smsProvider.providerName">
                <option value="Twilio">Twilio</option>
                <option value="AWS SNS">AWS SNS</option>
                <option value="Plivo">Plivo</option>
                <option value="Custom HTTP">Custom HTTP Gateway</option>
              </select>
            </div>
            <div class="form-group">
              <label class="form-label">Account SID / Key ID</label>
              <input class="form-control" [(ngModel)]="smsConfig.accountSid" placeholder="ACxxxxxxxxxxxxxxxxxxxxxxxx" />
            </div>
            <div class="form-group">
              <label class="form-label">Auth Token / Secret Key</label>
              <input type="password" class="form-control" [(ngModel)]="smsConfig.authToken" placeholder="••••••••••••" />
            </div>
            <div class="form-group">
              <label class="form-label">From Phone Number / Sender ID</label>
              <input class="form-control" [(ngModel)]="smsConfig.fromNumber" placeholder="+18005550199" />
            </div>
          </div>

          <div style="margin-top:16px;display:flex;justify-content:space-between;align-items:center;">
            <label class="checkbox-label" style="display:flex;align-items:center;gap:6px;font-size:13px;cursor:pointer;">
              <input type="checkbox" [(ngModel)]="smsProvider.active" />
              <span>Enable SMS Service Provider</span>
            </label>
            <button class="btn btn-primary" (click)="saveSmsProvider()" [disabled]="savingProvider() === 'SMS'">
              {{ savingProvider() === 'SMS' ? "Saving…" : "Save SMS Provider" }}
            </button>
          </div>
        </div>
      }

      <!-- ── Tab: Reminder Templates ────────────────────────────────────── -->
      @if (tab() === 'templates') {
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
                    <span class="badge" style="background:#fef3c7;color:#92400e;">
                      ⏰ {{ formatTiming(t) }}
                    </span>
                  </td>
                  <td style="max-width:250px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;">
                    @if (t.subject) {
                      <strong>[{{ t.subject }}]</strong>
                    }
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
                  <td colspan="7" style="text-align:center;padding:32px;color:var(--ink-light);">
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
              Send an instant integration test email via <strong>{{ emailProvider.providerName }}</strong>.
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
  tab = signal<'general' | 'security' | 'menus' | 'providers' | 'templates'>('general');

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
  savingProvider = signal<string | null>(null);
  showTestEmailModal = signal(false);
  testingEmail = signal(false);
  testRecipientEmail = '';
  emailProvider: ExternalProvider = { providerType: 'EMAIL', providerName: 'Resend', configJson: '{}', active: true };
  emailConfig = { apiKey: '', fromEmail: 'onboarding@resend.dev', fromName: 'Your Own CRM', host: '', port: 587, username: '', password: '' };
  smsProvider: ExternalProvider = { providerType: 'SMS', providerName: 'Twilio', configJson: '{}', active: true };
  smsConfig = { accountSid: '', authToken: '', fromNumber: '' };

  // Reminder Templates
  templates = signal<ReminderTemplate[]>([]);
  languages = signal<SupportedLanguage[]>([]);
  showTemplateModal = signal(false);
  editingTemplate = signal(false);
  triggeringReminders = signal(false);
  savingTemplate = signal(false);
  selectedTemplate: ReminderTemplate | null = null;
  templateForm: ReminderTemplate = { name: '', channel: 'EMAIL', languageCode: 'en', subject: '', body: '', timingValue: 24, timingUnit: 'HOURS', active: true };

  navGroups = computed(() => [...new Set(NAV_DEFAULTS.map(d => d.group))]);
  navByGroup(group: string) { return NAV_DEFAULTS.filter(d => d.group === group); }

  constructor(
    private http:      HttpClient,
    private snack:     MatSnackBar,
    public  auth:      AuthService,
    public  navLabels: NavLabelService,
    private adminSvc:  AdminService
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

  ngOnInit() { this.load(); }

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
    this.adminSvc.getProviders().subscribe(providers => {
      const email = providers.find(p => p.providerType === 'EMAIL');
      if (email) {
        this.emailProvider = email;
        try { this.emailConfig = JSON.parse(email.configJson || '{}'); } catch(e) {}
      }
      const sms = providers.find(p => p.providerType === 'SMS');
      if (sms) {
        this.smsProvider = sms;
        try { this.smsConfig = JSON.parse(sms.configJson || '{}'); } catch(e) {}
      }
    });
  }

  saveEmailProvider() {
    this.savingProvider.set('EMAIL');
    this.emailProvider.configJson = JSON.stringify(this.emailConfig);
    this.adminSvc.saveProvider(this.emailProvider).subscribe({
      next: p => {
        this.emailProvider = p;
        this.savingProvider.set(null);
        this.snack.open("Email service provider saved.", "×", { duration: 3000 });
      },
      error: () => {
        this.savingProvider.set(null);
        this.snack.open("Failed to save email provider.", "×", { duration: 3000 });
      }
    });
  }

  openTestEmailModal() {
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
      providerName: this.emailProvider.providerName,
      apiKey: this.emailConfig.apiKey,
      fromEmail: this.emailConfig.fromEmail,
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
    this.savingProvider.set('SMS');
    this.smsProvider.configJson = JSON.stringify(this.smsConfig);
    this.adminSvc.saveProvider(this.smsProvider).subscribe({
      next: p => {
        this.smsProvider = p;
        this.savingProvider.set(null);
        this.snack.open("SMS service provider saved.", "×", { duration: 3000 });
      },
      error: () => {
        this.savingProvider.set(null);
        this.snack.open("Failed to save SMS provider.", "×", { duration: 3000 });
      }
    });
  }

  // ── Templates tab logic ───────────────────────────────────────────────────
  openTemplatesTab() {
    this.tab.set('templates');
    this.adminSvc.getSupportedLanguages().subscribe(langs => this.languages.set(langs));
    this.loadTemplates();
  }

  loadTemplates() {
    this.adminSvc.getReminderTemplates().subscribe(t => this.templates.set(t));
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
        timingUnit: t.timingUnit ?? 'HOURS'
      };
    } else {
      this.templateForm = { name: '', channel: 'EMAIL', languageCode: 'en', subject: '', body: '', timingValue: 24, timingUnit: 'HOURS', active: true };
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
        this.loadTemplates();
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
        this.loadTemplates();
      },
      error: () => this.snack.open("Failed to delete template.", "×", { duration: 3000 })
    });
  }
}

