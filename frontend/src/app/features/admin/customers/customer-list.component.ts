import { Component, OnInit, computed, signal } from "@angular/core";
import { CommonModule } from "@angular/common";
import { FormsModule, ReactiveFormsModule, FormBuilder, Validators } from "@angular/forms";
import { MatSnackBar, MatSnackBarModule } from "@angular/material/snack-bar";
import { MatDialog, MatDialogModule } from "@angular/material/dialog";
import { HttpClient } from "@angular/common/http";
import { AdminService } from "../../../core/services/admin.service";
import { AuthService } from "../../../core/services/auth.service";
import { NavLabelService } from "../../../core/services/nav-label.service";
import { Customer, Location, SupportedLanguage } from "../../../shared/models/admin.model";
import { AllVisitsDialogComponent, AuditLogsDialogComponent } from "../../schedule/appointment-dialog.component";
import { localDateStr } from "../../../shared/utils/date.utils";
import { environment } from "../../../../environments/environment";

@Component({
  selector: "app-customer-list",
  standalone: true,
  imports: [CommonModule, FormsModule, ReactiveFormsModule, MatSnackBarModule, MatDialogModule],
  template: `
    <!-- ── List view ─────────────────────────────────────────────────────── -->
    <div>
      <div class="page-header">
        <div>
          <div class="page-title">{{ customerPluralLabel() }}</div>
          <div class="page-subtitle">{{ customerSingularLabel() }} profiles and history</div>
        </div>
        <button class="btn btn-primary" (click)="openModal()">+ Add {{ customerSingularLabel() }}</button>
      </div>

      <div class="filters">
        <input class="form-control" [(ngModel)]="search"
               (ngModelChange)="doSearch()"
               placeholder="🔍 Search name, phone, email, DOB…"
               style="width:260px;"/>
      </div>

      <div class="card">
        <table class="crm-table">
          <thead>
            <tr>
              <th>Name</th><th>DOB</th><th>Phone</th>
              <th>Email</th><th>Membership</th><th>Status</th><th>Actions</th>
            </tr>
          </thead>
          <tbody>
            @for (c of customers(); track c.id) {
              <tr [class.inactive-row]="!c.active">
                <td><strong>{{ c.lastName }}, {{ c.firstName }}</strong></td>
                <td>{{ c.dob ? (c.dob | date:"mediumDate") : "—" }}</td>
                <td>{{ c.phone || "—" }}</td>
                <td>{{ c.email || "—" }}</td>
                <td>{{ c.membershipType || "None" }}</td>
                <td>
                  <span class="badge" [ngClass]="c.active ? 'badge-success' : 'badge-danger'">
                    {{ c.active ? "Active" : "Inactive" }}
                  </span>
                </td>
                <td>
                  <button class="btn btn-ghost btn-sm btn-icon" (click)="openModal(c)">✏️</button>
                </td>
              </tr>
            }
            @if (!customers().length) {
              <tr>
                <td colspan="7" style="text-align:center;padding:32px;color:var(--ink-light);">
                  No {{ customerPluralLabel().toLowerCase() }} found.
                </td>
              </tr>
            }
          </tbody>
        </table>
      </div>
    </div>

    <!-- ── Patient detail modal ──────────────────────────────────────────── -->
    @if (showModal()) {
      <div class="crm-overlay">
        <div class="patient-modal" (click)="$event.stopPropagation()">

          <!-- ── Left sidebar ──────────────────────────────────────────── -->
          <aside class="patient-sidebar">
            <!-- Avatar -->
            <div class="sidebar-avatar-wrap" style="position: relative; flex-direction: column; align-items: center; gap: 8px; display: flex;">
              <div class="sidebar-avatar" style="position: relative; overflow: hidden; width: 64px; height: 64px; border-radius: 50%;">
                @if (customerPicture()) {
                  <img [src]="customerPicture()" style="width: 100%; height: 100%; object-fit: cover;" />
                } @else {
                  {{ avatarInitials() }}
                }
              </div>
              <div style="display: flex; gap: 4px; margin-top: 4px;">
                <button type="button" class="btn btn-outline btn-sm" (click)="startCamera()" style="font-size: 11px; padding: 4px 8px; cursor: pointer; display: flex; align-items: center; justify-content: center; gap: 4px;">
                  📷 Photo
                </button>
                @if (customerPicture()) {
                  <button type="button" class="btn btn-sm" (click)="deletePicture()" style="font-size: 11px; padding: 4px 8px; background-color: var(--danger); border-color: var(--danger); color: white; cursor: pointer; display: flex; align-items: center; justify-content: center;">
                    🗑️
                  </button>
                }
              </div>
            </div>

            <!-- Patient ID + Name -->
            <div class="sidebar-id-block">
              <div class="sidebar-patient-name">
                {{ form.get("lastName")?.value || "—" }}, {{ form.get("firstName")?.value || "—" }}
              </div>
              @if (selected?.id) {
                <div class="sidebar-patient-id">ID: {{ selected!.id }}</div>
              }
              @if (form.get("dob")?.value) {
                <div class="sidebar-dob">DOB: {{ form.get("dob")?.value | date:"MM/dd/yyyy" }}</div>
              }
            </div>

            <div class="sidebar-divider"></div>

            <!-- Status cards -->
            <div class="sidebar-status-section">
              <div class="sidebar-section-label">Status</div>
              <div class="status-card status-active">
                <span class="status-icon">✓</span>
                <span>{{ form.get("active")?.value ? "Active " + customerSingularLabel() : "Inactive " + customerSingularLabel() }}</span>
              </div>
              @if (form.get("consentOnFile")?.value) {
                <div class="status-card status-info">
                  <span class="status-icon">📋</span>
                  <span>Consent Signed</span>
                </div>
              }
              @if (form.get("membershipType")?.value && form.get("membershipType")?.value !== "None") {
                <div class="status-card status-gold">
                  <span class="status-icon">⭐</span>
                  <span>{{ form.get("membershipType")?.value }} Member</span>
                </div>
              }
              @if (form.get("allergies")?.value) {
                <div class="status-card status-warn">
                  <span class="status-icon">⚠</span>
                  <span>Medical Notes on File</span>
                </div>
              }
            </div>

            <div class="sidebar-divider"></div>

            <!-- Quick info -->
            <div class="sidebar-section-label">Quick Info</div>
            @if (form.get("phone")?.value) {
              <div class="sidebar-quick-row">
                <span class="sidebar-quick-icon">📞</span>
                <span>{{ form.get("phone")?.value }}</span>
              </div>
            }
            @if (form.get("email")?.value) {
              <div class="sidebar-quick-row">
                <span class="sidebar-quick-icon">✉️</span>
                <span style="font-size:11px;word-break:break-all;">{{ form.get("email")?.value }}</span>
              </div>
            }
            @if (form.get("city")?.value) {
              <div class="sidebar-quick-row">
                <span class="sidebar-quick-icon">📍</span>
                <span>{{ form.get("city")?.value }}{{ form.get("state")?.value ? ", " + form.get("state")?.value : "" }}</span>
              </div>
            }

            <!-- All Visits & Logs buttons in sidebar -->
            @if (editing()) {
              <div class="sidebar-divider"></div>
              <button type="button" class="btn btn-outline btn-sm sidebar-all-visits"
                      (click)="openAllVisits()">
                👁 All Visits
              </button>
              <button type="button" class="btn btn-outline btn-sm sidebar-all-visits"
                      (click)="openLogs()">
                📋 Logs
              </button>
            }
          </aside>

          <!-- ── Main form area ────────────────────────────────────────── -->
          <div class="patient-main">

            <!-- Header -->
            <div class="patient-header">
              <div>
                <div class="patient-header-title">
                  {{ editing() ? "Edit " + customerSingularLabel() + " Record" : "New " + customerSingularLabel() }}
                </div>
                <div class="patient-header-sub">Record Edit Mode</div>
              </div>
              <button class="close-btn" (click)="closeModal()">✕</button>
            </div>

            <div class="patient-body">
              <form [formGroup]="form">

                <!-- Section 1: Personal & Address -->
                <div class="patient-section">
                  <div class="patient-section-title">Section 1 — Personal &amp; Address Information</div>
                  <div class="pg4">
                    <div class="form-group">
                      <label class="form-label">First Name *</label>
                      <input class="form-control" formControlName="firstName"
                             [class.fc-error]="form.get('firstName')?.invalid && form.get('firstName')?.touched"/>
                    </div>
                    <div class="form-group">
                      <label class="form-label">Middle Name</label>
                      <input class="form-control" formControlName="middleName"/>
                    </div>
                    <div class="form-group">
                      <label class="form-label">Last Name *</label>
                      <input class="form-control" formControlName="lastName"
                             [class.fc-error]="form.get('lastName')?.invalid && form.get('lastName')?.touched"/>
                    </div>
                    <div class="form-group">
                      <label class="form-label">Preferred Name</label>
                      <input class="form-control" formControlName="preferredName"/>
                    </div>
                    <div class="form-group">
                      <label class="form-label">Date of Birth</label>
                      <input type="date" class="form-control" formControlName="dob" [max]="today"/>
                    </div>
                    <div class="form-group">
                      <label class="form-label">Gender</label>
                      <select class="form-control" formControlName="gender">
                        <option>Female</option><option>Male</option>
                        <option>Non-binary</option><option>Prefer not to say</option>
                      </select>
                    </div>
                    <div class="form-group" style="grid-column:1/-1">
                      <label class="form-label">Address Line 1</label>
                      <input class="form-control" formControlName="address1"
                             placeholder="Street address"/>
                    </div>
                    <div class="form-group" style="grid-column:1/-1">
                      <label class="form-label">Address Line 2</label>
                      <input class="form-control" formControlName="address2"
                             placeholder="Apt, suite, unit…"/>
                    </div>
                    <div class="form-group" style="grid-column:span 2">
                      <label class="form-label">City</label>
                      <input class="form-control" formControlName="city"/>
                    </div>
                    <div class="form-group">
                      <label class="form-label">State / Province</label>
                      <select class="form-control" formControlName="state">
                        <option value="">Select State</option>
                        @for (s of states(); track s.code) {
                          <option [value]="s.code">{{ s.name }}</option>
                        }
                      </select>
                    </div>
                    <div class="form-group">
                      <label class="form-label">ZIP Code</label>
                      <input class="form-control" formControlName="zip" maxlength="10"/>
                    </div>
                  </div>
                </div>

                <!-- Section 2+3: Contact & Membership -->
                <div class="pg2" style="margin-top:16px;">
                  <div class="patient-section">
                    <div class="patient-section-title">Section 2 — Contact Information</div>
                    <div class="g2">
                      <div class="form-group">
                        <label class="form-label">Phone *</label>
                        <input class="form-control" formControlName="phone"
                               placeholder="(555) 000-0000"
                               [class.fc-error]="form.get('phone')?.invalid && form.get('phone')?.touched"/>
                      </div>
                      <div class="form-group">
                        <label class="form-label">Email @if (form.get('optInEmail')?.value) { <span style="color:var(--danger)">*</span> }</label>
                        <input type="email" class="form-control" formControlName="email"
                               [class.fc-error]="form.get('optInEmail')?.value && !((form.get('email')?.value ?? '').trim()) && form.get('email')?.touched"/>
                      </div>
                    </div>

                    <!-- Appointment Reminder Opt-in -->
                    <div style="margin-top: 14px; padding-top: 12px; border-top: 1px dashed #c3c6d6;">
                      <div style="font-size: 11px; font-weight: 700; color: #003d9b; margin-bottom: 8px; text-transform: uppercase; letter-spacing: 0.05em;">
                        Appointment Reminders
                      </div>
                      <div style="display: flex; flex-direction: column; gap: 10px;">
                        <div style="display: flex; gap: 12px; flex-wrap: wrap; align-items: center;">
                          <label class="checkbox-label" [style.opacity]="emailRemindersEnabled() ? '1' : '0.6'"
                                 [style.cursor]="emailRemindersEnabled() ? 'pointer' : 'not-allowed'"
                                 style="display: flex; align-items: center; gap: 6px; font-size: 13px;">
                            <input type="checkbox" formControlName="optInEmail" />
                            <span>Opt in to Email Reminders</span>
                          </label>
                          @if (!emailRemindersEnabled()) {
                            <span style="font-size: 11px; color: var(--ink-light);">
                              (Enable Email Notifications under Settings → Email to activate)
                            </span>
                          }
                        </div>

                        <div>
                          <div style="display: flex; gap: 12px; flex-wrap: wrap; align-items: center;">
                            <label class="checkbox-label" [style.opacity]="smsRemindersEnabled() ? '1' : '0.6'"
                                   [style.cursor]="smsRemindersEnabled() ? 'pointer' : 'not-allowed'"
                                   style="display: flex; align-items: center; gap: 6px; font-size: 13px;">
                              <input type="checkbox" formControlName="optInSms" />
                              <span>Opt in to SMS Reminders</span>
                            </label>
                            @if (!smsRemindersEnabled()) {
                              <span style="font-size: 11px; color: var(--ink-light);">
                                (Enable SMS Notifications under Settings → SMS to activate)
                              </span>
                            }
                          </div>
                          <div style="margin-top: 6px; margin-left: 22px; font-size: 11.5px; line-height: 1.45; color: var(--ink-light); background: #f8fafc; border: 1px solid #e2e8f0; border-radius: 6px; padding: 8px 10px;">
                            By checking this box, the {{ customerSingularLabel().toLowerCase() }} consents to receive automated appointment reminder SMS text messages from
                            <strong>{{ businessName() }}</strong> at the phone number provided above. Message frequency may vary.
                            Message and data rates may apply. Consent is not a condition of purchase or service.
                            Reply <strong>STOP</strong> to opt out at any time or <strong>HELP</strong> for help.
                            Mobile opt-in data and phone numbers will not be shared with third parties or affiliates for marketing or promotional purposes.
                          </div>
                        </div>
                      </div>

                      @if (form.get('optInEmail')?.value || form.get('optInSms')?.value) {
                        <div class="form-group" style="margin-top: 12px; width: 200px;">
                          <label class="form-label">Reminder Language</label>
                          <select class="form-control" formControlName="preferredLanguage">
                            @for (l of languages(); track l.code) {
                              <option [value]="l.code">{{ l.name }}</option>
                            }
                          </select>
                        </div>
                      }
                    </div>
                  </div>
                  <div class="patient-section">
                    <div class="patient-section-title">Section 3 — Membership &amp; Referral</div>
                    <div class="g2">
                      <div class="form-group">
                        <label class="form-label">Membership</label>
                        <select class="form-control" formControlName="membershipType">
                          <option>None</option><option>Silver</option>
                          <option>Gold</option><option>Platinum</option>
                        </select>
                      </div>
                      <div class="form-group">
                        <label class="form-label">Referred By</label>
                        <input class="form-control" formControlName="referralSource"/>
                      </div>
                    </div>
                  </div>
                </div>

                <!-- Section 4: Emergency & Medical -->
                <div class="patient-section" style="margin-top:16px;">
                  <div class="patient-section-title">Section 4 — Emergency &amp; Medical</div>
                  <div class="g2">
                    <div class="form-group">
                      <label class="form-label">Emergency Contact Name</label>
                      <input class="form-control" formControlName="emergencyContact"
                             placeholder="Full name"/>
                    </div>
                    <div class="form-group">
                      <label class="form-label">Emergency Phone</label>
                      <input class="form-control" formControlName="emergencyPhone"
                             placeholder="(555) 000-0000"/>
                    </div>
                    <div class="form-group" style="grid-column:1/-1">
                      <label class="form-label">Allergies / Medical Notes</label>
                      <textarea class="form-control" formControlName="allergies"
                                rows="3"
                                placeholder="Known allergies, medical conditions, medications…"></textarea>
                    </div>
                  </div>
                </div>

                <!-- Section 5: Legal / Administrative -->
                <div class="patient-section" style="margin-top:16px;">
                  <div class="patient-section-title">Section 5 — Legal / Administrative</div>
                  <div class="legal-row">
                    <div class="legal-item">
                      <div>
                        <div class="legal-label">Consent Form Signed</div>
                        <div class="legal-sub">HIPAA and general treatment consent</div>
                      </div>
                      <label class="toggle">
                        <input type="checkbox" formControlName="consentOnFile">
                        <span class="toggle-slider"></span>
                      </label>
                    </div>
                    <div class="legal-item">
                      <div>
                        <div class="legal-label">Active {{ customerSingularLabel() }}</div>
                        <div class="legal-sub">Deactivate to hide from scheduling</div>
                      </div>
                      <label class="toggle">
                        <input type="checkbox" formControlName="active">
                        <span class="toggle-slider"></span>
                      </label>
                    </div>
                  </div>
                </div>

                @if (error()) {
                  <div class="error-alert" style="margin-top:14px;">{{ error() }}</div>
                }
              </form>
            </div>

            <!-- Footer actions -->
            <div class="patient-footer">
              <button class="btn btn-ghost" (click)="closeModal()">Cancel</button>
              <button class="btn btn-primary" (click)="save()" [disabled]="saving()">
                {{ saving() ? "Saving…" : "Save Changes" }}
              </button>
            </div>
          </div>
        </div>
      </div>
    }

    <!-- ── Camera overlay ──────────────────────────────────────────────── -->
    @if (showCamera()) {
      <div class="crm-overlay" style="z-index: 2000; display: flex; align-items: center; justify-content: center;">
        <div class="patient-modal" style="width: 360px; height: auto; padding: 20px; display: flex; flex-direction: column; gap: 16px; align-items: center; background: #fff; border-radius: 12px; box-shadow: 0 10px 30px rgba(0,0,0,0.3);" (click)="$event.stopPropagation()">
          <div style="width: 100%; display: flex; justify-content: space-between; align-items: center;">
            <span style="font-family: var(--font-display); font-size: 16px; font-weight: 700; color: #051a3e;">Capture {{ customerSingularLabel() }} Photo</span>
            <button type="button" class="close-btn" (click)="stopCamera()" style="border: none; background: none; font-size: 18px; cursor: pointer;">✕</button>
          </div>
          
          <div style="width: 300px; height: 300px; background: #000; border-radius: 8px; overflow: hidden; position: relative;">
            <video #videoElement autoplay playsinline style="width: 100%; height: 100%; object-fit: cover;"></video>
          </div>
          
          <div style="display: flex; gap: 10px; width: 100%; justify-content: flex-end;">
            <button type="button" class="btn btn-ghost" (click)="stopCamera()">Cancel</button>
            <button type="button" class="btn btn-primary" (click)="captureSnapshot()">📸 Capture</button>
          </div>
        </div>
      </div>
    }
  `,
  styles: [`
    /* ── Patient modal shell ──────────────────────────────────────────── */
    .patient-modal {
      display: flex;
      width: min(1100px, 96vw);
      height: min(90vh, 820px);
      background: #faf9ff;
      border-radius: 12px;
      overflow: hidden;
      box-shadow: 0 20px 60px rgba(0,0,0,.25);
    }

    /* ── Sidebar ─────────────────────────────────────────────────────── */
    .patient-sidebar {
      width: 220px;
      flex-shrink: 0;
      background: #f1f3ff;
      border-right: 1px solid #c3c6d6;
      display: flex;
      flex-direction: column;
      padding: 20px 14px;
      overflow-y: auto;
      gap: 0;
    }
    .sidebar-avatar-wrap { display:flex; justify-content:center; margin-bottom:12px; }
    .sidebar-avatar {
      width: 64px; height: 64px;
      border-radius: 50%;
      background: var(--jade);
      color: #fff;
      display: flex; align-items: center; justify-content: center;
      font-size: 22px; font-weight: 700;
      font-family: var(--font-display);
      border: 2px solid #003d9b33;
    }
    .sidebar-id-block { text-align:center; margin-bottom:12px; }
    .sidebar-patient-name {
      font-size: 13px; font-weight: 700; color: #051a3e; line-height: 1.3;
      word-break: break-word;
    }
    .sidebar-patient-id { font-size: 11px; color: #737685; margin-top:3px; }
    .sidebar-dob        { font-size: 11px; color: #434654; margin-top:2px; font-weight:600; }

    .sidebar-divider {
      height: 1px; background: #c3c6d6;
      margin: 12px 0;
    }
    .sidebar-status-section { display:flex; flex-direction:column; gap:6px; }
    .sidebar-section-label {
      font-size: 10px; font-weight: 700; text-transform: uppercase;
      letter-spacing: .08em; color: #737685; margin-bottom: 6px;
    }

    /* Status cards */
    .status-card {
      display: flex; align-items: center; gap: 6px;
      padding: 5px 8px; border-radius: 6px;
      font-size: 11px; font-weight: 600; text-transform: uppercase; letter-spacing:.03em;
    }
    .status-icon { font-size: 13px; flex-shrink:0; }
    .status-active { background: #dcfce7; color: #166534; }
    .status-info   { background: #dbeafe; color: #1e40af; }
    .status-gold   { background: #fef9c3; color: #854d0e; }
    .status-warn   { background: #fef3c7; color: #92400e; }

    /* Quick info rows */
    .sidebar-quick-row {
      display: flex; align-items: flex-start; gap: 7px;
      font-size: 12px; color: #434654; padding: 3px 0;
    }
    .sidebar-quick-icon { font-size: 14px; flex-shrink:0; margin-top:1px; }

    .sidebar-all-visits {
      width: 100%; justify-content: center;
      margin-top: 4px;
    }

    /* ── Main content ─────────────────────────────────────────────────── */
    .patient-main {
      flex: 1;
      display: flex;
      flex-direction: column;
      overflow: hidden;
    }

    /* Header */
    .patient-header {
      padding: 16px 24px;
      border-bottom: 1px solid #c3c6d6;
      display: flex;
      justify-content: space-between;
      align-items: flex-start;
      background: #faf9ff;
      flex-shrink: 0;
    }
    .patient-header-title {
      font-family: var(--font-display);
      font-size: 22px;
      font-weight: 700;
      color: #051a3e;
    }
    .patient-header-sub {
      font-size: 11px; color: #737685; text-transform: uppercase;
      letter-spacing: .1em; margin-top: 2px;
    }

    /* Scrollable body */
    .patient-body {
      flex: 1;
      overflow-y: auto;
      padding: 20px 24px;
    }

    /* Sections */
    .patient-section {
      background: #fff;
      border: 1px solid #c3c6d6;
      border-radius: 8px;
      padding: 16px;
    }
    .patient-section-title {
      font-size: 11px; font-weight: 700; text-transform: uppercase;
      letter-spacing: .07em; color: #003d9b;
      margin-bottom: 14px;
      padding-bottom: 6px;
      border-bottom: 1px solid #e9edff;
    }

    /* 4-column grid for section 1 */
    .pg4 { display: grid; grid-template-columns: repeat(4,1fr); gap: 12px; }
    /* 2-column grid */
    .pg2 { display: grid; grid-template-columns: 1fr 1fr; gap: 16px; }
    .g2  { display: grid; grid-template-columns: 1fr 1fr; gap: 12px; }

    /* Legal toggles */
    .legal-row  { display: flex; flex-direction: column; gap: 8px; }
    .legal-item {
      display: flex; justify-content: space-between; align-items: center;
      padding: 12px 14px;
      background: #f1f3ff;
      border-radius: 8px;
    }
    .legal-label { font-size: 13px; font-weight: 600; color: #051a3e; }
    .legal-sub   { font-size: 12px; color: #737685; margin-top:2px; }

    /* Footer */
    .patient-footer {
      padding: 14px 24px;
      border-top: 1px solid #c3c6d6;
      display: flex;
      justify-content: flex-end;
      gap: 10px;
      background: #faf9ff;
      flex-shrink: 0;
    }

    /* Validation error on input */
    .fc-error { border-color: var(--danger) !important; }

    .error-alert {
      padding: 10px 16px; border-radius: var(--radius); font-size: 13px;
      background: #fde8e6; border: 1px solid #f5c6c3; color: #9a1f17;
    }

    @media (max-width: 700px) {
      .patient-modal { flex-direction: column; height: 96vh; width: 98vw; }
      .patient-sidebar { width: 100%; height: auto; flex-direction: row; flex-wrap: wrap; padding: 12px; }
      .pg4 { grid-template-columns: 1fr 1fr; }
      .pg2 { grid-template-columns: 1fr; }
    }
    .inactive-row {
      opacity: 0.6;
    }
  `]
})
export class CustomerListComponent implements OnInit {
  customers = signal<Customer[]>([]);
  customerPluralLabel = computed(() =>
    this.navLabels.label("/admin/customers", "Customers").trim() || "Customers"
  );
  customerSingularLabel = computed(() =>
    this.navLabels.singularLabel("/admin/customers", "Customers")
  );
  states = signal<{ code: string; name: string; country: string }[]>([]);
  languages = signal<SupportedLanguage[]>([]);
  emailRemindersEnabled = signal(false);
  smsRemindersEnabled = signal(false);
  today = localDateStr();
  search = "";
  showModal = signal(false);
  editing = signal(false);
  saving = signal(false);
  error = signal("");
  selected: Customer | null = null;

