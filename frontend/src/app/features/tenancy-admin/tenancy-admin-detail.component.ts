import { Component, OnInit, signal } from "@angular/core";
import { CommonModule } from "@angular/common";
import { FormsModule } from "@angular/forms";
import { ActivatedRoute, Router } from "@angular/router";
import { MatSnackBar, MatSnackBarModule } from "@angular/material/snack-bar";
import { forkJoin } from "rxjs";
import { TenancyAdminService, TenancyTenantDetail } from "../../core/services/tenancy-admin.service";

@Component({
  selector: "app-tenancy-admin-detail",
  standalone: true,
  imports: [CommonModule, FormsModule, MatSnackBarModule],
  template: `
    <div>
      <div class="page-header">
        <div>
          <div class="page-title">{{ detail()?.tenant?.name || "Tenant Configuration" }}</div>
          <div class="page-subtitle">
            @if (detail()?.tenant; as t) {
              Slug: <code>{{ t.slug }}</code> · ID: <code>{{ t.id }}</code>
            }
          </div>
        </div>
        <button class="btn btn-outline" (click)="router.navigate(['/tenancy-admin/tenants'])">← All Tenants</button>
      </div>

      @if (loading()) {
        <div class="card" style="padding:36px;text-align:center;color:var(--ink-light);">Loading tenant configuration…</div>
      } @else if (loadError()) {
        <div class="card" style="padding:24px;background:#fde8e6;color:#9a1f17;">{{ loadError() }}</div>
      } @else {
        @if (detail(); as d) {
        <div class="ta-detail-grid">

          <!-- ── 1. Customer Details & CRM Enablement ──────────────────────── -->
          <section class="card ta-card">
            <div class="ta-card-head">
              <div>
                <h3>🏢 Customer Details &amp; CRM Enablement</h3>
                <p>Account onboarding details are stored encrypted at rest and are inaccessible to tenants.</p>
              </div>
              <span class="badge" [ngClass]="profileForm.active ? 'badge-success' : 'badge-danger'">
                {{ profileForm.active ? "CRM Enabled" : "CRM Disabled" }}
              </span>
            </div>

            <div class="ta-toggle-box">
              <label class="ta-check">
                <input type="checkbox" [(ngModel)]="profileForm.active" />
                <span>Enable this tenant to use CRM</span>
              </label>
              <span class="ta-hint">Disabling blocks tenant users from signing in or using active sessions.</span>
            </div>

            <div class="ta-form-grid">
              <div class="form-group">
                <label class="form-label">Business / Practice Name *</label>
                <input class="form-control" [(ngModel)]="profileForm.name" />
              </div>
              <div class="form-group">
                <label class="form-label">Subscription Status</label>
                <select class="form-control" [(ngModel)]="profileForm.subscriptionStatus">
                  <option value="TRIALING">TRIALING</option>
                  <option value="ACTIVE">ACTIVE</option>
                  <option value="PAST_DUE">PAST_DUE</option>
                  <option value="CANCELLED">CANCELLED</option>
                </select>
              </div>
              <div class="form-group">
                <label class="form-label">Timezone</label>
                <input class="form-control" [(ngModel)]="profileForm.timezone" placeholder="America/New_York" />
              </div>
              <div class="form-group">
                <label class="form-label">Currency Code</label>
                <input class="form-control" [(ngModel)]="profileForm.currencyCode" maxlength="3" placeholder="USD" />
              </div>

              <div class="form-group">
                <label class="form-label">Primary Contact Name</label>
                <input class="form-control" [(ngModel)]="profileForm.contactName" placeholder="Full name" />
              </div>
              <div class="form-group">
                <label class="form-label">Contact Email</label>
                <input class="form-control" type="email" [(ngModel)]="profileForm.contactEmail" placeholder="owner@practice.com" />
              </div>
              <div class="form-group">
                <label class="form-label">Contact Phone</label>
                <input class="form-control" [(ngModel)]="profileForm.contactPhone" placeholder="+1 (555) 000-0000" />
              </div>
              <div class="form-group">
                <label class="form-label">Plan ID</label>
                <input class="form-control" [(ngModel)]="profileForm.planId" placeholder="plan_starter" />
              </div>

              <div class="form-group" style="grid-column:1 / -1;">
                <label class="form-label">Business Address</label>
                <input class="form-control" [(ngModel)]="profileForm.businessAddress" placeholder="Street address" />
              </div>
              <div class="form-group">
                <label class="form-label">City</label>
                <input class="form-control" [(ngModel)]="profileForm.city" />
              </div>
              <div class="form-group">
                <label class="form-label">State</label>
                <input class="form-control" [(ngModel)]="profileForm.state" />
              </div>
              <div class="form-group">
                <label class="form-label">ZIP Code</label>
                <input class="form-control" [(ngModel)]="profileForm.zip" />
              </div>
              <div class="form-group" style="grid-column:1 / -1;">
                <label class="form-label">Company Notes</label>
                <textarea class="form-control" rows="2" [(ngModel)]="profileForm.notes"
                          placeholder="Internal onboarding, billing, or support notes…"></textarea>
              </div>
            </div>

            <div class="ta-card-actions">
              <button class="btn btn-primary" (click)="saveProfile()" [disabled]="savingProfile()">
                {{ savingProfile() ? "Saving…" : "Save Customer Details" }}
              </button>
            </div>
          </section>

          <!-- ── 2. Tenancy Permissions & Features ─────────────────────────── -->
          <section class="card ta-card">
            <div class="ta-card-head">
              <div>
                <h3>✨ Tenancy Permissions &amp; Features</h3>
                <p>Control optional modules and payment features available to this tenant.</p>
              </div>
              <div style="display:flex;gap:6px;flex-wrap:wrap;">
                <span class="badge" [ngClass]="tipsEnabled ? 'badge-success' : 'badge-neutral'">
                  Tips: {{ tipsEnabled ? "On" : "Off" }}
                </span>
                <span class="badge" [ngClass]="membershipEnabled ? 'badge-success' : 'badge-neutral'">
                  Membership: {{ membershipEnabled ? "On" : "Off" }}
                </span>
                <span class="badge" [ngClass]="insurancesEnabled ? 'badge-success' : 'badge-neutral'">
                  Insurances: {{ insurancesEnabled ? "On" : "Off" }}
                </span>
              </div>
            </div>

            <div class="ta-toggle-box">
              <label class="ta-check">
                <input type="checkbox" [(ngModel)]="tipsEnabled" />
                <span>Enable Tips in Payment (<code>ADD_TIPS</code>)</span>
              </label>
              <span class="ta-hint">
                Shows a Tips field on payment screens, adds a Tips line item to invoices, and excludes tips from service discounts.
              </span>
              <div class="form-group" style="max-width:420px;margin-top:10px;margin-bottom:0;">
                <label class="form-label">Charge Code for Tips</label>
                <select class="form-control" [(ngModel)]="tipChargeCodeId">
                  <option [ngValue]="null">— Default (TIP) —</option>
                  @for (cc of d.chargeCodes; track cc.id) {
                    <option [ngValue]="cc.id">{{ cc.code }} — {{ cc.description }}</option>
                  }
                </select>
                <div class="ta-hint" style="margin-top:4px;">
                  Falls back to <code>TIP</code> when unset.
                </div>
              </div>
            </div>

            <div class="ta-toggle-box">
              <label class="ta-check">
                <input type="checkbox" [(ngModel)]="membershipEnabled" />
                <span>Enable Membership (<code>ENABLE_MEMBERSHIP</code>)</span>
              </label>
              <span class="ta-hint">
                Makes the Membership &amp; Referral section visible in Customer profiles.
              </span>
            </div>

            <div class="ta-toggle-box" style="margin-bottom:0;">
              <label class="ta-check">
                <input type="checkbox" [(ngModel)]="insurancesEnabled" />
                <span>Enable Insurances (<code>ENABLE_INSURANCES</code>)</span>
              </label>
              <span class="ta-hint">
                Enables the Insurances Master List under Admin → Library and the Insurance section in Customer profiles.
              </span>
            </div>

            <div class="ta-card-actions">
              <button class="btn btn-primary" (click)="saveFeatures()" [disabled]="savingTips()">
                {{ savingTips() ? "Saving…" : "Save Tenancy Features" }}
              </button>
            </div>
          </section>

          <!-- ── 3. SMS Settings (Moved from CRM Settings) ─────────────────── -->
          <section class="card ta-card">
            <div class="ta-card-head">
              <div>
                <h3>💬 SMS Settings</h3>
                <p>Configure SMS activation, sender phone number, and encrypted Telnyx API key for this tenant.</p>
              </div>
              <span class="badge" [ngClass]="smsForm.smsEnabled ? 'badge-success' : 'badge-neutral'">
                {{ smsForm.smsEnabled ? "SMS Enabled" : "SMS Disabled" }}
              </span>
            </div>

            <div class="ta-toggle-box">
              <label class="ta-check">
                <input type="checkbox" [(ngModel)]="smsForm.smsEnabled" />
                <span>Enable SMS notification service</span>
              </label>
              <span class="ta-hint">
                API key values are encrypted at rest and never sent back to the browser after saving.
              </span>
            </div>

            <div class="ta-form-grid">
              <div class="form-group">
                <label class="form-label">Phone Number (E.164)</label>
                <input class="form-control" [(ngModel)]="smsForm.senderNumber" placeholder="+14155550123" />
              </div>
              <div class="form-group">
                <label class="form-label">
                  Telnyx API Key
                  <span class="badge" style="margin-left:6px;" [ngClass]="d.smsSettings.apiKeyConfigured ? 'badge-success' : 'badge-neutral'">
                    {{ d.smsSettings.apiKeyConfigured ? "Saved (Encrypted)" : "Not Configured" }}
                  </span>
                </label>
                <input class="form-control" type="password" autocomplete="new-password"
                       [(ngModel)]="smsForm.apiKey"
                       [placeholder]="d.smsSettings.apiKeyConfigured ? 'Leave blank to keep existing API key' : 'Enter Telnyx API key (KEY…)'" />
              </div>
              <div class="form-group">
                <label class="form-label">Monthly SMS Allowance</label>
                <input class="form-control" type="number" min="1" [(ngModel)]="smsForm.monthlySmsLimit" />
              </div>
              @if (d.smsSettings.apiKeyConfigured) {
                <div class="form-group" style="display:flex;align-items:flex-end;">
                  <label class="ta-check" style="font-size:12px;font-weight:500;">
                    <input type="checkbox" [(ngModel)]="smsForm.clearApiKey" />
                    <span>Clear saved API key</span>
                  </label>
                </div>
              }
            </div>

            <div class="ta-card-actions">
              <button class="btn btn-primary" (click)="saveSms()" [disabled]="savingSms()">
                {{ savingSms() ? "Saving…" : "Save SMS Settings" }}
              </button>
            </div>
          </section>

          <!-- ── 4. Visit Note Type ────────────────────────────────────────── -->
          <section class="card ta-card">
            <div class="ta-card-head">
              <div>
                <h3>📝 Visit Note Type</h3>
                <p>Select the clinical visit note format for this tenant. SOAP Note is the default entry; additional specialty types appear here as they are added.</p>
              </div>
              <span class="badge badge-info">{{ visitNoteType }}</span>
            </div>

            <div class="ta-note-row">
              <div class="form-group" style="flex:1;max-width:440px;">
                <label class="form-label">Active Visit Note Type</label>
                <select class="form-control" [(ngModel)]="visitNoteType">
                  @for (vt of d.visitNoteTypes; track vt.code) {
                    <option [value]="vt.code" [disabled]="!vt.active">
                      {{ vt.name }} ({{ vt.code }}){{ vt.isDefault ? " — Default" : "" }}
                    </option>
                  }
                </select>
              </div>
              <button class="btn btn-primary" (click)="saveVisitNoteType()" [disabled]="savingNoteType()">
                {{ savingNoteType() ? "Saving…" : "Save Visit Note Type" }}
              </button>
            </div>

            <div class="ta-note-catalog">
              @for (vt of d.visitNoteTypes; track vt.code) {
                <div class="ta-note-item" [class.selected]="vt.code === visitNoteType">
                  <div>
                    <strong>{{ vt.name }}</strong>
                    <code>{{ vt.code }}</code>
                    @if (vt.isDefault) {
                      <span class="badge badge-success" style="margin-left:6px;">Default</span>
                    }
                    <div style="font-size:12px;color:var(--ink-light);margin-top:3px;">{{ vt.description }}</div>
                  </div>
                </div>
              }
            </div>
          </section>

        </div>
        }
      }
    </div>
  `,
  styles: [`
    .ta-detail-grid {
      display: flex;
      flex-direction: column;
      gap: 20px;
    }
    .ta-card {
      padding: 24px;
    }
    .ta-card-head {
      display: flex;
      justify-content: space-between;
      align-items: flex-start;
      gap: 12px;
      margin-bottom: 16px;
      flex-wrap: wrap;
    }
    .ta-card-head h3 {
      margin: 0 0 4px;
      font-size: 17px;
      color: var(--jade);
    }
    .ta-card-head p {
      margin: 0;
      font-size: 12px;
      color: var(--ink-light);
    }
    .ta-toggle-box {
      padding: 14px 16px;
      background: var(--stone);
      border-radius: var(--radius);
      margin-bottom: 16px;
      display: flex;
      flex-direction: column;
      gap: 4px;
    }
    .ta-check {
      display: flex;
      align-items: center;
      gap: 10px;
      font-size: 14px;
      font-weight: 600;
      cursor: pointer;
    }
    .ta-hint {
      font-size: 12px;
      color: var(--ink-light);
    }
    .ta-form-grid {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
      gap: 12px;
    }
    .ta-card-actions {
      display: flex;
      justify-content: flex-end;
      margin-top: 16px;
    }
    .ta-note-row {
      display: flex;
      align-items: flex-end;
      gap: 12px;
      flex-wrap: wrap;
      margin-bottom: 14px;
    }
    .ta-note-catalog {
      display: flex;
      flex-direction: column;
      gap: 8px;
    }
    .ta-note-item {
      padding: 12px 14px;
      border-radius: var(--radius);
      border: 1px solid var(--stone-mid);
      background: var(--stone);
    }
    .ta-note-item.selected {
      background: var(--jade-mist);
      border-color: var(--jade);
    }
    .ta-note-item code {
      margin-left: 8px;
      font-size: 11px;
      background: rgba(0, 0, 0, 0.06);
      padding: 2px 6px;
      border-radius: 4px;
    }
  `]
})
export class TenancyAdminDetailComponent implements OnInit {
  tenantId = "";
  detail = signal<TenancyTenantDetail | null>(null);
  loading = signal(true);
  loadError = signal("");

