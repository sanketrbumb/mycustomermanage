import { Component, OnInit, computed, signal } from "@angular/core";
import { CommonModule } from "@angular/common";
import { FormsModule, ReactiveFormsModule, FormBuilder, Validators } from "@angular/forms";
import { MatSnackBar, MatSnackBarModule } from "@angular/material/snack-bar";
import { MatDialog, MatDialogModule } from "@angular/material/dialog";
import { HttpClient } from "@angular/common/http";
import { forkJoin, of } from "rxjs";
import { AdminService } from "../../../core/services/admin.service";
import { AuthService } from "../../../core/services/auth.service";
import { BillingService } from "../../../core/services/billing.service";
import { NavLabelService } from "../../../core/services/nav-label.service";
import { Customer, CustomerInsurance, Insurance, InsurancePlanType, Location, SupportedLanguage } from "../../../shared/models/admin.model";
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
              <th>Email</th>@if (membershipEnabled()) {<th>Membership</th>}<th>Status</th><th>Actions</th>
            </tr>
          </thead>
          <tbody>
            @for (c of customers(); track c.id) {
              <tr [class.inactive-row]="!c.active">
                <td><strong>{{ c.lastName }}, {{ c.firstName }}</strong></td>
                <td>{{ c.dob ? (c.dob | date:"mediumDate") : "—" }}</td>
                <td>{{ c.phone || "—" }}</td>
                <td>{{ c.email || "—" }}</td>
                @if (membershipEnabled()) {
                  <td>{{ c.membershipType || "None" }}</td>
                }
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
                <td [attr.colspan]="membershipEnabled() ? 7 : 6" style="text-align:center;padding:32px;color:var(--ink-light);">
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
              <div class="status-card" [ngClass]="form.get('active')?.value ? 'status-active' : 'status-inactive'">
                <span class="status-icon">{{ form.get("active")?.value ? "✓" : "✕" }}</span>
                <span>{{ form.get("active")?.value ? "Active " + customerSingularLabel() : "Inactive " + customerSingularLabel() }}</span>
              </div>
              @if (form.get("consentOnFile")?.value) {
                <div class="status-card status-info">
                  <span class="status-icon">📋</span>
                  <span>Consent Signed</span>
                </div>
              }
              @if (membershipEnabled() && form.get("membershipType")?.value && form.get("membershipType")?.value !== "None") {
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
              <div class="patient-header-row">
                <span class="patient-header-title">{{ headerNameSummary() }}</span>
                <span class="patient-header-sep">·</span>
                <span class="patient-header-dob">
                  DOB: {{ form.get("dob")?.value ? (form.get("dob")?.value | date:"MM/dd/yyyy") : "—" }}
                </span>
                <span class="patient-header-mode">Edit mode</span>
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
                    <div class="pg4-spacer"></div>
                    <div class="form-group pg4-half">
                      <label class="form-label">Address Line 1</label>
                      <input class="form-control" formControlName="address1"
                             placeholder="Street address"/>
                    </div>
                    <div class="form-group pg4-half">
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
                <div class="pg2" style="margin-top:10px;">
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

                    <!-- Appointment Notifications Opt-in -->
                    <div style="margin-top: 12px; padding-top: 10px; border-top: 1px dashed #c3c6d6;">
                      <div style="font-size: 11px; font-weight: 700; color: #003d9b; margin-bottom: 8px; text-transform: uppercase; letter-spacing: 0.05em;">
                        Appointment Notifications
                      </div>
                      <div class="reminder-optin-row">
                        <label class="checkbox-label" [style.opacity]="emailRemindersEnabled() ? '1' : '0.6'"
                               [style.cursor]="emailRemindersEnabled() ? 'pointer' : 'not-allowed'"
                               style="display: inline-flex; align-items: center; gap: 5px; font-size: 12.5px; white-space: nowrap; flex-shrink: 0;">
                          <input type="checkbox" formControlName="optInEmail" style="flex-shrink:0;" />
                          <span>Opt in to Email</span>
                        </label>

                        <div style="display: inline-flex; align-items: center; gap: 6px; flex-wrap: nowrap; flex-shrink: 0;">
                          <label class="checkbox-label" [style.opacity]="smsRemindersEnabled() ? '1' : '0.6'"
                                 [style.cursor]="smsRemindersEnabled() ? 'pointer' : 'not-allowed'"
                                 style="display: inline-flex; align-items: center; gap: 5px; font-size: 12.5px; white-space: nowrap; flex-shrink: 0;">
                            <input type="checkbox"
                                   formControlName="optInSms"
                                   (change)="onSmsOptInCheckboxChange($event)"
                                   style="flex-shrink:0;" />
                            <span>Opt in to SMS</span>
                          </label>
                          <button type="button" class="sms-terms-link" (click)="openSmsConsentPopup()">
                            Consent
                            @if (smsConsentViewed()) {
                              <span style="font-size:11px;color:#166534;font-weight:700;">✓</span>
                            }
                          </button>
                        </div>
                      </div>

                      @if (!emailRemindersEnabled() || !smsRemindersEnabled()) {
                        <div style="display: flex; gap: 10px; flex-wrap: wrap; margin-top: 4px;">
                          @if (!emailRemindersEnabled()) {
                            <span style="font-size: 11px; color: var(--ink-light);">
                              (Enable Email Notifications under Settings → Email)
                            </span>
                          }
                          @if (!smsRemindersEnabled()) {
                            <span style="font-size: 11px; color: var(--ink-light);">
                              (Enable SMS Notifications under Settings → SMS)
                            </span>
                          }
                        </div>
                      }
                      @if (smsConsentPrompt()) {
                        <div style="margin-top:4px;font-size:11.5px;color:#9a1f17;">
                          {{ smsConsentPrompt() }}
                        </div>
                      }

                      @if (form.get('optInEmail')?.value || form.get('optInSms')?.value) {
                        <div class="reminder-lang-row">
                          <label class="form-label" for="customerReminderLang" style="margin:0;white-space:nowrap;">Reminder Language</label>
                          <select id="customerReminderLang" class="form-control" formControlName="preferredLanguage" style="width:180px;">
                            @for (l of languages(); track l.code) {
                              <option [value]="l.code">{{ l.name }}</option>
                            }
                          </select>
                        </div>
                      }
                    </div>
                  </div>
                  <div class="patient-section">
                    <div class="patient-section-title">Section 3 — Emergency Contacts &amp; Allergies</div>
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
                </div>

                @if (membershipEnabled()) {
                  <!-- Optional Section: Membership & Referral (Tenancy controlled) -->
                  <div class="patient-section" style="margin-top:10px;">
                    <div class="patient-section-title">Membership &amp; Referral</div>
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
                }

                @if (insurancesEnabled()) {
                  <!-- Insurance Section (Tenancy controlled) -->
                  <div class="patient-section insurance-section" style="margin-top:10px;">
                    <div class="section-header-inline">
                      <div class="patient-section-title" style="margin-bottom:0;border-bottom:none;padding-bottom:0;">
                        Insurance ({{ customerInsurances().length }})
                      </div>
                      <button type="button" class="btn btn-outline btn-sm" (click)="openInsurancePopup()">
                        + Add
                      </button>
                    </div>
                    <div class="section-divider-thin"></div>

                    @if (insurancePrompt()) {
                      <div class="error-alert" style="margin-bottom:10px;">{{ insurancePrompt() }}</div>
                    }

                    <div class="insurance-table-wrap">
                      <table class="crm-table insurance-table">
                        <thead>
                          <tr>
                            <th>Name</th>
                            <th>Subscriber ID</th>
                            <th>Copay</th>
                            <th style="width:130px;text-align:right;">Actions</th>
                          </tr>
                        </thead>
                        <tbody>
                          @if (loadingInsurances()) {
                            <tr>
                              <td colspan="4" style="text-align:center;padding:14px;color:var(--ink-light);">
                                Loading subscriber insurances…
                              </td>
                            </tr>
                          } @else {
                            @for (p of customerInsurances(); track $index) {
                              <tr [class.inactive-row]="!p.active">
                                <td>
                                  <strong>{{ p.insuranceName || "—" }}</strong>
                                  @if (p.planType) {
                                    <span class="badge badge-info" style="font-size:10px;margin-left:6px;">{{ p.planType }}</span>
                                  }
                                  @if (p.active === false) {
                                    <span class="badge badge-danger" style="font-size:10px;margin-left:4px;">Inactive</span>
                                  }
                                </td>
                                <td>{{ p.subscriberId || "—" }}</td>
                                <td>{{ formatCopay(p.copay) }}</td>
                                <td style="text-align:right;white-space:nowrap;">
                                  <button type="button" class="btn btn-ghost btn-sm btn-icon"
                                          title="Edit insurance"
                                          (click)="openInsurancePopup(p, $index)">✏️</button>
                                  <button type="button" class="btn btn-danger btn-sm"
                                          style="margin-left:6px;"
                                          (click)="removeInsurancePolicy(p, $index)">
                                    Delete
                                  </button>
                                </td>
                              </tr>
                            }
                            @if (!customerInsurances().length) {
                              <tr>
                                <td colspan="4" style="text-align:center;padding:14px;color:var(--ink-light);">
                                  @if (!editing() && !hasMandatoryFields()) {
                                    Enter mandatory {{ customerSingularLabel().toLowerCase() }} fields (First Name, Last Name, Phone) before adding insurance.
                                  } @else {
                                    No subscriber insurance added yet. Click "+ Add" to attach an insurance policy.
                                  }
                                </td>
                              </tr>
                            }
                          }
                        </tbody>
                      </table>
                    </div>
                  </div>
                }

                <!-- Legal / Administrative (Bottom below Insurance) -->
                <div class="patient-section" style="margin-top:10px;">
                  <div class="patient-section-title">Legal / Administrative</div>
                  <div class="legal-row">
                    <div class="legal-item-check">
                      <label class="legal-check-left">
                        <input type="checkbox"
                               formControlName="consentOnFile"
                               (change)="onConsentCheckboxChange($event)"/>
                        <div>
                          <div class="legal-label">Consent Form Signed</div>
                          <div class="legal-sub">HIPAA and general treatment consent</div>
                        </div>
                      </label>
                      <div class="legal-date-wrap">
                        <label class="form-label" style="margin:0;">Date Signed</label>
                        <input type="date"
                               class="form-control"
                               formControlName="consentSignedDate"
                               [max]="today"
                               style="width:170px;"/>
                      </div>
                    </div>
                    <div class="legal-item-check">
                      <label class="legal-check-left">
                        <input type="checkbox"
                               [checked]="!form.get('active')?.value"
                               (change)="onInactiveCheckboxChange($event)"/>
                        <div>
                          <div class="legal-label">Inactive {{ customerSingularLabel() }}</div>
                          <div class="legal-sub">Check to mark inactive and hide from active scheduling</div>
                        </div>
                      </label>
                      <div class="legal-date-wrap">
                        <label class="form-label" style="margin:0;">Inactive Date</label>
                        <input type="date"
                               class="form-control"
                               formControlName="inactiveDate"
                               [max]="today"
                               style="width:170px;"/>
                      </div>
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
              <button class="btn btn-ghost btn-sm" (click)="closeModal()">Cancel</button>
              <button class="btn btn-primary btn-sm" (click)="save()" [disabled]="saving()">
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

    <!-- ── Subscriber Insurance popup ──────────────────────────────────── -->
    @if (showInsurancePopup()) {
      <div class="crm-overlay" style="z-index: 2000; padding: 24px;" (click)="closeInsurancePopup()">
        <div class="ins-popup" (click)="$event.stopPropagation()">
          <div class="ins-modal-header">
            <span class="ins-modal-title">
              {{ editingInsuranceIndex() !== null ? "Edit Subscriber Insurance" : "Add Subscriber Insurance" }}
            </span>
            <button type="button" class="ins-close-btn" (click)="closeInsurancePopup()">✕</button>
          </div>
          <div class="ins-modal-body" [formGroup]="insuranceForm">
            <div class="form-group">
              <label class="form-label">Insurance Name *</label>
              <input class="form-control"
                     [ngModel]="insuranceSearch"
                     (ngModelChange)="onInsuranceSearchChange($event)"
                     [ngModelOptions]="{ standalone: true }"
                     placeholder="Search insurance name (supports * and ? wildcards, e.g. *aetna*, blue*cross)…"/>

              @if (selectedInsuranceOption(); as selIns) {
                <div class="selected-ins-pill">
                  <span>
                    Selected: <strong>{{ selIns.name }}</strong>
                    ({{ selIns.planType }}{{ selIns.payerId ? " · Payer " + selIns.payerId : "" }})
                  </span>
                </div>
              }

              @if (showInsuranceSearchResults()) {
                <div class="ins-picker-list">
                  @for (ins of filteredAvailableInsurances(); track ins.id) {
                    <button type="button"
                            class="ins-picker-option"
                            [class.selected]="insuranceForm.get('insuranceId')?.value === ins.id"
                            (click)="selectInsuranceOption(ins)">
                      <span class="ins-picker-name">{{ ins.name }}</span>
                      <span class="ins-picker-meta">
                        {{ ins.planType }}{{ ins.payerId ? " · Payer: " + ins.payerId : "" }}{{ insuranceLocationLabel(ins) }}
                      </span>
                    </button>
                  }
                  @if (!filteredAvailableInsurances().length) {
                    <div style="padding:12px;font-size:12px;color:var(--ink-light);text-align:center;">
                      No active insurances matched "{{ insuranceSearch.trim() }}". Check spelling or add under Admin → Library → Master Lists → Insurances.
                    </div>
                  }
                </div>
              } @else if (!selectedInsuranceOption()) {
                <div style="margin-top:6px;font-size:12px;color:var(--ink-light);">
                  Enter an insurance name to search (supports wildcards like <code>*</code> or <code>?</code>), then select from matching results.
                </div>
              }
              @if (insuranceForm.get("insuranceId")?.touched && insuranceForm.get("insuranceId")?.invalid) {
                <div style="font-size:11px;color:var(--danger);margin-top:4px;">Please search and select an insurance above.</div>
              }
            </div>

            <div class="g2" style="margin-top:16px;gap:16px;">
              <div class="form-group">
                <label class="form-label">Subscriber ID *</label>
                <input class="form-control"
                       formControlName="subscriberId"
                       placeholder="e.g. SUB-123456789"
                       [class.fc-error]="insuranceForm.get('subscriberId')?.invalid && insuranceForm.get('subscriberId')?.touched"/>
              </div>
              <div class="form-group">
                <label class="form-label">Group ID</label>
                <input class="form-control"
                       formControlName="groupId"
                       placeholder="e.g. GRP-98765"/>
              </div>
              <div class="form-group">
                <label class="form-label">Coverage Start Date</label>
                <input type="date" class="form-control" formControlName="coverageStartDate"/>
              </div>
              <div class="form-group">
                <label class="form-label">Coverage End Date</label>
                <input type="date" class="form-control" formControlName="coverageEndDate"/>
              </div>
              <div class="form-group">
                <label class="form-label">Copay ($)</label>
                <input type="number" step="0.01" min="0" class="form-control"
                       formControlName="copay"
                       placeholder="0.00"/>
              </div>
              <div class="form-group" style="display:flex;align-items:flex-end;">
                <label style="width:100%;display:flex;align-items:center;gap:10px;padding:10px 14px;background:#f4f7f6;border:1px solid #d7e2de;border-radius:8px;cursor:pointer;">
                  <input type="checkbox" formControlName="active" style="width:16px;height:16px;accent-color:var(--jade);"/>
                  <span style="font-size:13px;font-weight:600;color:#1c1c1c;">Active Policy</span>
                </label>
              </div>
            </div>

            @if (insuranceError()) {
              <div class="error-alert" style="margin-top:14px;">{{ insuranceError() }}</div>
            }
          </div>
          <div class="ins-modal-footer">
            <button type="button" class="btn btn-ghost" (click)="closeInsurancePopup()">Cancel</button>
            <button type="button" class="btn btn-primary" (click)="saveInsurancePolicy()" [disabled]="savingInsurance()">
              {{ savingInsurance() ? "Saving…" : (editingInsuranceIndex() !== null ? "Save Insurance" : "Add Insurance") }}
            </button>
          </div>
        </div>
      </div>
    }

    <!-- ── SMS Consent Terms popup ─────────────────────────────────────── -->
    @if (showSmsConsentPopup()) {
      <div class="crm-overlay" style="z-index: 2100; padding: 24px;" (click)="closeSmsConsentPopup()">
        <div class="confirm-popup" (click)="$event.stopPropagation()">
          <div class="ins-modal-header">
            <span class="ins-modal-title">SMS Reminder Consent Terms</span>
            <button type="button" class="ins-close-btn" (click)="closeSmsConsentPopup()">✕</button>
          </div>
          <div class="ins-modal-body">
            <p style="margin:0;font-size:13.5px;line-height:1.6;color:var(--ink);">
              By checking <strong>Opt in to SMS Reminders</strong>, the {{ customerSingularLabel().toLowerCase() }} consents to receive automated appointment reminder SMS text messages from
              <strong>{{ businessName() }}</strong> at the phone number provided.
            </p>
            <p style="margin:10px 0 0;font-size:13px;line-height:1.55;color:var(--ink-mid);">
              Message frequency may vary. Message and data rates may apply. Consent is not a condition of purchase or service.
              Reply <strong>STOP</strong> to opt out at any time or <strong>HELP</strong> for help.
              Mobile opt-in data and phone numbers will not be shared with third parties or affiliates for marketing or promotional purposes.
            </p>
          </div>
          <div class="ins-modal-footer">
            <button type="button" class="btn btn-ghost" (click)="closeSmsConsentPopup()">Close</button>
            @if (smsRemindersEnabled()) {
              <button type="button" class="btn btn-primary" (click)="acceptSmsConsentAndOptIn()">I Agree &amp; Opt In</button>
            }
          </div>
        </div>
      </div>
    }

    <!-- ── Inactive Customer Confirmation popup ────────────────────────── -->
    @if (showInactiveConfirm()) {
      <div class="crm-overlay" style="z-index: 2100; padding: 24px;" (click)="cancelInactive()">
        <div class="confirm-popup" (click)="$event.stopPropagation()">
          <div class="ins-modal-header">
            <span class="ins-modal-title">Mark {{ customerSingularLabel() }} Inactive</span>
            <button type="button" class="ins-close-btn" (click)="cancelInactive()">✕</button>
          </div>
          <div class="ins-modal-body">
            <p style="margin:0;font-size:14px;color:var(--ink);line-height:1.55;">
              Are you sure you want to mark
              <strong>{{ headerNameSummary() }}</strong>
              as <strong>Inactive</strong>?
            </p>
            <p style="margin:10px 0 0;font-size:13px;color:var(--ink-mid);">
              Inactive {{ customerPluralLabel().toLowerCase() }} are hidden from active scheduling. You can capture or adjust the Inactive Date next to the checkbox.
            </p>
          </div>
          <div class="ins-modal-footer">
            <button type="button" class="btn btn-ghost" (click)="cancelInactive()">Cancel</button>
            <button type="button" class="btn btn-danger" (click)="confirmInactive()">Mark Inactive</button>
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
      padding: 14px 12px;
      overflow-y: auto;
      gap: 0;
    }
    .sidebar-avatar-wrap { display:flex; justify-content:center; margin-bottom:12px; }
    .sidebar-avatar {
      width: 64px; height: 64px;
      border-radius: 50%;
      background: #e8f2ee;
      color: var(--jade);
      display: flex; align-items: center; justify-content: center;
      font-size: 22px; font-weight: 700;
      font-family: var(--font-display);
      border: 2px solid #b7d4c8;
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
    .status-active   { background: #dcfce7; color: #166534; }
    .status-inactive { background: #fee2e2; color: #991b1b; }
    .status-info     { background: #dbeafe; color: #1e40af; }
    .status-gold     { background: #fef9c3; color: #854d0e; }
    .status-warn     { background: #fef3c7; color: #92400e; }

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
      padding: 8px 16px 8px 12px;
      border-bottom: 1px solid #c3c6d6;
      display: flex;
      justify-content: space-between;
      align-items: center;
      gap: 12px;
      background: #faf9ff;
      flex-shrink: 0;
    }
    .patient-header-row {
      display: flex;
      align-items: center;
      gap: 10px;
      min-width: 0;
      flex-wrap: nowrap;
      overflow: hidden;
    }
    .patient-header-title {
      font-family: var(--font-display);
      font-size: 18px;
      font-weight: 700;
      color: #051a3e;
      white-space: nowrap;
      overflow: hidden;
      text-overflow: ellipsis;
    }
    .patient-header-sep { color: #737685; font-weight: 600; flex-shrink: 0; }
    .patient-header-dob {
      font-size: 13px;
      font-weight: 600;
      color: #434654;
      white-space: nowrap;
      flex-shrink: 0;
    }
    .patient-header-mode {
      font-size: 11px;
      font-weight: 700;
      color: #003d9b;
      background: #e9edff;
      padding: 2px 8px;
      border-radius: 999px;
      text-transform: uppercase;
      letter-spacing: .06em;
      white-space: nowrap;
      flex-shrink: 0;
    }

    /* Scrollable body */
    .patient-body {
      flex: 1;
      overflow-y: auto;
      padding: 6px 12px 12px 1px;
    }

    .sms-terms-link {
      background: none;
      border: none;
      padding: 0;
      color: var(--jade);
      font-size: 12px;
      font-weight: 600;
      text-decoration: underline;
      cursor: pointer;
      display: inline-flex;
      align-items: center;
      gap: 4px;
    }
    .sms-terms-link:hover { color: var(--jade-mid); }
    .reminder-optin-row {
      display: flex;
      align-items: center;
      gap: 14px;
      flex-wrap: nowrap;
      overflow-x: auto;
    }
    .reminder-lang-row {
      display: flex;
      align-items: center;
      gap: 10px;
      margin-top: 10px;
      flex-wrap: wrap;
    }

    /* Sections */
    .patient-section {
      background: #fff;
      border: 1px solid #c3c6d6;
      border-radius: 8px;
      padding: 14px;
    }
    .patient-section-title {
      font-size: 11px; font-weight: 700; text-transform: uppercase;
      letter-spacing: .07em; color: #003d9b;
      margin-bottom: 10px;
      padding-bottom: 5px;
      border-bottom: 1px solid #e9edff;
    }

    /* 4-column grid for section 1 */
    .pg4 { display: grid; grid-template-columns: repeat(4,1fr); gap: 10px; }
    .pg4-spacer { grid-column: span 2; }
    .pg4-half { grid-column: span 2; }
    /* 2-column grid */
    .pg2 { display: grid; grid-template-columns: 1fr 1fr; gap: 12px; }
    .g2  { display: grid; grid-template-columns: 1fr 1fr; gap: 12px; }

    /* Legal checkboxes + dates */
    .legal-row  { display: flex; flex-direction: column; gap: 8px; }
    .legal-item-check {
      display: flex;
      justify-content: space-between;
      align-items: center;
      flex-wrap: wrap;
      gap: 14px;
      padding: 12px 14px;
      background: #f1f3ff;
      border-radius: 8px;
    }
    .legal-check-left {
      display: flex;
      align-items: flex-start;
      gap: 10px;
      cursor: pointer;
    }
    .legal-check-left input[type="checkbox"] {
      width: 17px;
      height: 17px;
      margin-top: 2px;
      accent-color: var(--jade);
      cursor: pointer;
      flex-shrink: 0;
    }
    .legal-date-wrap {
      display: flex;
      align-items: center;
      gap: 10px;
    }
    .legal-label { font-size: 13px; font-weight: 600; color: #051a3e; }
    .legal-sub   { font-size: 12px; color: #737685; margin-top:2px; }

    /* Footer */
    .patient-footer {
      padding: 6px 16px;
      border-top: 1px solid #c3c6d6;
      display: flex;
      justify-content: flex-end;
      gap: 8px;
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

    /* Insurance Section & Popup */
    .insurance-section {
      padding: 10px 14px;
    }
    .section-header-inline {
      display: flex;
      justify-content: space-between;
      align-items: center;
      margin-bottom: 4px;
    }
    .section-divider-thin {
      height: 1px;
      background: #e9edff;
      margin-bottom: 8px;
    }
    .insurance-table-wrap {
      border: 1px solid #dce1f4;
      border-radius: 8px;
      overflow-x: auto;
    }
    .insurance-table {
      width: 100%;
      border-collapse: collapse;
    }
    .insurance-table th {
      padding: 8px 12px;
      font-size: 11px;
    }
    .insurance-table td {
      padding: 8px 12px;
      font-size: 13px;
      color: #1c1c1c;
      background: #ffffff;
    }
    .ins-popup {
      width: min(700px, calc(100vw - 48px));
      max-height: calc(100vh - 48px);
      margin: 24px;
      background: #fff;
      border-radius: var(--radius-lg);
      box-shadow: 0 20px 60px rgba(0, 0, 0, 0.3);
      display: flex;
      flex-direction: column;
      overflow: hidden;
    }
    .confirm-popup {
      width: min(460px, calc(100vw - 48px));
      max-height: calc(100vh - 48px);
      margin: 24px;
      background: #fff;
      border-radius: var(--radius-lg);
      box-shadow: 0 20px 60px rgba(0, 0, 0, 0.3);
      display: flex;
      flex-direction: column;
      overflow: hidden;
    }
    .ins-modal-header {
      padding: 8px 16px;
      background: var(--jade);
      color: #ffffff;
      display: flex;
      align-items: center;
      justify-content: space-between;
      flex-shrink: 0;
    }
    .ins-modal-title {
      font-family: var(--font-display);
      font-size: 16px;
      font-weight: 600;
      color: #ffffff;
    }
    .ins-close-btn {
      background: none;
      border: none;
      color: #ffffff;
      font-size: 17px;
      cursor: pointer;
      line-height: 1;
      opacity: 0.9;
    }
    .ins-close-btn:hover { opacity: 1; }
    .ins-modal-body {
      padding: 24px 28px;
      overflow-y: auto;
      flex: 1;
    }
    .ins-modal-footer {
      padding: 16px 28px;
      border-top: 1px solid var(--stone-mid);
      background: #faf9ff;
      display: flex;
      justify-content: flex-end;
      gap: 10px;
      flex-shrink: 0;
    }
    .selected-ins-pill {
      margin-top: 6px;
      padding: 6px 10px;
      border-radius: 6px;
      background: #e9edff;
      color: #051a3e;
      font-size: 12px;
    }
    .ins-picker-list {
      margin-top: 6px;
      max-height: 150px;
      overflow-y: auto;
      border: 1px solid #d7dcf0;
      border-radius: 8px;
      background: #fafbff;
      display: flex;
      flex-direction: column;
    }
    .ins-picker-option {
      text-align: left;
      border: none;
      border-bottom: 1px solid #edf0fa;
      background: transparent;
      padding: 8px 10px;
      cursor: pointer;
      display: flex;
      justify-content: space-between;
      align-items: center;
      gap: 8px;
    }
    .ins-picker-option:last-child { border-bottom: none; }
    .ins-picker-option:hover { background: #eef2ff; }
    .ins-picker-option.selected { background: #dbe4ff; font-weight: 600; }
    .ins-picker-name { font-size: 13px; color: #051a3e; }
    .ins-picker-meta { font-size: 11px; color: #5b6070; white-space: nowrap; }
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
  membershipEnabled = signal(false);
  insurancesEnabled = signal(false);
  today = localDateStr();
  search = "";
  showModal = signal(false);
  editing = signal(false);
  saving = signal(false);
  error = signal("");
  selected: Customer | null = null;

  customerInsurances = signal<CustomerInsurance[]>([]);
  loadingInsurances = signal(false);
  availableInsurances = signal<Insurance[]>([]);
  showInsurancePopup = signal(false);
  showInactiveConfirm = signal(false);
  showSmsConsentPopup = signal(false);
  smsConsentViewed = signal(false);
  smsConsentPrompt = signal("");
  editingInsuranceIndex = signal<number | null>(null);
  editingCustomerInsuranceId = signal<number | null>(null);
  savingInsurance = signal(false);
  insuranceError = signal("");
  insurancePrompt = signal("");
  insuranceSearch = "";
  showInsuranceSearchResults = signal(false);
  selectedInsuranceOption = signal<Insurance | null>(null);
  private nextTempInsuranceId = -1;

  insuranceForm = this.fb.group({
    insuranceId: [null as number | null, Validators.required],
    subscriberId: ["", Validators.required],
    groupId: [""],
    coverageStartDate: [null as string | null],
    coverageEndDate: [null as string | null],
    copay: [null as number | null],
    active: [true],
  });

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
    consentSignedDate: [null as string | null],
    optInEmail: [false],
    optInSms: [false],
    preferredLanguage: ["en"],
    active: [true],
    inactiveDate: [null as string | null],
  });

  constructor(
    private adminSvc: AdminService,
    private auth: AuthService,
    private billingSvc: BillingService,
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
    this.loadFeatureFlags();
  }

  private loadFeatureFlags() {
    this.billingSvc.getTenantFeatures().subscribe({
      next: res => {
        const membership = res?.features?.["ENABLE_MEMBERSHIP"] === true;
        const insurances = res?.features?.["ENABLE_INSURANCES"] === true;
        this.membershipEnabled.set(membership);
        this.insurancesEnabled.set(insurances);
        if (insurances) {
          this.loadAvailableInsurances();
        }
      },
      error: () => {
        this.membershipEnabled.set(false);
        this.insurancesEnabled.set(false);
      }
    });
  }

  private loadAvailableInsurances() {
    this.adminSvc.getInsurances(true).subscribe({
      next: list => this.availableInsurances.set(list ?? []),
      error: () => this.availableInsurances.set([])
    });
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

  headerNameSummary(): string {
    const last = (this.form.get("lastName")?.value ?? "").trim();
    const first = (this.form.get("firstName")?.value ?? "").trim();
    const middle = (this.form.get("middleName")?.value ?? "").trim();
    const mi = middle ? middle[0].toUpperCase() : "";
    if (!last && !first) {
      return `New ${this.customerSingularLabel()}`;
    }
    const nameParts = [
      last && first ? `${last}, ${first}` : (last || first),
      mi ? `${mi}.` : ""
    ].filter(Boolean);
    return nameParts.join(" ");
  }

  onInsuranceSearchChange(value: string): void {
    this.insuranceSearch = value ?? "";
    const trimmed = this.insuranceSearch.trim();
    this.showInsuranceSearchResults.set(trimmed.length > 0);
    const currentSel = this.selectedInsuranceOption();
    if (!trimmed || (currentSel && trimmed !== (currentSel.name ?? "").trim())) {
      this.selectedInsuranceOption.set(null);
      this.insuranceForm.patchValue({ insuranceId: null });
    }
  }

  filteredAvailableInsurances(): Insurance[] {
    const q = this.insuranceSearch.trim();
    if (!q) return [];
    const list = this.availableInsurances();
    const regex = this.buildWildcardRegex(q);
    return list.filter(i => regex.test(i.name ?? ""));
  }

  private buildWildcardRegex(pattern: string): RegExp {
    const escaped = pattern.replace(/[.+^${}()|[\]\\]/g, "\\$&");
    const regexBody = escaped.replace(/\*/g, ".*").replace(/\?/g, ".");
    return new RegExp(regexBody, "i");
  }

  doSearch() {
    this.adminSvc.searchCustomers(this.search).subscribe(c => this.customers.set(c));
  }

  openModal(c?: Customer) {
    this.loadReminderSettings();
    this.loadFeatureFlags();
    this.editing.set(!!c);
    this.error.set("");
    this.insurancePrompt.set("");
    this.smsConsentPrompt.set("");
    this.smsConsentViewed.set(!!c?.optInSms);
    this.selected = c ?? null;
    this.customerPicture.set(null);
    this.pictureChanged = false;
    this.customerInsurances.set([]);
    this.loadingInsurances.set(false);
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
        consentSignedDate: c.consentSignedDate ?? null,
        optInEmail: c.optInEmail ?? false,
        optInSms: c.optInSms ?? false,
        preferredLanguage: c.preferredLanguage ?? "en",
        active: c.active,
        inactiveDate: c.inactiveDate ?? null,
      });
      this.setControlEnabled("consentSignedDate", !!c.consentOnFile);
      this.setControlEnabled("inactiveDate", !c.active);
      this.adminSvc.getCustomerPicture(c.id).subscribe({
        next: res => this.customerPicture.set(res.pictureData),
        error: () => this.customerPicture.set(null)
      });
      this.loadCustomerInsurances(c.id);
    } else {
      this.form.reset({
        gender: "Female", membershipType: "None",
        consentOnFile: false, consentSignedDate: null, active: true, inactiveDate: null,
        optInEmail: false, optInSms: false, preferredLanguage: "en"
      });
      this.setControlEnabled("consentSignedDate", false);
      this.setControlEnabled("inactiveDate", false);
    }
    this.showModal.set(true);
  }

  private loadCustomerInsurances(customerId: number, preserveOnError = false) {
    this.loadingInsurances.set(true);
    this.adminSvc.getCustomerInsurances(customerId).subscribe({
      next: list => {
        this.loadingInsurances.set(false);
        this.customerInsurances.set(Array.isArray(list) ? list : []);
      },
      error: e => {
        this.loadingInsurances.set(false);
        if (!preserveOnError) {
          this.customerInsurances.set([]);
        }
        if (this.insurancesEnabled()) {
          this.error.set(e?.error?.message ?? "Could not load customer insurances.");
        }
      }
    });
  }

  formatCopay(value: unknown): string {
    const num = Number(value ?? 0);
    return "$" + (Number.isFinite(num) ? num.toFixed(2) : "0.00");
  }

  hasMandatoryFields(): boolean {
    const first = (this.form.get("firstName")?.value ?? "").trim();
    const last = (this.form.get("lastName")?.value ?? "").trim();
    const phone = (this.form.get("phone")?.value ?? "").trim();
    if (!first || !last || !phone) return false;
    if (this.form.get("optInEmail")?.value && !(this.form.get("email")?.value ?? "").trim()) {
      return false;
    }
    return true;
  }

  onConsentCheckboxChange(event: Event) {
    const checked = (event.target as HTMLInputElement).checked;
    this.setControlEnabled("consentSignedDate", checked);
    if (checked) {
      if (!this.form.get("consentSignedDate")?.value) {
        this.form.patchValue({ consentSignedDate: this.today });
      }
    } else {
      this.form.patchValue({ consentSignedDate: null });
    }
  }

  onInactiveCheckboxChange(event: Event) {
    const input = event.target as HTMLInputElement;
    if (input.checked) {
      // Revert visual check until user confirms in popup
      input.checked = false;
      this.showInactiveConfirm.set(true);
    } else {
      this.form.patchValue({ active: true, inactiveDate: null });
      this.setControlEnabled("inactiveDate", false);
    }
  }

  confirmInactive() {
    this.form.patchValue({
      active: false,
      inactiveDate: this.form.get("inactiveDate")?.value || this.today,
    });
    this.setControlEnabled("inactiveDate", true);
    this.showInactiveConfirm.set(false);
  }

  cancelInactive() {
    this.showInactiveConfirm.set(false);
  }

  openSmsConsentPopup() {
    this.smsConsentViewed.set(true);
    this.smsConsentPrompt.set("");
    this.showSmsConsentPopup.set(true);
  }

  closeSmsConsentPopup() {
    this.showSmsConsentPopup.set(false);
  }

  acceptSmsConsentAndOptIn() {
    this.smsConsentViewed.set(true);
    this.smsConsentPrompt.set("");
    if (this.smsRemindersEnabled()) {
      this.form.patchValue({ optInSms: true });
    }
    this.showSmsConsentPopup.set(false);
  }

  onSmsOptInCheckboxChange(event: Event) {
    const input = event.target as HTMLInputElement;
    if (input.checked && !this.smsConsentViewed()) {
      input.checked = false;
      this.form.patchValue({ optInSms: false });
      const msg = "Please click and read Consent before opting in to SMS reminders.";
      this.smsConsentPrompt.set(msg);
      this.snack.open(msg, "×", { duration: 4000 });
      return;
    }
    this.smsConsentPrompt.set("");
  }

  openInsurancePopup(policy?: CustomerInsurance, index?: number) {
    if (!policy && !this.editing() && !this.hasMandatoryFields()) {
      this.form.get("firstName")?.markAsTouched();
      this.form.get("lastName")?.markAsTouched();
      this.form.get("phone")?.markAsTouched();
      if (this.form.get("optInEmail")?.value) {
        this.form.get("email")?.markAsTouched();
      }
      const msg = "Please fill in the mandatory fields (First Name, Last Name, and Phone) before adding Insurance.";
      this.insurancePrompt.set(msg);
      this.snack.open(msg, "×", { duration: 4000 });
      return;
    }
    this.insurancePrompt.set("");
    this.insuranceError.set("");
    this.loadAvailableInsurances();
    if (policy && index !== undefined) {
      this.editingInsuranceIndex.set(index);
      this.editingCustomerInsuranceId.set(policy.id && policy.id > 0 ? policy.id : null);
      this.insuranceSearch = policy.insuranceName ?? "";
      this.showInsuranceSearchResults.set(false);
      this.selectedInsuranceOption.set({
        id: policy.insuranceId,
        name: policy.insuranceName,
        payerId: policy.payerId ?? "",
        planType: (policy.planType as InsurancePlanType) || "CI",
        active: true,
      });
      this.insuranceForm.reset({
        insuranceId: policy.insuranceId,
        subscriberId: policy.subscriberId ?? "",
        groupId: policy.groupId ?? "",
        coverageStartDate: policy.coverageStartDate ?? null,
        coverageEndDate: policy.coverageEndDate ?? null,
        copay: policy.copay ?? null,
        active: policy.active ?? true,
      });
    } else {
      this.editingInsuranceIndex.set(null);
      this.editingCustomerInsuranceId.set(null);
      this.insuranceSearch = "";
      this.showInsuranceSearchResults.set(false);
      this.selectedInsuranceOption.set(null);
      this.insuranceForm.reset({
        insuranceId: null,
        subscriberId: "",
        groupId: "",
        coverageStartDate: null,
        coverageEndDate: null,
        copay: null,
        active: true,
      });
    }
    this.showInsurancePopup.set(true);
  }

  insuranceLocationLabel(ins: Insurance): string {
    const parts = [ins.city, ins.state].filter(v => !!v);
    return parts.length ? " · " + parts.join(", ") : "";
  }

  selectInsuranceOption(ins: Insurance) {
    this.selectedInsuranceOption.set(ins);
    this.insuranceForm.patchValue({ insuranceId: ins.id });
    this.insuranceSearch = ins.name;
    this.showInsuranceSearchResults.set(false);
  }

  closeInsurancePopup() {
    this.showInsurancePopup.set(false);
  }

  saveInsurancePolicy() {
    // Auto-match exact insurance name if typed in search box without clicking list row
    if (!this.insuranceForm.get("insuranceId")?.value) {
      const q = this.insuranceSearch.trim().toLowerCase();
      if (q) {
        const exact = this.availableInsurances().find(i => (i.name ?? "").trim().toLowerCase() === q);
        if (exact) {
          this.selectInsuranceOption(exact);
        }
      }
    }
    if (this.insuranceForm.invalid) {
      this.insuranceForm.markAllAsTouched();
      this.insuranceError.set("Please select an Insurance and enter a Subscriber ID.");
      return;
    }
    const raw = this.insuranceForm.getRawValue();
    const start = raw.coverageStartDate || null;
    const end = raw.coverageEndDate || null;
    if (start && end && end < start) {
      this.insuranceError.set("Coverage End Date cannot be earlier than Coverage Start Date.");
      return;
    }

    const selIns = this.selectedInsuranceOption()
      ?? this.availableInsurances().find(i => i.id === raw.insuranceId)
      ?? null;

    const payload: Partial<CustomerInsurance> = {
      insuranceId: raw.insuranceId!,
      subscriberId: (raw.subscriberId ?? "").trim(),
      groupId: (raw.groupId ?? "").trim(),
      coverageStartDate: start,
      coverageEndDate: end,
      copay: raw.copay !== null && raw.copay !== undefined && raw.copay !== ("" as any) ? Number(raw.copay) : 0,
      active: raw.active !== false,
    };

    if (this.editing() && this.selected?.id) {
      this.savingInsurance.set(true);
      this.insuranceError.set("");
      const existingId = this.editingCustomerInsuranceId();
      const req = existingId
        ? this.adminSvc.updateCustomerInsurance(this.selected.id, existingId, payload)
        : this.adminSvc.createCustomerInsurance(this.selected.id, payload);
      req.subscribe({
        next: saved => {
          this.savingInsurance.set(false);
          const idx = this.editingInsuranceIndex();
          const current = [...this.customerInsurances()];
          if (idx !== null && idx >= 0 && idx < current.length) {
            current[idx] = saved;
          } else {
            current.unshift(saved);
          }
          this.customerInsurances.set(current);
          if (this.selected?.id) {
            this.loadCustomerInsurances(this.selected.id, true);
          }
          this.closeInsurancePopup();
          this.snack.open("Subscriber insurance saved.", "×", { duration: 2500 });
        },
        error: e => {
          this.savingInsurance.set(false);
          this.insuranceError.set(e.error?.message ?? "Failed to save subscriber insurance.");
        }
      });
    } else {
      const localPolicy: CustomerInsurance = {
        id: this.nextTempInsuranceId--,
        customerId: 0,
        insuranceId: payload.insuranceId!,
        insuranceName: selIns?.name ?? "Insurance",
        payerId: selIns?.payerId,
        planType: selIns?.planType ?? "CI",
        subscriberId: payload.subscriberId!,
        groupId: payload.groupId,
        coverageStartDate: payload.coverageStartDate,
        coverageEndDate: payload.coverageEndDate,
        copay: payload.copay ?? 0,
        active: payload.active ?? true,
      };
      const idx = this.editingInsuranceIndex();
      const current = [...this.customerInsurances()];
      if (idx !== null && idx >= 0 && idx < current.length) {
        current[idx] = localPolicy;
      } else {
        current.unshift(localPolicy);
      }
      this.customerInsurances.set(current);
      this.closeInsurancePopup();
    }
  }

  removeInsurancePolicy(policy: CustomerInsurance, index: number) {
    if (this.editing() && this.selected?.id && policy.id && policy.id > 0) {
      if (!confirm(`Remove insurance policy "${policy.insuranceName}" (${policy.subscriberId})?`)) return;
      this.adminSvc.deleteCustomerInsurance(this.selected.id, policy.id).subscribe({
        next: () => {
          this.customerInsurances.set(this.customerInsurances().filter((_, idx) => idx !== index));
          this.snack.open("Insurance removed.", "×", { duration: 2500 });
        },
        error: e => this.error.set(e.error?.message ?? "Failed to remove insurance policy.")
      });
    } else {
      this.customerInsurances.set(this.customerInsurances().filter((_, idx) => idx !== index));
    }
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
    val.dob = val.dob || null;
    val.consentSignedDate = val.consentOnFile ? (val.consentSignedDate || null) : null;
    val.inactiveDate = val.active ? null : (val.inactiveDate || null);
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
        const picReq$ = this.pictureChanged
          ? this.adminSvc.updateCustomerPicture(savedCust.id, this.customerPicture())
          : of(null);
        const queuedPolicies = !this.editing() && this.insurancesEnabled()
          ? this.customerInsurances().filter(p => !p.id || p.id <= 0)
          : [];
        const insReq$ = queuedPolicies.length
          ? forkJoin(queuedPolicies.map(p => this.adminSvc.createCustomerInsurance(savedCust.id, {
            insuranceId: p.insuranceId,
            subscriberId: p.subscriberId,
            groupId: p.groupId ?? "",
            coverageStartDate: p.coverageStartDate ?? null,
            coverageEndDate: p.coverageEndDate ?? null,
            copay: p.copay ?? 0,
            active: p.active ?? true,
          })))
          : of(null);

        forkJoin([picReq$, insReq$]).subscribe({
          next: () => {
            this.saving.set(false);
            this.closeModal();
            this.snack.open(`${this.customerSingularLabel()} saved.`, "×", { duration: 3000 });
            this.doSearch();
          },
          error: e => {
            this.saving.set(false);
            this.error.set(`${this.customerSingularLabel()} saved, but failed to save photo or insurance details: ` + (e.error?.message ?? ""));
          }
        });
      },
      error: e => {
        this.saving.set(false);
        this.error.set(e.error?.message ?? "An error occurred.");
      }
    });
  }
}