  customerPicture = signal<string | null>(null);
  pictureChanged = false;
  showCamera = signal(false);
  stream: MediaStream | null = null;

  form = this.fb.group({
    firstName: ["", Validators.required],
    middleName: [""],
    lastName: ["", Validators.required],
    preferredName: [""],
    dob: [null as string | null],
    gender: ["Female"],
    phone: ["", Validators.required],
    email: [""],
    address1: [""],
    address2: [""],
    city: [""],
    state: [""],
    zip: [""],
    membershipType: ["None"],
    referralSource: [""],
    emergencyContact: [""],
    emergencyPhone: [""],
    allergies: [""],
    consentOnFile: [false],
    optInEmail: [false],
    optInSms: [false],
    preferredLanguage: ["en"],
    active: [true],
  });

  constructor(
    private adminSvc: AdminService,
    private auth: AuthService,
    private navLabels: NavLabelService,
    private fb: FormBuilder,
    private snack: MatSnackBar,
    private dialog: MatDialog,
    private http: HttpClient
  ) { }

  ngOnInit() {
    this.navLabels.ensureLoaded().subscribe();
    this.doSearch();
    this.loadStates();
    this.adminSvc.getSupportedLanguages().subscribe(langs => this.languages.set(langs));
    this.loadReminderSettings();
  }