  savingProfile = signal(false);
  savingTips = signal(false);
  savingSms = signal(false);
  savingNoteType = signal(false);

  profileForm = {
    name: "",
    active: true,
    timezone: "America/New_York",
    currencyCode: "USD",
    subscriptionStatus: "TRIALING",
    planId: "",
    contactName: "",
    contactEmail: "",
    contactPhone: "",
    businessAddress: "",
    city: "",
    state: "",
    zip: "",
    notes: "",
  };

  tipsEnabled = false;
  tipChargeCodeId: number | null = null;
  membershipEnabled = false;
  insurancesEnabled = false;

  smsForm = {
    smsEnabled: false,
    senderNumber: "",
    apiKey: "",
    clearApiKey: false,
    monthlySmsLimit: 500,
  };

  visitNoteType = "SOAP";

  constructor(
    private route: ActivatedRoute,
    public router: Router,
    private adminSvc: TenancyAdminService,
    private snack: MatSnackBar
  ) {}

  ngOnInit() {
    this.tenantId = this.route.snapshot.paramMap.get("tenantId") || "";
    if (!this.tenantId) {
      this.loading.set(false);
      this.loadError.set("Tenant ID is missing.");
      return;
    }
    this.adminSvc.getTenantDetail(this.tenantId).subscribe({
      next: res => {
        this.applyDetail(res);
        this.loading.set(false);
      },
      error: err => {
        this.loadError.set(err?.error?.message ?? "Could not load tenant configuration.");
        this.loading.set(false);
      }
    });
  }