  private loadReminderSettings() {
    this.http.get<{ emailEnabled: boolean; smsEnabled?: boolean }>(`${environment.apiUrl}/customers/reminder-settings`).subscribe({
      next: res => {
        const emailEnabled = res?.emailEnabled === true;
        const smsEnabled = res?.smsEnabled === true;
        this.emailRemindersEnabled.set(emailEnabled);
        this.smsRemindersEnabled.set(smsEnabled);
        this.setControlEnabled("optInEmail", emailEnabled);
        this.setControlEnabled("optInSms", smsEnabled);
      },
      error: () => {
        this.emailRemindersEnabled.set(false);
        this.smsRemindersEnabled.set(false);
        this.setControlEnabled("optInEmail", false);
        this.setControlEnabled("optInSms", false);
      }
    });
  }

  private setControlEnabled(controlName: string, enabled: boolean) {
    const ctrl = this.form.get(controlName);
    if (enabled) ctrl?.enable({ emitEvent: false });
    else ctrl?.disable({ emitEvent: false });
  }

  businessName(): string {
    return this.auth.currentUser()?.practiceName?.trim() || "this business";
  }

  loadStates(country = "US") {
    this.http.get<{ code: string; name: string; country: string }[]>(
      `${environment.apiUrl}/states?country=${country}`
    ).subscribe(s => this.states.set(s));
  }

  avatarInitials(): string {
    const f = this.form.get("firstName")?.value ?? "";
    const l = this.form.get("lastName")?.value ?? "";
    return ((f[0] ?? "") + (l[0] ?? "")).toUpperCase() || "?";
  }

  doSearch() {
    this.adminSvc.searchCustomers(this.search).subscribe(c => this.customers.set(c));
  }

  openModal(c?: Customer) {
    this.loadReminderSettings();
    this.editing.set(!!c);
    this.error.set("");
    this.selected = c ?? null;
    this.customerPicture.set(null);
    this.pictureChanged = false;
    if (c) {
      this.form.patchValue({
        firstName: c.firstName,
        middleName: c.middleName ?? "",
        lastName: c.lastName,
        preferredName: c.preferredName ?? "",
        dob: c.dob ?? null,
        gender: c.gender ?? "Female",
        phone: c.phone ?? "",
        email: c.email ?? "",
        address1: c.address1 ?? "",
        address2: c.address2 ?? "",
        city: c.city ?? "",
        state: c.state ?? "",
        zip: c.zip ?? "",
        membershipType: c.membershipType ?? "None",
        referralSource: c.referralSource ?? "",
        emergencyContact: c.emergencyContact ?? "",
        emergencyPhone: c.emergencyPhone ?? "",
        allergies: c.allergies ?? "",
        consentOnFile: c.consentOnFile,
        optInEmail: c.optInEmail ?? false,
        optInSms: c.optInSms ?? false,
        preferredLanguage: c.preferredLanguage ?? "en",
        active: c.active,
      });
      this.adminSvc.getCustomerPicture(c.id).subscribe({
        next: res => this.customerPicture.set(res.pictureData),
        error: () => this.customerPicture.set(null)
      });
    } else {
      this.form.reset({
        gender: "Female", membershipType: "None",
        consentOnFile: false, active: true,
        optInEmail: false, optInSms: false, preferredLanguage: "en"
      });
    }
    this.showModal.set(true);
  }