  private applyDetail(d: TenancyTenantDetail) {
    this.detail.set(d);
    this.profileForm = {
      name: d.tenant.name || "",
      active: d.tenant.active,
      timezone: d.tenant.timezone || "America/New_York",
      currencyCode: d.tenant.currencyCode || "USD",
      subscriptionStatus: d.tenant.subscriptionStatus || "TRIALING",
      planId: d.tenant.planId || "",
      contactName: d.customerDetails?.contactName || "",
      contactEmail: d.customerDetails?.contactEmail || "",
      contactPhone: d.customerDetails?.contactPhone || "",
      businessAddress: d.customerDetails?.businessAddress || "",
      city: d.customerDetails?.city || "",
      state: d.customerDetails?.state || "",
      zip: d.customerDetails?.zip || "",
      notes: d.customerDetails?.notes || "",
    };
    this.tipsEnabled = d.features?.["ADD_TIPS"] === true;
    this.tipChargeCodeId = d.tipChargeCodeId ?? null;
    this.membershipEnabled = d.features?.["ENABLE_MEMBERSHIP"] === true;
    this.insurancesEnabled = d.features?.["ENABLE_INSURANCES"] === true;
    this.smsForm = {
      smsEnabled: d.smsSettings?.smsEnabled === true,
      senderNumber: d.smsSettings?.senderNumber || "",
      apiKey: "",
      clearApiKey: false,
      monthlySmsLimit: d.smsSettings?.monthlySmsLimit || 500,
    };
    this.visitNoteType = d.tenant.visitNoteType || "SOAP";
  }