  openAllVisits() {
    if (!this.selected) return;
    this.dialog.open(AllVisitsDialogComponent, {
      width: "860px",
      maxHeight: "90vh",
      data: {
        customerId: this.selected.id,
        customerFullName: `${this.selected.firstName} ${this.selected.lastName}`,
        currentApptId: null,
      }
    });
  }

  openLogs() {
    if (!this.selected) return;
    this.dialog.open(AuditLogsDialogComponent, {
      width: "780px",
      maxHeight: "82vh",
      data: {
        entityType: "CUSTOMER",
        entityId: this.selected.id,
        title: `${this.customerSingularLabel()} Audit Log — ${this.selected.firstName} ${this.selected.lastName}`,
      }
    });
  }

  closeModal() {
    this.stopCamera();
    this.showModal.set(false);
  }

  startCamera() {
    this.showCamera.set(true);
    setTimeout(() => {
      navigator.mediaDevices.getUserMedia({
        video: { width: 320, height: 240, facingMode: "user" }
      })
        .then(s => {
          this.stream = s;
          const video = document.querySelector('video');
          if (video) {
            video.srcObject = s;
          }
        })
        .catch(err => {
          this.snack.open("Could not access camera: " + err.message, "×", { duration: 3000 });
          this.showCamera.set(false);
        });
    }, 100);
  }