  saveProfile() {
    this.savingProfile.set(true);
    this.adminSvc.updateTenantProfile(this.tenantId, this.profileForm).subscribe({
      next: res => {
        this.applyDetail(res);
        this.savingProfile.set(false);
        this.snack.open("Customer details & CRM access saved.", "×", { duration: 3000 });
      },
      error: err => {
        this.savingProfile.set(false);
        this.snack.open(err?.error?.message ?? "Failed to save customer details.", "×", { duration: 4000 });
      }
    });
  }

  saveFeatures() {
    this.savingTips.set(true);
    forkJoin([
      this.adminSvc.updateTenantFeatures(this.tenantId, {
        featureKey: "ADD_TIPS",
        enabled: this.tipsEnabled,
        tipChargeCodeId: this.tipChargeCodeId,
      }),
      this.adminSvc.updateTenantFeatures(this.tenantId, {
        featureKey: "ENABLE_MEMBERSHIP",
        enabled: this.membershipEnabled,
      }),
      this.adminSvc.updateTenantFeatures(this.tenantId, {
        featureKey: "ENABLE_INSURANCES",
        enabled: this.insurancesEnabled,
      }),
    ]).subscribe({
      next: results => {
        const latest = results[results.length - 1];
        this.applyDetail(latest);
        this.savingTips.set(false);
        this.snack.open("Tenancy features & permissions saved.", "×", { duration: 3000 });
      },
      error: err => {
        this.savingTips.set(false);
        this.snack.open(err?.error?.message ?? "Failed to save tenancy features.", "×", { duration: 4000 });
      }
    });
  }

  saveSms() {
    this.savingSms.set(true);
    this.adminSvc.updateTenantSmsSettings(this.tenantId, {
      smsEnabled: this.smsForm.smsEnabled,
      senderNumber: this.smsForm.senderNumber.trim(),
      apiKey: this.smsForm.apiKey.trim() || undefined,
      clearApiKey: this.smsForm.clearApiKey,
      monthlySmsLimit: Number(this.smsForm.monthlySmsLimit) || 500,
    }).subscribe({
      next: res => {
        this.applyDetail(res);
        this.savingSms.set(false);
        this.snack.open("SMS settings saved.", "×", { duration: 3000 });
      },
      error: err => {
        this.savingSms.set(false);
        this.snack.open(err?.error?.message ?? "Failed to save SMS settings.", "×", { duration: 4000 });
      }
    });
  }

  saveVisitNoteType() {
    this.savingNoteType.set(true);
    this.adminSvc.updateTenantVisitNoteType(this.tenantId, this.visitNoteType).subscribe({
      next: res => {
        this.applyDetail(res);
        this.savingNoteType.set(false);
        this.snack.open("Visit note type saved.", "×", { duration: 3000 });
      },
      error: err => {
        this.savingNoteType.set(false);
        this.snack.open(err?.error?.message ?? "Failed to save visit note type.", "×", { duration: 4000 });
      }
    });
  }
}