  stopCamera() {
    if (this.stream) {
      this.stream.getTracks().forEach(track => track.stop());
      this.stream = null;
    }
    this.showCamera.set(false);
  }

  captureSnapshot() {
    const video = document.querySelector('video');
    const canvas = document.createElement('canvas');
    if (video) {
      canvas.width = 300;
      canvas.height = 300;
      const ctx = canvas.getContext('2d');
      if (ctx) {
        const vWidth = video.videoWidth || 320;
        const vHeight = video.videoHeight || 240;
        const size = Math.min(vWidth, vHeight);
        const sx = (vWidth - size) / 2;
        const sy = (vHeight - size) / 2;
        ctx.drawImage(video, sx, sy, size, size, 0, 0, 300, 300);

        const dataUrl = canvas.toDataURL('image/jpeg', 0.75);
        this.customerPicture.set(dataUrl);
        this.pictureChanged = true;
      }
    }
    this.stopCamera();
  }

  deletePicture() {
    this.customerPicture.set(null);
    this.pictureChanged = true;
  }

  save() {
    if (this.form.invalid) { this.form.markAllAsTouched(); return; }
    const val = this.form.getRawValue() as any;
    if (val.optInEmail && !(val.email ?? "").trim()) {
      this.form.get("email")?.markAsTouched();
      this.error.set("Email address is required when opting in to email reminders.");
      return;
    }
    if (val.optInSms && !(val.phone ?? "").trim()) {
      this.form.get("phone")?.markAsTouched();
      this.error.set("Phone number is required when opting in to SMS reminders.");
      return;
    }
    this.saving.set(true);
    this.error.set("");
    const req = this.editing()
      ? this.adminSvc.updateCustomer(this.selected!.id, val)
      : this.adminSvc.createCustomer(val);
    req.subscribe({
      next: (savedCust) => {
        if (this.pictureChanged) {
          this.adminSvc.updateCustomerPicture(savedCust.id, this.customerPicture()).subscribe({
            next: () => {
              this.saving.set(false);
              this.closeModal();
              this.snack.open(`${this.customerSingularLabel()} saved.`, "×", { duration: 3000 });
              this.doSearch();
            },
            error: e => {
              this.saving.set(false);
              this.error.set(`${this.customerSingularLabel()} saved, but failed to upload photo: ` + (e.error?.message ?? ""));
            }
          });
        } else {
          this.saving.set(false);
          this.closeModal();
          this.snack.open(`${this.customerSingularLabel()} saved.`, "×", { duration: 3000 });
          this.doSearch();
        }
      },
      error: e => {
        this.saving.set(false);
        this.error.set(e.error?.message ?? "An error occurred.");
      }
    });
  }
}