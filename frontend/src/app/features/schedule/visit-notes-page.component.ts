import { Component, HostListener, Inject, OnInit, signal, computed } from "@angular/core";
import { CommonModule } from "@angular/common";
import { FormsModule } from "@angular/forms";
import { ActivatedRoute, CanDeactivateFn, Router } from "@angular/router";
import { HttpClient } from "@angular/common/http";
import { MAT_DIALOG_DATA, MatDialog, MatDialogModule, MatDialogRef } from "@angular/material/dialog";
import { MatSnackBar, MatSnackBarModule } from "@angular/material/snack-bar";
import { Observable, forkJoin, of, throwError } from "rxjs";
import { catchError, map, switchMap } from "rxjs/operators";
import { AppointmentService } from "../../core/services/appointment.service";
import { Appointment } from "../../shared/models/appointment.model";
import { ChargeCode, Customer } from "../../shared/models/admin.model";
import { ChargeCodePickerDialogComponent } from "../../shared/components/charge-code-picker-dialog.component";
import { environment } from "../../../environments/environment";

interface VisitNoteForm {
  chiefComplaint: string;
  history: string;
  reasonForVisit: string;
  objective: string;
  heightIn: number | null;
  weightLb: number | null;
  temperatureF: number | null;
  bloodPressure: string;
  so2: string;
  allergiesReaction: string;
  assessment: string;
  treatment: string;
  additionalNotes: string;
  followup: string;
  therapistInitials: string;
}

interface ChargeRow {
  id?: number;
  source: "VISIT_TYPE" | "ADDITIONAL";
  description: string;
  code: string;
  qty: number;
  unitPrice: number;
}

interface PatientAllergyEntry {
  text: string;
  source: string;
}

interface LastVisitSummary {
  appointmentId: number;
  visitDate: string;
  visitTypeName?: string;
  staffName?: string;
  chiefComplaint: string;
  assessment: string;
  treatmentPlan: string;
  combinedSummary: string;
}

interface PatientClinicalSummary {
  customerId: number;
  allergies: PatientAllergyEntry[];
  latestVisitAllergies?: string;
  lastVisitSummary: LastVisitSummary | null;
}

export type UnsavedNotesChoice = "save" | "discard" | "cancel";
export type ChiefComplaintLimitChoice = "trim" | "move_to_history" | "cancel";

export const CHIEF_COMPLAINT_MAX_CHARS = 300;
export const THERAPIST_INITIALS_MAX_CHARS = 10;

export interface ChiefComplaintLimitDialogData {
  projectedLength: number;
  overflowCount: number;
  maxLength: number;
}

@Component({
  selector: "app-chief-complaint-limit-dialog",
  standalone: true,
  imports: [CommonModule, MatDialogModule],
  template: `
    <div style="padding:20px 22px;max-width:480px;">
      <h3 style="margin:0 0 8px;font-family:var(--font-display);font-size:20px;color:#9a1f17;">
        Chief Complaint Limit Exceeded
      </h3>
      <p style="margin:0 0 10px;font-size:13.5px;color:var(--ink-mid);line-height:1.5;">
        Pasting this text brings <strong>Chief Complaint</strong> to
        <strong>{{ data.projectedLength }}</strong> characters, which exceeds the
        <strong>{{ data.maxLength }}</strong>-character limit by
        <strong>{{ data.overflowCount }}</strong> characters.
      </p>
      <p style="margin:0 0 18px;font-size:12.5px;color:var(--ink-light);line-height:1.45;">
        To protect clinical data integrity, pasted text is never silently truncated. Choose how to proceed:
      </p>
      <div style="display:flex;justify-content:flex-end;gap:8px;flex-wrap:wrap;">
        <button type="button" class="btn btn-ghost btn-sm" (click)="dialogRef.close('cancel')">
          Cancel Paste
        </button>
        <button type="button" class="btn btn-outline btn-sm" (click)="dialogRef.close('trim')">
          Keep First {{ data.maxLength }} Chars
        </button>
        <button type="button" class="btn btn-primary btn-sm" (click)="dialogRef.close('move_to_history')">
          Keep {{ data.maxLength }} &amp; Move Overflow to History
        </button>
      </div>
    </div>
  `
})
export class ChiefComplaintLimitDialogComponent {
  constructor(
    public dialogRef: MatDialogRef<ChiefComplaintLimitDialogComponent, ChiefComplaintLimitChoice>,
    @Inject(MAT_DIALOG_DATA) public data: ChiefComplaintLimitDialogData
  ) {}
}

@Component({
  selector: "app-unsaved-notes-dialog",
  standalone: true,
  imports: [CommonModule, MatDialogModule],
  template: `
    <div style="padding:20px 22px;max-width:440px;">
      <h3 style="margin:0 0 8px;font-family:var(--font-display);font-size:20px;color:var(--jade);">
        Unsaved Visit Notes
      </h3>
      <p style="margin:0 0 18px;font-size:13.5px;color:var(--ink-mid);line-height:1.5;">
        You have unsaved data in the visit notes. Would you like to save your changes before leaving?
      </p>
      <div style="display:flex;justify-content:flex-end;gap:8px;flex-wrap:wrap;">
        <button type="button" class="btn btn-ghost btn-sm" (click)="dialogRef.close('cancel')">
          Cancel
        </button>
        <button type="button" class="btn btn-outline btn-sm" (click)="dialogRef.close('discard')">
          Don't Save
        </button>
        <button type="button" class="btn btn-primary btn-sm" (click)="dialogRef.close('save')">
          Save
        </button>
      </div>
    </div>
  `
})
export class UnsavedNotesDialogComponent {
  constructor(public dialogRef: MatDialogRef<UnsavedNotesDialogComponent, UnsavedNotesChoice>) {}
}

export const unsavedVisitNotesGuard: CanDeactivateFn<VisitNotesPageComponent> = (component) => {
  return component.confirmLeaveIfDirty();
};

@Component({
  selector: "app-visit-notes-page",
  standalone: true,
  imports: [CommonModule, FormsModule, MatDialogModule, MatSnackBarModule],
  template: `
    <div class="vn-page">
      <!-- ── Compact One-Line Top Header ── -->
      <header class="vn-header">
        @if (appointment(); as a) {
          <div class="vn-hdr-one-line">
            <div class="vn-hdr-left">
              <div class="vn-avatar" [attr.aria-label]="patientDisplayName()">
                @if (patientPicture()) {
                  <img [src]="patientPicture()" alt="Patient photo" />
                } @else {
                  <span>{{ avatarInitials() }}</span>
                }
              </div>

              <!-- Row 1: Patient Name, DOB, Gender + concise visit context on one line -->
              <span class="vn-patient-name">{{ patientDisplayName() }}</span>
              <span class="vn-pill">DOB: <strong>{{ patient()?.dob ? (patient()!.dob | date:"mediumDate") : "—" }}</strong></span>
              <span class="vn-pill">Gender: <strong>{{ patient()?.gender || "—" }}</strong></span>
              @if (patient()?.phone) {
                <span class="vn-pill">Phone: <strong>{{ patient()!.phone }}</strong></span>
              }
              @if (a.visitTypeName) { <span class="vn-pill">{{ a.visitTypeName }}</span> }
              @if (a.staffName) { <span class="vn-pill">{{ a.staffName }}</span> }
              @if (a.locationName) { <span class="vn-pill">{{ a.locationName }}</span> }
            </div>

            <!-- Right top corner: Visit Date dropdown -->
            <div class="vn-hdr-right">
              <label class="vn-date-label" for="visitDateSelect">Visit Date</label>
              <select id="visitDateSelect"
                      class="form-control form-control-sm vn-date-select"
                      [value]="activeAppointmentId()"
                      (change)="onVisitDateSelect($event)">
                @for (v of visitDateOptions(); track v.id) {
                  <option [value]="v.id" [selected]="v.id === activeAppointmentId()">
                    {{ v.apptDate | date:"mediumDate" }} · {{ v.startTime ? v.startTime.slice(0, 5) : "" }}{{ v.id === currentAppointmentId ? " (Current)" : "" }}{{ v.visitTypeName ? " — " + v.visitTypeName : "" }}
                  </option>
                }
              </select>
            </div>
          </div>
        }
      </header>

      <!-- ── Sub-header row ── -->
      <div class="vn-subheader">{{ isRegularNotes() ? "Regular Notes" : "SOAP Notes" }}</div>

      <!-- ── Main Workspace: Left Scrollable Notes + Right Sticky Patient Panel (30%) ── -->
      <div class="vn-workspace" [class.rp-collapsed]="rightPanelCollapsed()">
        <div class="vn-scroll">
          @if (loading()) {
            <div class="vn-state-card">Loading clinical visit notes…</div>
          } @else if (loadError()) {
            <div class="vn-error-banner">
              <div>{{ loadError() }}</div>
              <button type="button" class="btn btn-outline btn-sm" (click)="goBackToSchedule()">Return to Schedule</button>
            </div>
          } @else {
            <div class="vn-content">
              @if (isViewingPastVisit()) {
                <div class="vn-past-banner">
                  <div>
                    <strong>Viewing Past Visit Note</strong>
                    @if (appointment(); as a) {
                      <span> — {{ a.apptDate | date:"mediumDate" }} {{ a.startTime ? a.startTime.slice(0, 5) : "" }}</span>
                    }
                  </div>
                  <button type="button" class="btn btn-outline btn-sm" (click)="switchToVisit(currentAppointmentId)">
                    Back to Current Visit
                  </button>
                </div>
              }

              @if (loadingNoteSwitch()) {
                <div class="vn-state-card">Loading selected visit note…</div>
              } @else {
                <div class="vn-sheet">
                  <ng-template #vitalsTableTpl>
                    <div class="vn-vitals-box">
                      <div class="vn-subsection-head">Vitals</div>
                      <div style="overflow-x:auto;">
                        <table class="vn-tbl vn-vitals-tbl">
                          <thead>
                            <tr>
                              <th>Height (in)</th>
                              <th>Weight (lb)</th>
                              <th>Temperature (F)</th>
                              <th>BP</th>
                              <th>SO2</th>
                              <th>BMI</th>
                            </tr>
                          </thead>
                          <tbody>
                            <tr>
                              <td>
                                <input type="number" step="0.1" min="0"
                                       class="form-control form-control-sm"
                                       [(ngModel)]="notes.heightIn"
                                       placeholder="e.g. 68"/>
                              </td>
                              <td>
                                <input type="number" step="0.1" min="0"
                                       class="form-control form-control-sm"
                                       [(ngModel)]="notes.weightLb"
                                       placeholder="e.g. 160"/>
                              </td>
                              <td>
                                <input type="number" step="0.1" min="0"
                                       class="form-control form-control-sm"
                                       [(ngModel)]="notes.temperatureF"
                                       placeholder="e.g. 98.6"/>
                              </td>
                              <td>
                                <input type="text" maxlength="32"
                                       class="form-control form-control-sm"
                                       [(ngModel)]="notes.bloodPressure"
                                       placeholder="e.g. 120/80"/>
                              </td>
                              <td>
                                <input type="text" maxlength="16"
                                       class="form-control form-control-sm"
                                       [(ngModel)]="notes.so2"
                                       placeholder="e.g. 98%"/>
                              </td>
                              <td class="vn-bmi-cell">
                                <span class="vn-bmi-value">{{ calculatedBmi() ?? "—" }}</span>
                              </td>
                            </tr>
                          </tbody>
                        </table>
                      </div>
                    </div>
                  </ng-template>

                  <ng-template #chargesSectionTpl>
                    <section class="vn-section vn-billing-section">
                      <div class="vn-section-head" style="justify-content:space-between;">
                        <div style="display:flex;align-items:center;gap:8px;">
                          @if (!isRegularNotes()) {
                            <span class="vn-sec-num">5</span>
                          }
                          <h2>Charges</h2>
                          <span class="vn-section-tag">Billing</span>
                        </div>
                        <div style="display:flex;align-items:center;gap:12px;">
                          <span class="vn-charges-total">Total: <strong>{{ chargesTotal() | currency }}</strong></span>
                          <button type="button" class="btn btn-outline btn-sm" (click)="addChargeRow()">
                            + Add Charge
                          </button>
                        </div>
                      </div>

                      <div style="overflow-x:auto;">
                        <table class="vn-tbl">
                          <thead>
                            <tr>
                              <th style="width:95px;">Type</th>
                              <th style="width:115px;">Charge Code</th>
                              <th>Description</th>
                              <th style="width:82px;text-align:right;">Qty</th>
                              <th style="width:100px;text-align:right;">Unit Fee</th>
                              <th style="width:100px;text-align:right;">Total</th>
                              <th style="width:38px;"></th>
                            </tr>
                          </thead>
                          <tbody>
                            @for (row of visitTypeCharges(); track $index) {
                              <tr class="vn-base-row">
                                <td><span class="badge badge-info">Appt Type</span></td>
                                <td><code>{{ row.code || "—" }}</code></td>
                                <td><strong>{{ row.description }}</strong></td>
                                <td style="text-align:right;">{{ row.qty }}</td>
                                <td style="text-align:right;">{{ row.unitPrice | currency }}</td>
                                <td style="text-align:right;font-weight:700;">{{ (row.qty * row.unitPrice) | currency }}</td>
                                <td></td>
                              </tr>
                            }
                            @for (row of additionalCharges; track $index; let i = $index) {
                              <tr>
                                <td><span class="badge badge-neutral">Additional</span></td>
                                <td>
                                  <input class="form-control form-control-sm" [value]="row.code || '—'" readonly
                                         title="Charge code from Charge Master"
                                         style="background:var(--stone);color:var(--ink-mid);cursor:default;"/>
                                </td>
                                <td>
                                  <input class="form-control form-control-sm" [(ngModel)]="row.description"/>
                                </td>
                                <td>
                                  <input type="text" inputmode="decimal" class="form-control form-control-sm"
                                         [(ngModel)]="row.qty" style="text-align:right;"/>
                                </td>
                                <td>
                                  <input type="text" inputmode="decimal" class="form-control form-control-sm"
                                         [(ngModel)]="row.unitPrice" style="text-align:right;"/>
                                </td>
                                <td style="text-align:right;font-weight:700;">
                                  {{ ((+row.qty || 0) * (+row.unitPrice || 0)) | currency }}
                                </td>
                                <td style="text-align:center;">
                                  <button type="button" class="btn btn-ghost btn-sm btn-icon"
                                          (click)="additionalCharges.splice(i, 1)"
                                          title="Remove charge" style="color:var(--danger);">✕</button>
                                </td>
                              </tr>
                            }
                            @if (!visitTypeCharges().length && !additionalCharges.length) {
                              <tr>
                                <td colspan="7" style="text-align:center;padding:10px;color:var(--ink-light);">
                                  No charges recorded for this visit yet. Click <strong>+ Add Charge</strong> to add from Charge Master.
                                </td>
                              </tr>
                            }
                          </tbody>
                        </table>
                      </div>
                    </section>
                  </ng-template>

                  @if (isRegularNotes()) {
                    <!-- Regular Notes: Reason for Visit -->
                    <section class="vn-section">
                      <div class="vn-stack">
                        <div class="form-group">
                          <label class="form-label">Reason for Visit</label>
                          <textarea class="form-control vn-ta vn-expand" rows="2"
                                    [(ngModel)]="notes.reasonForVisit"
                                    (input)="autoResize($event)"
                                    placeholder="Reason for today's visit…"></textarea>
                        </div>
                      </div>
                    </section>

                    <!-- Regular Notes: Allergies -->
                    <section class="vn-section">
                      <div class="vn-stack">
                        <div class="form-group">
                          <label class="form-label">Allergies</label>
                          <textarea class="form-control vn-ta vn-expand" rows="2"
                                    [(ngModel)]="notes.allergiesReaction"
                                    (input)="autoResize($event)"
                                    placeholder="Known allergies, sensitivities, or reactions observed…"></textarea>
                        </div>
                      </div>
                    </section>

                    <!-- Regular Notes: Vitals -->
                    <section class="vn-section">
                      <ng-container [ngTemplateOutlet]="vitalsTableTpl"></ng-container>
                    </section>

                    <!-- Regular Notes: Treatment -->
                    <section class="vn-section">
                      <div class="vn-stack">
                        <div class="form-group">
                          <label class="form-label">Treatment</label>
                          <textarea class="form-control vn-ta vn-expand" rows="3"
                                    [(ngModel)]="notes.treatment"
                                    (input)="autoResize($event)"
                                    placeholder="Procedures, therapies, modalities, or interventions performed…"></textarea>
                        </div>
                      </div>
                    </section>

                    <!-- Regular Notes: Charges -->
                    <ng-container [ngTemplateOutlet]="chargesSectionTpl"></ng-container>
                  } @else {
                    <!-- Section 1: Chief Complaint & History -->
                    <section class="vn-section">
                      <div class="vn-stack">
                        <div class="form-group">
                          <div class="vn-label-row">
                            <label class="form-label">Chief Complaint</label>
                            <span class="vn-char-count"
                                  [class.vn-count-warn]="chiefComplaintLength() >= 270"
                                  [class.vn-count-max]="chiefComplaintLength() >= chiefComplaintMaxChars">
                              {{ chiefComplaintLength() }} / {{ chiefComplaintMaxChars }}
                            </span>
                          </div>
                          <textarea class="form-control vn-ta vn-expand" rows="1" [attr.maxlength]="chiefComplaintMaxChars"
                                    [(ngModel)]="notes.chiefComplaint"
                                    (paste)="onChiefComplaintPaste($event)"
                                    (input)="autoResize($event)"
                                    placeholder="Primary reason for today's visit…"></textarea>
                        </div>
                        <div class="form-group">
                          <label class="form-label">History</label>
                          <textarea class="form-control vn-ta vn-expand" rows="2"
                                    [(ngModel)]="notes.history"
                                    (input)="autoResize($event)"
                                    placeholder="History of present illness, symptom onset, duration, background…"></textarea>
                        </div>
                      </div>
                    </section>

                    <!-- Section 2: Observation, Vitals & Allergies -->
                    <section class="vn-section">
                      <div class="vn-stack">
                        <div class="form-group">
                          <label class="form-label">Observation Notes</label>
                          <textarea class="form-control vn-ta vn-expand" rows="2"
                                    [(ngModel)]="notes.objective"
                                    (input)="autoResize($event)"
                                    placeholder="Clinical observations, physical exam findings, vitals…"></textarea>
                        </div>

                        <ng-container [ngTemplateOutlet]="vitalsTableTpl"></ng-container>

                        <div class="form-group">
                          <label class="form-label">Allergies/Reaction</label>
                          <textarea class="form-control vn-ta vn-expand" rows="2"
                                    [(ngModel)]="notes.allergiesReaction"
                                    (input)="autoResize($event)"
                                    placeholder="Known allergies, sensitivities, or reactions observed…"></textarea>
                        </div>
                      </div>
                    </section>

                    <!-- Section 3: Diagnoses & Assessment Notes -->
                    <section class="vn-section">
                      <div class="vn-section-head">
                        <h2>Assessment</h2>
                      </div>
                      <div class="vn-diagnosis-box">
                        <label class="form-label">Structured ICD-10 Diagnoses</label>
                        <div class="vn-diagnosis-table-wrap">
                          <table class="table table-sm vn-diagnosis-table">
                            <thead>
                              <tr>
                                <th style="width:120px;">ICD-10 Code</th>
                                <th>Diagnosis</th>
                                <th style="width:76px;text-align:center;">Chronic</th>
                                <th style="width:46px;text-align:center;" aria-label="Actions"></th>
                              </tr>
                            </thead>
                            <tbody>
                              <tr class="vn-diagnosis-search-row">
                                <td colspan="4" class="vn-diagnosis-search-cell">
                                  <input class="form-control form-control-sm" [ngModel]="diagnosisQuery"
                                         (ngModelChange)="searchDiagnoses($event)"
                                         placeholder="Search diagnosis, abbreviation (e.g. HTN), or ICD-10 code…" />
                                  @if (diagnosisSearchLoading) { <div class="vn-diagnosis-hint">Searching codes…</div> }
                                  @if (diagnosisResults.length) {
                                    <div class="vn-diagnosis-results">
                                      @for (d of diagnosisResults; track d.code) {
                                        <button type="button" class="vn-diagnosis-result" (click)="addDiagnosis(d)">
                                          <div class="vn-diagnosis-result-top">
                                            <strong>{{ d.displayCode || d.code }}</strong>
                                            <span>{{ d.shortDescription }}</span>
                                            @if (d.chronic) {
                                              <span class="vn-chronic-badge" title="Chronic condition">✓ Chronic</span>
                                            }
                                          </div>
                                          <small>{{ d.longDescription }} · {{ d.chapterName }}</small>
                                          @if (d.requiresContextReview) { <em>Review specificity</em> }
                                        </button>
                                      }
                                    </div>
                                  }
                                  @if (diagnosisQuery.trim().length >= 2 && !diagnosisSearchLoading && !diagnosisResults.length) {
                                    <div class="vn-diagnosis-hint">No ICD-10 code matched.</div>
                                  }
                                </td>
                              </tr>
                              @for (d of selectedDiagnoses; track d.code) {
                                <tr>
                                  <td><strong>{{ d.displayCode || d.code }}</strong></td>
                                  <td>{{ d.shortDescription }}</td>
                                  <td class="vn-chronic-cell">
                                    @if (d.chronic) {
                                      <span class="vn-chronic-tick" title="Chronic diagnosis" aria-label="Chronic">✓</span>
                                    }
                                  </td>
                                  <td class="vn-diagnosis-action-cell">
                                    <button type="button"
                                            class="vn-remove-diagnosis-icon"
                                            title="Remove diagnosis"
                                            aria-label="Remove diagnosis"
                                            (click)="removeDiagnosis(d.code)">
                                      <svg viewBox="0 0 24 24" width="15" height="15" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                                        <polyline points="3 6 5 6 21 6"></polyline>
                                        <path d="M19 6l-1 14a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2L5 6"></path>
                                        <path d="M10 11v6"></path>
                                        <path d="M14 11v6"></path>
                                        <path d="M9 6V4a1 1 0 0 1 1-1h4a1 1 0 0 1 1 1v2"></path>
                                      </svg>
                                    </button>
                                  </td>
                                </tr>
                              }
                              @if (!selectedDiagnoses.length) {
                                <tr><td colspan="4" class="vn-empty-diagnosis">No structured diagnoses added.</td></tr>
                              }
                            </tbody>
                          </table>
                        </div>
                      </div>
                      <div class="form-group vn-assessment-text">
                        <label class="form-label">Assessment – Additional Clinical Notes</label>
                        <textarea class="form-control vn-ta vn-expand" rows="3"
                                  [(ngModel)]="notes.assessment"
                                  (input)="autoResize($event)"
                                  placeholder="Enter the provider's free-text assessment, clinical reasoning, and relevant findings…"></textarea>
                      </div>
                    </section>

                    <!-- Section 4: Treatment Plan -->
                    <section class="vn-section">
                      <div class="vn-section-head">
                        <h2>Treatment Plan</h2>
                      </div>
                      <div class="vn-stack">
                        <div class="form-group">
                          <label class="form-label">Treatment Provided</label>
                          <textarea class="form-control vn-ta vn-expand" rows="2"
                                    [(ngModel)]="notes.treatment"
                                    (input)="autoResize($event)"
                                    placeholder="Procedures, therapies, modalities, or interventions performed…"></textarea>
                        </div>
                        <div class="form-group">
                          <label class="form-label">Additional Notes</label>
                          <textarea class="form-control vn-ta vn-expand" rows="2"
                                    [(ngModel)]="notes.additionalNotes"
                                    (input)="autoResize($event)"
                                    placeholder="Products used, patient instructions, precautions, care plan…"></textarea>
                        </div>
                        <div class="vn-plan-row">
                          <div class="form-group" style="flex:1;">
                            <label class="form-label">Followup</label>
                            <textarea class="form-control vn-ta vn-expand" rows="1"
                                      [(ngModel)]="notes.followup"
                                      (input)="autoResize($event)"
                                      placeholder="Recommended next visit, home care exercises, follow-up interval…"></textarea>
                          </div>
                          <div class="form-group" style="width:130px;">
                            <label class="form-label">Initials</label>
                            <textarea class="form-control vn-ta vn-expand" rows="1" maxlength="10"
                                      [(ngModel)]="notes.therapistInitials"
                                      (input)="autoResize($event)"
                                      placeholder="e.g. MJ" style="text-transform:uppercase;"></textarea>
                          </div>
                        </div>
                      </div>
                    </section>

                    <!-- Section 5: Charges (Billing) -->
                    <ng-container [ngTemplateOutlet]="chargesSectionTpl"></ng-container>
                  }
                </div>

              }
            </div>
          }
        </div>

        <!-- ── Sticky Right Panel (30% width): Patient-specific latest allergies + last visit summary ── -->
        @if (!loading() && !loadError()) {
          <aside class="vn-right-panel" [class.collapsed]="rightPanelCollapsed()">
            <button type="button"
                    class="vn-right-notch"
                    (click)="toggleRightPanel()"
                    [attr.aria-expanded]="!rightPanelCollapsed()"
                    [attr.aria-label]="rightPanelCollapsed() ? 'Show right panel' : 'Hide right panel'"
                    [title]="rightPanelCollapsed() ? 'Show right panel' : 'Hide right panel'">
              <span>{{ rightPanelCollapsed() ? "‹" : "›" }}</span>
            </button>

            @if (!rightPanelCollapsed()) {
              <div class="vn-rp-card">
                <div class="vn-rp-badge">Patient Overview</div>

                <!-- Section 1: Latest Documented Allergies -->
                <section class="vn-rp-section">
                  <div class="vn-rp-head">
                    <span class="vn-rp-icon">⚠</span>
                    <h3>1. Allergies</h3>
                  </div>
                  @if (patientSummary()?.allergies?.length) {
                    <div class="vn-allergy-list">
                      @for (item of patientSummary()!.allergies; track $index) {
                        <div class="vn-allergy-item">
                          <div class="vn-allergy-text">{{ item.text }}</div>
                          <div class="vn-allergy-src">{{ item.source }}</div>
                        </div>
                      }
                    </div>
                  } @else {
                    <div class="vn-rp-empty">No allergies recorded for this patient.</div>
                  }
                </section>

                <!-- Section 2: Summary from Last Visit -->
                <section class="vn-rp-section">
                  <div class="vn-rp-head">
                    <span class="vn-rp-icon">📋</span>
                    <h3>2. Summary from Last Visit</h3>
                  </div>
                  @if (patientSummary()?.lastVisitSummary; as last) {
                    <div class="vn-last-meta">
                      <span>{{ last.visitDate | date:"mediumDate" }}</span>
                      @if (last.visitTypeName) { <span>· {{ last.visitTypeName }}</span> }
                      @if (last.staffName) { <span>· {{ last.staffName }}</span> }
                    </div>
                    <div class="vn-last-summary-box">
                      @if (last.chiefComplaint) {
                        <div class="vn-sum-row">
                          <span class="vn-sum-lbl">Patient Complaint:</span>
                          <span>{{ last.chiefComplaint }}</span>
                        </div>
                      }
                      @if (last.assessment) {
                        <div class="vn-sum-row">
                          <span class="vn-sum-lbl">Assessment:</span>
                          <span>{{ last.assessment }}</span>
                        </div>
                      }
                      @if (last.treatmentPlan) {
                        <div class="vn-sum-row">
                          <span class="vn-sum-lbl">Treatment Plan:</span>
                          <span style="white-space:pre-line;">{{ last.treatmentPlan }}</span>
                        </div>
                      }
                    </div>
                  } @else {
                    <div class="vn-rp-empty">No previous visit summary recorded yet.</div>
                  }
                </section>
              </div>
            }
          </aside>
        }
      </div>

      <!-- ── Fixed Footer: Always visible without scrolling ── -->
      @if (!loading() && !loadError()) {
        @if (saveError()) {
          <div class="vn-save-error-banner" role="alert">
            <span><strong>Save Error:</strong> {{ saveError() }}</span>
            <button type="button" class="vn-err-dismiss" (click)="saveError.set('')" aria-label="Dismiss error">×</button>
          </div>
        }
        <footer class="vn-fixed-footer">
          <div class="vn-footer-left"></div>
          <div class="vn-footer-actions">
            <button type="button" class="btn btn-ghost btn-sm" (click)="goBackToSchedule()" [disabled]="saving()">
              Cancel
            </button>
            <button type="button" class="btn btn-outline btn-sm" (click)="save(false)" [disabled]="saving() || loadingNoteSwitch()">
              {{ saving() ? "Saving…" : "Save Notes" }}
            </button>
            <button type="button" class="btn btn-primary btn-sm" (click)="save(true)" [disabled]="saving() || loadingNoteSwitch()" title="Save and return to schedule">
              {{ saving() ? "Saving…" : "Save" }}
            </button>
          </div>
        </footer>
      }
    </div>
  `,
  styles: [`
    .vn-page { height:100%; display:flex; flex-direction:column; gap:6px; overflow:hidden; }
    .vn-header {
      flex-shrink:0;
      background:var(--white);
      border:1px solid var(--stone-mid);
      border-radius:var(--radius);
      padding:6px 12px;
      box-shadow:var(--shadow-sm);
    }
    .vn-subheader {
      flex-shrink:0;
      background:var(--jade-mist);
      border:1px solid var(--stone-mid);
      border-radius:var(--radius);
      padding:4px 12px;
      font-size:13.5px;
      font-weight:800;
      color:#0f2e24;
      letter-spacing:.02em;
    }
    .vn-hdr-one-line {
      display:flex;
      align-items:center;
      justify-content:space-between;
      gap:12px;
      min-height:36px;
    }
    .vn-hdr-left {
      display:flex;
      align-items:center;
      gap:8px;
      min-width:0;
      flex:1;
      overflow-x:auto;
      scrollbar-width:none;
    }
    .vn-hdr-left::-webkit-scrollbar { display:none; }
    .vn-avatar {
      width:34px;
      height:34px;
      border-radius:50%;
      background:var(--jade);
      color:#fff;
      display:flex;
      align-items:center;
      justify-content:center;
      font-family:var(--font-display);
      font-size:14px;
      font-weight:700;
      overflow:hidden;
      flex-shrink:0;
      border:1.5px solid var(--jade-mist);
    }
    .vn-avatar img { width:100%; height:100%; object-fit:cover; }
    .vn-patient-name {
      font-family:var(--font-display);
      font-size:17px;
      font-weight:700;
      color:var(--jade);
      line-height:1.1;
      white-space:nowrap;
      margin-right:2px;
    }
    .vn-pill {
      background:var(--stone);
      border:1px solid var(--stone-mid);
      color:var(--ink-mid);
      padding:1px 7px;
      border-radius:999px;
      font-size:11.5px;
      white-space:nowrap;
    }
    .vn-hdr-right {
      display:flex;
      align-items:center;
      gap:8px;
      flex-shrink:0;
    }
    .vn-date-label {
      font-size:11px;
      font-weight:700;
      text-transform:uppercase;
      letter-spacing:.05em;
      color:var(--ink-light);
      white-space:nowrap;
      margin:0;
    }
    .vn-date-select {
      min-width:220px;
      max-width:300px;
      font-weight:600;
      color:var(--jade);
      height:30px;
      padding:2px 8px;
      font-size:12px;
    }

    .vn-workspace {
      flex:1;
      min-height:0;
      display:flex;
      gap:12px;
      align-items:stretch;
      overflow:hidden;
      position:relative;
    }
    .vn-workspace.rp-collapsed { gap:0; }
    .vn-scroll {
      flex:1 1 auto;
      min-width:0;
      overflow-y:auto;
      padding-right:4px;
      padding-bottom:8px;
    }
    .vn-workspace.rp-collapsed .vn-scroll { padding-right:18px; }
    .vn-content { width:100%; }

    .vn-right-panel {
      flex:0 0 30%;
      width:30%;
      min-width:260px;
      position:sticky;
      top:0;
      align-self:flex-start;
      max-height:100%;
      overflow:visible;
      transition:width .18s ease, flex-basis .18s ease;
    }
    .vn-right-panel.collapsed {
      flex:0 0 0;
      width:0;
      min-width:0;
      padding:0;
      margin:0;
    }
    .vn-right-notch {
      position:absolute;
      top:36px;
      left:-14px;
      z-index:25;
      width:14px;
      height:48px;
      padding:0;
      display:flex;
      align-items:center;
      justify-content:center;
      background:var(--white);
      border:1px solid var(--stone-mid);
      border-right:none;
      border-radius:8px 0 0 8px;
      color:var(--jade);
      font-size:14px;
      font-weight:700;
      line-height:1;
      cursor:pointer;
      box-shadow:-2px 1px 6px rgba(26,74,58,.12);
      transition:background .15s, color .15s;
    }
    .vn-right-notch:hover {
      background:var(--jade-mist);
      color:var(--jade);
    }
    .vn-rp-card {
      background:var(--white);
      border:1px solid var(--stone-mid);
      border-radius:var(--radius);
      box-shadow:var(--shadow-sm);
      padding:11px 13px;
      display:flex;
      flex-direction:column;
      gap:10px;
      max-height:calc(100vh - 200px);
      overflow-y:auto;
    }
    .vn-rp-badge {
      font-size:10px;
      font-weight:700;
      text-transform:uppercase;
      letter-spacing:.08em;
      color:var(--jade);
      background:var(--jade-mist);
      padding:2px 8px;
      border-radius:999px;
      align-self:flex-start;
    }
    .vn-rp-section {
      border-top:1px solid var(--stone-mid);
      padding-top:9px;
      display:flex;
      flex-direction:column;
      gap:6px;
    }
    .vn-rp-section:first-of-type { border-top:none; padding-top:0; }
    .vn-rp-head { display:flex; align-items:center; gap:6px; }
    .vn-rp-head h3 { margin:0; font-size:13.5px; font-weight:800; color:#0f2e24; }
    .vn-rp-icon { font-size:13px; }
    .vn-allergy-list { display:flex; flex-direction:column; gap:6px; }
    .vn-allergy-item {
      background:#fffbeb;
      border:1px solid #fde68a;
      border-radius:var(--radius);
      padding:6px 8px;
    }
    .vn-allergy-text { font-size:12.5px; color:#78350f; font-weight:600; line-height:1.35; white-space:pre-wrap; }
    .vn-allergy-src { font-size:10.5px; color:#92400e; margin-top:2px; }
    .vn-last-meta { font-size:11px; color:var(--ink-mid); font-weight:600; }
    .vn-last-summary-box {
      background:var(--stone);
      border:1px solid var(--stone-mid);
      border-radius:var(--radius);
      padding:8px 10px;
      display:flex;
      flex-direction:column;
      gap:6px;
      font-size:12px;
      line-height:1.4;
      color:var(--ink);
    }
    .vn-sum-row { display:flex; flex-direction:column; gap:1px; }
    .vn-sum-lbl { font-size:10.5px; font-weight:700; text-transform:uppercase; letter-spacing:.04em; color:#0f2e24; }
    .vn-rp-empty { font-size:12px; color:var(--ink-light); font-style:italic; }

    .vn-past-banner {
      display:flex;
      align-items:center;
      justify-content:space-between;
      gap:8px;
      flex-wrap:wrap;
      padding:6px 12px;
      margin-bottom:6px;
      border-radius:var(--radius);
      background:#fef3c7;
      border:1px solid #fde68a;
      color:#92400e;
      font-size:12.5px;
    }

    .vn-sheet { background:var(--white); border:1px solid var(--stone-mid); border-radius:var(--radius); overflow:hidden; box-shadow:var(--shadow-sm); }
    .vn-section { padding:8px 13px; border-top:1px solid var(--stone-mid); }
    .vn-section:first-child { border-top:none; }
    .vn-billing-section { border-left:4px solid var(--jade); }
    .vn-section-head { display:flex; align-items:center; gap:7px; margin-bottom:5px; }
    .vn-section-head h2 { margin:0; font-size:18px; font-weight:800; color:#0f2e24; line-height:1.15; }
    .vn-sec-num { width:22px; height:22px; border-radius:50%; background:var(--jade-mist); color:#0f2e24; font-size:11.5px; font-weight:800; display:inline-flex; align-items:center; justify-content:center; }
    .vn-section-tag { font-size:10px; font-weight:700; text-transform:uppercase; letter-spacing:.06em; color:var(--ink-mid); background:var(--stone); border:1px solid var(--stone-mid); padding:1px 6px; border-radius:999px; }
    .vn-stack { display:flex; flex-direction:column; gap:6px; }
    .vn-section .form-group { margin-bottom:0; }
    .vn-section .form-label { font-size:12px; font-weight:700; color:#111827; margin-bottom:3px; }
    .vn-label-row { display:flex; align-items:center; justify-content:space-between; gap:8px; }
    .vn-char-count { font-size:11px; color:var(--ink-light); font-weight:600; }
    .vn-char-count.vn-count-warn { color:#b45309; }
    .vn-char-count.vn-count-max { color:#9a1f17; }
    .vn-save-error-banner {
      flex-shrink:0;
      background:#fde8e6;
      border:1px solid #f5c6c3;
      border-left:4px solid #c0392b;
      color:#9a1f17;
      border-radius:var(--radius);
      padding:8px 12px;
      font-size:12.5px;
      display:flex;
      align-items:center;
      justify-content:space-between;
      gap:10px;
    }
    .vn-err-dismiss {
      border:0;
      background:transparent;
      color:#9a1f17;
      font-size:16px;
      font-weight:700;
      cursor:pointer;
      line-height:1;
      padding:0 4px;
    }
    .vn-ta { padding:5px 8px; font-size:12.5px; line-height:1.35; min-height:32px; }
    .vn-expand {
      width:100%;
      overflow-y:hidden;
      resize:vertical;
      white-space:pre-wrap;
      overflow-wrap:break-word;
      word-break:break-word;
      box-sizing:border-box;
      field-sizing:content;
    }
    .vn-plan-row { display:flex; gap:10px; align-items:flex-end; flex-wrap:wrap; }
    .vn-vitals-box {
      border:1px solid var(--stone-mid);
      border-radius:var(--radius);
      background:var(--white);
      overflow:hidden;
    }
    .vn-subsection-head {
      padding:5px 10px;
      background:var(--jade-mist);
      color:#0f2e24;
      font-size:12.5px;
      font-weight:800;
      letter-spacing:.03em;
      border-bottom:1px solid var(--stone-mid);
    }
    .vn-vitals-tbl th { font-size:11.5px; font-weight:700; color:#111827; white-space:nowrap; }
    .vn-vitals-tbl td { padding:5px 6px; min-width:90px; }
    .vn-bmi-cell {
      background:var(--stone);
      text-align:center;
      vertical-align:middle;
      min-width:78px;
    }
    .vn-bmi-value {
      font-size:13px;
      font-weight:700;
      color:#0f2e24;
    }
    .vn-tbl { width:100%; border-collapse:collapse; font-size:12.5px; }
    .vn-tbl th { padding:4px 8px; text-align:left; background:var(--stone); border-bottom:1px solid var(--stone-mid); font-size:11.5px; font-weight:700; color:#111827; }
    .vn-tbl td { padding:4px 8px; border-bottom:1px solid var(--stone); vertical-align:middle; }
    .vn-tbl code { font-size:11px; background:var(--stone); padding:1px 5px; border-radius:4px; }
    .vn-base-row { background:#f8fbfa; }
    .vn-charges-total { font-size:13px; color:var(--jade); }
    .vn-fixed-footer {
      flex-shrink:0;
      background:var(--white);
      border:1px solid var(--stone-mid);
      border-radius:var(--radius);
      padding:4px 12px;
      box-shadow:0 -2px 10px rgba(26,74,58,.08);
      display:flex;
      align-items:center;
      justify-content:space-between;
      gap:10px;
      position:sticky;
      bottom:0;
      z-index:20;
    }
    .vn-footer-left { flex:1; min-width:0; }
    .vn-footer-err { color:#9a1f17; font-size:12.5px; font-weight:600; }
    .vn-footer-actions { display:flex; align-items:center; gap:8px; flex-shrink:0; }
    .vn-footer-actions .btn-sm { padding:3px 10px; font-size:12px; line-height:1.25; }
    .vn-state-card { background:var(--white); border:1px solid var(--stone-mid); border-radius:var(--radius); padding:28px; text-align:center; color:var(--ink-light); }
    .vn-error-banner { padding:8px 12px; border-radius:var(--radius); background:#fde8e6; border:1px solid #f5c6c3; color:#9a1f17; font-size:12.5px; display:flex; align-items:center; justify-content:space-between; gap:10px; }
    .form-control-sm { padding:4px 8px; font-size:12px; height:29px; }
    @media (max-width:960px) {
      .vn-page { height:auto; overflow:visible; }
      .vn-hdr-one-line { flex-wrap:wrap; }
      .vn-workspace { flex-direction:column; overflow:visible; }
      .vn-scroll { overflow:visible; }
      .vn-workspace.rp-collapsed .vn-scroll { padding-right:4px; }
      .vn-right-panel { width:100%; min-width:0; position:static; max-height:none; }
      .vn-right-panel.collapsed { width:100%; }
      .vn-right-notch {
        position:static;
        width:100%;
        height:24px;
        border-radius:var(--radius);
        border:1px solid var(--stone-mid);
        margin-bottom:4px;
        box-shadow:none;
      }
      .vn-rp-card { max-height:none; }
    }
    @media (max-width:720px) {
      .vn-plan-row { flex-direction:column; align-items:stretch; }
      .vn-hdr-right { width:100%; justify-content:space-between; }
      .vn-date-select { max-width:none; flex:1; }
    }
    .vn-diagnosis-box { margin-top:4px; padding:10px; border:1px solid var(--line, #dce5e2); border-radius:10px; background:var(--surface, #fff); }
    .vn-diagnosis-search-row { background:#fbfdfc; }
    .vn-diagnosis-search-cell { padding:6px 8px !important; }
    .vn-diagnosis-results { display:flex; flex-direction:column; margin-top:6px; border:1px solid var(--line, #dce5e2); border-radius:8px; overflow:hidden; }
    .vn-diagnosis-result { display:flex; flex-direction:column; align-items:flex-start; gap:2px; padding:9px 11px; text-align:left; border:0; border-bottom:1px solid var(--line, #e5ece9); background:transparent; color:var(--ink, #233); cursor:pointer; }
    .vn-diagnosis-result:hover { background:rgba(20,150,130,.07); }
    .vn-diagnosis-result-top { display:flex; align-items:center; gap:8px; flex-wrap:wrap; }
    .vn-chronic-badge { font-size:10.5px; font-weight:700; color:#166534; background:#dcfce7; padding:1px 6px; border-radius:999px; }
    .vn-diagnosis-result small,.vn-diagnosis-hint { color:var(--ink-light, #71817c); font-size:11px; }
    .vn-diagnosis-result em { color:#9a6700; font-size:11px; font-style:normal; }
    .vn-diagnosis-hint { margin-top:6px; }
    .vn-diagnosis-table-wrap { margin-top:6px; overflow-x:auto; border:1px solid var(--stone-mid); border-radius:8px; }
    .vn-diagnosis-table { width:100%; margin:0; font-size:12px; }
    .vn-diagnosis-table th { color:#111827; font-weight:700; background:rgba(20,150,130,.08); white-space:nowrap; }
    .vn-diagnosis-table td,.vn-diagnosis-table th { padding:7px 9px; vertical-align:middle; }
    .vn-chronic-cell { text-align:center; }
    .vn-chronic-tick { display:inline-flex; align-items:center; justify-content:center; width:18px; height:18px; border-radius:50%; background:#dcfce7; color:#166534; font-size:12px; font-weight:800; line-height:1; }
    .vn-diagnosis-action-cell { text-align:center; white-space:nowrap; }
    .vn-remove-diagnosis-icon { border:0; background:transparent; color:#b91c1c; padding:4px; border-radius:4px; cursor:pointer; display:inline-flex; align-items:center; justify-content:center; }
    .vn-remove-diagnosis-icon:hover { background:#fee2e2; color:#991b1b; }
    .vn-empty-diagnosis { text-align:center; color:var(--ink-light); }
    .vn-assessment-text { margin-top:12px; }
  `]
})
export class VisitNotesPageComponent implements OnInit {
  appointment = signal<Appointment | null>(null);
  patient = signal<Customer | null>(null);
  patientPicture = signal<string | null>(null);
  customerVisits = signal<Appointment[]>([]);
  patientSummary = signal<PatientClinicalSummary | null>(null);

  loading = signal(true);
  loadingNoteSwitch = signal(false);
  saving = signal(false);
  loadError = signal("");
  saveError = signal("");
  visitNoteType = signal("SOAP");
  isRegularNotes = computed(() => {
    const t = this.visitNoteType().trim().toUpperCase();
    return t === "REGULAR" || t === "REGULAR_NOTES";
  });
  rightPanelCollapsed = signal(false);
  readonly chiefComplaintMaxChars = CHIEF_COMPLAINT_MAX_CHARS;

  currentAppointmentId = 0;
  activeAppointmentId = signal(0);
  customerId = 0;
  private openedApptDate = "";
  private openedStartTime = "";
  private savedSnapshot = "";

  notes: VisitNoteForm = this.emptyNoteForm();
  diagnosisQuery = "";
  diagnosisResults: any[] = [];
  selectedDiagnoses: any[] = [];
  diagnosisSearchLoading = false;
  private diagnosisSearchTimer: ReturnType<typeof setTimeout> | null = null;

  visitTypeCharges = signal<ChargeRow[]>([]);
  additionalCharges: ChargeRow[] = [];

  visitDateOptions = computed(() => {
    const visits = this.customerVisits();
    if (!visits.length) {
      const current = this.appointment();
      return current ? [current] : [];
    }
    return visits.filter(v => {
      if (v.id === this.currentAppointmentId) return true;
      if (!this.openedApptDate || !v.apptDate) return true;
      if (v.apptDate < this.openedApptDate) return true;
      if (v.apptDate === this.openedApptDate && this.openedStartTime && v.startTime) {
        return v.startTime <= this.openedStartTime;
      }
      return false;
    });
  });

  isViewingPastVisit = computed(() =>
    this.activeAppointmentId() > 0 && this.activeAppointmentId() !== this.currentAppointmentId
  );

  chargesTotal = computed(() => {
    const base = this.visitTypeCharges().reduce((s, r) => s + (Number(r.qty) || 0) * (Number(r.unitPrice) || 0), 0);
    const addl = this.additionalCharges.reduce((s, r) => s + (Number(r.qty) || 0) * (Number(r.unitPrice) || 0), 0);
    return Number((base + addl).toFixed(2));
  });

  constructor(
    private route: ActivatedRoute,
    private router: Router,
    private http: HttpClient,
    private apptSvc: AppointmentService,
    private dialog: MatDialog,
    private snack: MatSnackBar
  ) {}

  @HostListener("window:beforeunload", ["$event"])
  onBeforeUnload(event: BeforeUnloadEvent): void {
    if (this.hasUnsavedChanges()) {
      event.preventDefault();
      event.returnValue = "";
    }
  }

  private emptyNoteForm(): VisitNoteForm {
    return {
      chiefComplaint: "",
      history: "",
      reasonForVisit: "",
      objective: "",
      heightIn: null,
      weightLb: null,
      temperatureF: null,
      bloodPressure: "",
      so2: "",
      allergiesReaction: "",
      assessment: "",
      treatment: "",
      additionalNotes: "",
      followup: "",
      therapistInitials: "",
    };
  }

  private normalizeVitalNumber(val: unknown): number | null {
    if (val === null || val === undefined || val === "") return null;
    const num = Number(val);
    return Number.isFinite(num) ? num : NaN;
  }

  calculatedBmi(): string | null {
    const h = this.normalizeVitalNumber(this.notes.heightIn);
    const w = this.normalizeVitalNumber(this.notes.weightLb);
    if (h === null || w === null || !Number.isFinite(h) || !Number.isFinite(w) || h <= 0 || w <= 0) {
      return null;
    }
    const bmi = (703 * w) / (h * h);
    return (Math.round(bmi * 100) / 100).toFixed(2);
  }

  private currentSnapshot(): string {
    const normNotes: VisitNoteForm = {
      chiefComplaint: this.notes.chiefComplaint ?? "",
      history: this.notes.history ?? "",
      reasonForVisit: this.notes.reasonForVisit ?? "",
      objective: this.notes.objective ?? "",
      heightIn: this.normalizeVitalNumber(this.notes.heightIn),
      weightLb: this.normalizeVitalNumber(this.notes.weightLb),
      temperatureF: this.normalizeVitalNumber(this.notes.temperatureF),
      bloodPressure: this.notes.bloodPressure ?? "",
      so2: this.notes.so2 ?? "",
      allergiesReaction: this.notes.allergiesReaction ?? "",
      assessment: this.notes.assessment ?? "",
      treatment: this.notes.treatment ?? "",
      additionalNotes: this.notes.additionalNotes ?? "",
      followup: this.notes.followup ?? "",
      therapistInitials: this.notes.therapistInitials ?? "",
    };
    const normCharges = this.additionalCharges.map(c => ({
      description: c.description ?? "",
      code: c.code ?? "",
      qty: Number(c.qty) || 0,
      unitPrice: Number(c.unitPrice) || 0,
    }));
    const normDiagnoses = this.selectedDiagnoses.map(d => ({ code: d.code, originalText: d.originalText ?? "", matchType: d.matchType ?? "DESCRIPTION" }));
    return JSON.stringify({ notes: normNotes, charges: normCharges, diagnoses: normDiagnoses });
  }

  private markClean(): void {
    this.savedSnapshot = this.currentSnapshot();
  }

  hasUnsavedChanges(): boolean {
    if (this.loading() || !!this.loadError()) return false;
    const hasPopulatedNoteData =
      Object.values(this.notes).some(v =>
        (typeof v === "string" && v.trim().length > 0)
        || (typeof v === "number" && Number.isFinite(v))
      )
      || this.additionalCharges.length > 0;
    const dirty = this.currentSnapshot() !== this.savedSnapshot;
    return dirty && (hasPopulatedNoteData || this.savedSnapshot !== "");
  }

  confirmLeaveIfDirty(): Observable<boolean> | boolean {
    if (!this.hasUnsavedChanges()) return true;
    const ref = this.dialog.open(UnsavedNotesDialogComponent, {
      width: "440px",
      disableClose: true,
    });
    return ref.afterClosed().pipe(
      switchMap((choice: UnsavedNotesChoice | undefined) => {
        if (choice === "save") {
          return this.persistNotesAndCharges().pipe(
            map(() => true),
            catchError(() => of(false))
          );
        }
        return of(choice === "discard");
      })
    );
  }

  patientDisplayName(): string {
    const p = this.patient();
    if (p) return `${p.lastName}, ${p.firstName}`.trim();
    return this.appointment()?.customerFullName ?? "Patient";
  }

  avatarInitials(): string {
    const p = this.patient();
    if (p) {
      return ((p.firstName?.[0] ?? "") + (p.lastName?.[0] ?? "")).toUpperCase() || "?";
    }
    const name = this.appointment()?.customerFullName ?? "";
    return name.split(/\s+/).map(s => s[0] ?? "").join("").toUpperCase().slice(0, 2) || "?";
  }

  ngOnInit(): void {
    const rawId = Number(this.route.snapshot.paramMap.get("id"));
    if (!Number.isFinite(rawId) || rawId <= 0) {
      this.loading.set(false);
      this.loadError.set("Invalid appointment ID.");
      return;
    }
    this.currentAppointmentId = rawId;
    this.activeAppointmentId.set(rawId);
    const expectedCustomerParam = this.route.snapshot.queryParamMap.get("customerId");
    const expectedCustomerId = expectedCustomerParam ? Number(expectedCustomerParam) : null;

    this.apptSvc.get(this.currentAppointmentId).subscribe({
      next: appt => {
        if (!appt?.customerId) {
          this.loading.set(false);
          this.loadError.set("Appointment does not have a valid linked patient.");
          return;
        }
        if (expectedCustomerId != null && Number.isFinite(expectedCustomerId) && expectedCustomerId !== appt.customerId) {
          this.loading.set(false);
          this.loadError.set("Clinical record mismatch: patient ID does not match appointment patient.");
          return;
        }
        this.appointment.set(appt);
        this.customerId = appt.customerId;
        this.openedApptDate = appt.apptDate ?? "";
        this.openedStartTime = appt.startTime ?? "";
        this.loadInitialPatientAndVisitData();
      },
      error: err => {
        this.loading.set(false);
        this.loadError.set(err?.error?.message ?? "Could not load appointment details.");
      }
    });
  }

  private loadInitialPatientAndVisitData(): void {
    const patient$ = this.http.get<Customer>(`${environment.apiUrl}/customers/${this.customerId}`)
      .pipe(catchError(() => of(null)));
    const picture$ = this.http.get<{ pictureData: string | null }>(`${environment.apiUrl}/customers/${this.customerId}/picture`)
      .pipe(catchError(() => of({ pictureData: null })));
    const visits$ = this.http.get<Appointment[]>(`${environment.apiUrl}/appointments/customer/${this.customerId}`)
      .pipe(catchError(() => of([])));
    const summary$ = this.http.get<PatientClinicalSummary>(
      `${environment.apiUrl}/appointments/customer/${this.customerId}/clinical-summary?excludeAppointmentId=${this.currentAppointmentId}`
    ).pipe(catchError(() => of(null)));
    const notes$ = this.http.get<any>(`${environment.apiUrl}/appointments/${this.currentAppointmentId}/notes`)
      .pipe(catchError(err => (err?.status === 404 ? of(null) : of({ _error: err?.error?.message || "Failed to load visit notes." }))));
    const charges$ = this.http.get<any[]>(`${environment.apiUrl}/appointments/${this.currentAppointmentId}/charges`)
      .pipe(catchError(() => of([])));
    const features$ = this.http.get<{ visitNoteType?: string }>(`${environment.apiUrl}/settings/features`)
      .pipe(catchError(() => of(null)));
    const diagnoses$ = this.http.get<any[]>(`${environment.apiUrl}/appointments/${this.currentAppointmentId}/diagnoses`)
      .pipe(catchError(() => of([])));

    forkJoin([patient$, picture$, visits$, summary$, notes$, charges$, features$, diagnoses$]).subscribe(
      ([p, pic, visits, summary, n, rows, feat, diagnoses]) => {
        if (feat?.visitNoteType) {
          this.visitNoteType.set(feat.visitNoteType);
        }
        if (p) this.patient.set(p);
        this.patientPicture.set(pic?.pictureData ?? null);
        this.customerVisits.set(visits || []);
        this.patientSummary.set(summary);

        if (n && n._error) {
          this.loading.set(false);
          this.loadError.set(n._error);
          return;
        }
        this.applyNotesAndCharges(this.currentAppointmentId, n, rows, p, diagnoses);
        this.loading.set(false);
        this.resizeAllTextareas();
      }
    );
  }

  onVisitDateSelect(event: Event): void {
    const select = event.target as HTMLSelectElement;
    const nextId = Number(select.value);
    if (!Number.isFinite(nextId) || nextId <= 0 || nextId === this.activeAppointmentId()) {
      return;
    }
    if (this.hasUnsavedChanges()) {
      const ref = this.dialog.open(UnsavedNotesDialogComponent, {
        width: "440px",
        disableClose: true,
      });
      ref.afterClosed().subscribe((choice: UnsavedNotesChoice | undefined) => {
        if (choice === "save") {
          this.persistNotesAndCharges().subscribe({
            next: () => this.switchToVisit(nextId),
            error: () => { select.value = String(this.activeAppointmentId()); }
          });
        } else if (choice === "discard") {
          this.switchToVisit(nextId);
        } else {
          select.value = String(this.activeAppointmentId());
        }
      });
      return;
    }
    this.switchToVisit(nextId);
  }

  switchToVisit(nextId: number): void {
    if (!Number.isFinite(nextId) || nextId <= 0 || nextId === this.activeAppointmentId()) {
      return;
    }

    if (nextId !== this.currentAppointmentId) {
      window.alert("Loading Past Visit Note");
    }

    this.activeAppointmentId.set(nextId);
    const chosen = this.customerVisits().find(v => v.id === nextId);
    if (chosen) {
      this.appointment.set(chosen);
    }

    this.saveError.set("");
    this.loadingNoteSwitch.set(true);

    const notes$ = this.http.get<any>(`${environment.apiUrl}/appointments/${nextId}/notes`)
      .pipe(catchError(err => (err?.status === 404 ? of(null) : of({ _error: err?.error?.message || "Failed to load visit notes." }))));
    const charges$ = this.http.get<any[]>(`${environment.apiUrl}/appointments/${nextId}/charges`)
      .pipe(catchError(() => of([])));
    const diagnoses$ = this.http.get<any[]>(`${environment.apiUrl}/appointments/${nextId}/diagnoses`)
      .pipe(catchError(() => of([])));

    forkJoin([notes$, charges$, diagnoses$]).subscribe(([n, rows, diagnoses]) => {
      this.loadingNoteSwitch.set(false);
      if (n && n._error) {
        this.saveError.set(n._error);
        return;
      }
      this.applyNotesAndCharges(nextId, n, rows, this.patient(), diagnoses);
      this.resizeAllTextareas();
    });
  }

  toggleRightPanel(): void {
    this.rightPanelCollapsed.update(v => !v);
  }

  chiefComplaintLength(): number {
    return Array.from(this.notes.chiefComplaint ?? "").length;
  }

  onChiefComplaintPaste(event: ClipboardEvent): void {
    const rawPaste = event.clipboardData?.getData("text/plain") ?? "";
    if (!rawPaste) return;

    const normalizedPaste = rawPaste.replace(/\r\n?/g, "\n");
    const textarea = event.target as HTMLTextAreaElement;
    const current = (this.notes.chiefComplaint ?? "").replace(/\r\n?/g, "\n");
    const start = textarea.selectionStart ?? current.length;
    const end = textarea.selectionEnd ?? current.length;
    const combined = current.slice(0, start) + normalizedPaste + current.slice(end);
    const combinedChars = Array.from(combined);

    if (combinedChars.length <= CHIEF_COMPLAINT_MAX_CHARS && combined.length <= CHIEF_COMPLAINT_MAX_CHARS) {
      return;
    }

    event.preventDefault();
    const projectedLength = Math.max(combinedChars.length, combined.length);
    const ref = this.dialog.open(ChiefComplaintLimitDialogComponent, {
      width: "480px",
      disableClose: true,
      data: {
        projectedLength,
        overflowCount: projectedLength - CHIEF_COMPLAINT_MAX_CHARS,
        maxLength: CHIEF_COMPLAINT_MAX_CHARS,
      }
    });
    ref.afterClosed().subscribe((choice: ChiefComplaintLimitChoice | undefined) => {
      if (!choice || choice === "cancel") return;
      const keptChars = combinedChars.slice(0, CHIEF_COMPLAINT_MAX_CHARS);
      let kept = keptChars.join("");
      while (kept.length > CHIEF_COMPLAINT_MAX_CHARS) {
        keptChars.pop();
        kept = keptChars.join("");
      }
      const overflowText = combinedChars.slice(keptChars.length).join("");
      this.notes.chiefComplaint = kept;
      if (choice === "move_to_history" && overflowText.trim()) {
        const existingHistory = (this.notes.history ?? "").trimEnd();
        this.notes.history = existingHistory
          ? `${existingHistory}\n${overflowText.trimStart()}`
          : overflowText.trimStart();
      }
      this.resizeAllTextareas();
    });
  }

  autoResize(event: Event): void {
    const el = event.target as HTMLTextAreaElement | null;
    if (el) this.resizeElement(el);
  }

  private resizeElement(el: HTMLTextAreaElement): void {
    el.style.height = "auto";
    el.style.height = el.scrollHeight + "px";
  }

  private resizeAllTextareas(): void {
    setTimeout(() => {
      document.querySelectorAll<HTMLTextAreaElement>("textarea.vn-expand")
        .forEach(el => this.resizeElement(el));
    }, 0);
  }

  private applyNotesAndCharges(apptId: number, n: any, rows: any[], p: Customer | null, diagnoses: any[] = []): void {
    const carriedVisitAllergies = (this.patientSummary()?.latestVisitAllergies ?? "").trim();
    if (n) {
      if ((n.appointmentId && n.appointmentId !== apptId) || (n.customerId && n.customerId !== this.customerId)) {
        this.saveError.set("Clinical note ownership mismatch detected.");
        return;
      }
      const combinedLegacyAdditional = [n.plan, n.products].filter(v => !!(v && String(v).trim())).join("\n");
      const savedAllergies = (n.allergiesReaction ?? "").trim();
      const resolvedAllergies = savedAllergies
        ? n.allergiesReaction
        : (apptId === this.currentAppointmentId ? (carriedVisitAllergies || (p?.allergies ?? "")) : "");
      this.notes = {
        chiefComplaint: n.chiefComplaint ?? "",
        history: n.history ?? n.subjective ?? "",
        reasonForVisit: n.reasonForVisit ?? n.chiefComplaint ?? n.history ?? n.subjective ?? "",
        objective: n.objective ?? "",
        heightIn: n.heightIn ?? null,
        weightLb: n.weightLb ?? null,
        temperatureF: n.temperatureF ?? null,
        bloodPressure: n.bloodPressure ?? "",
        so2: n.so2 ?? "",
        allergiesReaction: resolvedAllergies,
        assessment: n.assessment ?? "",
        treatment: n.treatment ?? "",
        additionalNotes: n.additionalNotes ?? combinedLegacyAdditional,
        followup: n.followup ?? "",
        therapistInitials: n.therapistInitials ?? "",
      };
    } else {
      this.notes = this.emptyNoteForm();
      if (apptId === this.currentAppointmentId) {
        this.notes.allergiesReaction = carriedVisitAllergies || (p?.allergies ?? "");
      }
    }

    const validRows = (rows || []).filter(r =>
      (!r.appointmentId || r.appointmentId === apptId)
      && (!r.customerId || r.customerId === this.customerId)
    );
    this.visitTypeCharges.set(
      validRows
        .filter(r => r.source === "VISIT_TYPE")
        .map(r => ({
          id: r.id,
          source: "VISIT_TYPE" as const,
          description: r.description ?? "",
          code: r.chargeCode ?? "",
          qty: Number(r.quantity ?? 1),
          unitPrice: Number(r.unitPrice ?? 0),
        }))
    );
    this.selectedDiagnoses = (diagnoses || []).map(d => ({ ...d, originalText: d.originalText ?? "", matchType: d.matchType ?? "DESCRIPTION" }));
    this.diagnosisQuery = "";
    this.diagnosisResults = [];
    this.additionalCharges = validRows
      .filter(r => r.source === "ADDITIONAL")
      .map(r => ({
        id: r.id,
        source: "ADDITIONAL" as const,
        description: r.description ?? "",
        code: r.chargeCode ?? "",
        qty: Number(r.quantity ?? 1),
        unitPrice: Number(r.unitPrice ?? 0),
      }));

    this.markClean();
  }

  searchDiagnoses(value: string): void {
    this.diagnosisQuery = value ?? "";
    if (this.diagnosisSearchTimer) clearTimeout(this.diagnosisSearchTimer);
    this.diagnosisResults = [];
    const q = this.diagnosisQuery.trim();
    if (q.length < 2) { this.diagnosisSearchLoading = false; return; }
    this.diagnosisSearchTimer = setTimeout(() => {
      this.diagnosisSearchLoading = true;
      this.http.get<any>(`${environment.apiUrl}/diagnoses/search`, { params: {
          q, limit: "10", appointmentId: String(this.activeAppointmentId())
        } })
        .pipe(catchError(() => of({ results: [] })))
        .subscribe(response => {
          if (this.diagnosisQuery.trim() === q) this.diagnosisResults = response?.results ?? [];
          this.diagnosisSearchLoading = false;
        });
    }, 300);
  }

  addDiagnosis(diagnosis: any): void {
    if (!diagnosis?.code || this.selectedDiagnoses.some(d => d.code === diagnosis.code)) {
      this.diagnosisQuery = ""; this.diagnosisResults = []; return;
    }
    this.selectedDiagnoses = [...this.selectedDiagnoses, { ...diagnosis, originalText: this.diagnosisQuery.trim(), matchType: diagnosis.matchType ?? "DESCRIPTION" }];
    this.diagnosisQuery = "";
    this.diagnosisResults = [];
  }

  removeDiagnosis(code: string): void {
    this.selectedDiagnoses = this.selectedDiagnoses.filter(d => d.code !== code);
  }

  addChargeRow(): void {
    const ref = this.dialog.open(ChargeCodePickerDialogComponent, {
      width: "680px",
      maxHeight: "82vh",
    });
    ref.afterClosed().subscribe((cc: ChargeCode | null) => {
      if (!cc) return;
      const qty = cc.unit && Number(cc.unit) > 0 ? Number(cc.unit) : 1;
      this.additionalCharges.push({
        source: "ADDITIONAL",
        description: cc.description,
        code: cc.code,
        qty,
        unitPrice: Number(cc.unitPrice ?? 0),
      });
    });
  }

  private reportSaveError(message: string): void {
    this.saveError.set(message);
    this.snack.open(message, "Dismiss", { duration: 6000 });
  }

  private extractSaveErrorMessage(err: any, fallback: string): string {
    if (err?.status === 0) {
      return "Network error: unable to reach server. Your visit notes were not saved.";
    }
    if (err?.status === 401 || err?.status === 403) {
      return err?.error?.message || "Your session expired or permission was denied while saving. Please log in again before retrying.";
    }
    const detailsObj = err?.error?.details;
    const detailsMsg = detailsObj && typeof detailsObj === "object"
      ? Object.entries(detailsObj).map(([k, v]) => `${k}: ${v}`).join("; ")
      : "";
    const bodyMsg = typeof err?.error === "string" ? err.error : err?.error?.message;
    if (bodyMsg && detailsMsg) return `${bodyMsg} (${detailsMsg})`;
    return bodyMsg || detailsMsg || err?.message || fallback;
  }

  private persistNotesAndCharges(): Observable<void> {
    const targetAppointmentId = this.activeAppointmentId();
    if (!targetAppointmentId || !this.customerId) {
      const msg = "Missing appointment or patient context. Clinical notes cannot be saved.";
      this.reportSaveError(msg);
      return throwError(() => new Error(msg));
    }

    const ccCodePoints = Array.from(this.notes.chiefComplaint ?? "").length;
    if (!this.isRegularNotes() && (ccCodePoints > CHIEF_COMPLAINT_MAX_CHARS || (this.notes.chiefComplaint ?? "").length > CHIEF_COMPLAINT_MAX_CHARS)) {
      const msg = `Chief Complaint exceeds the ${CHIEF_COMPLAINT_MAX_CHARS}-character limit (${ccCodePoints} entered). Shorten it or move overflow to History before saving.`;
      this.reportSaveError(msg);
      return throwError(() => new Error(msg));
    }

    const initLen = Array.from(this.notes.therapistInitials ?? "").length;
    if (!this.isRegularNotes() && initLen > THERAPIST_INITIALS_MAX_CHARS) {
      const msg = `Therapist Initials cannot exceed ${THERAPIST_INITIALS_MAX_CHARS} characters.`;
      this.reportSaveError(msg);
      return throwError(() => new Error(msg));
    }

    for (let i = 0; i < this.additionalCharges.length; i++) {
      const row = this.additionalCharges[i];
      const qty = Number(row.qty);
      const fee = Number(row.unitPrice);
      if (!Number.isFinite(qty) || qty < 0 || !Number.isFinite(fee) || fee < 0) {
        const msg = `Additional charge row ${i + 1} has an invalid quantity or unit fee. Fix it before saving.`;
        this.reportSaveError(msg);
        return throwError(() => new Error(msg));
      }
    }

    const heightIn = this.normalizeVitalNumber(this.notes.heightIn);
    if (heightIn !== null && (!Number.isFinite(heightIn) || heightIn < 0)) {
      const msg = "Height (in) must be a valid non-negative number.";
      this.reportSaveError(msg);
      return throwError(() => new Error(msg));
    }
    const weightLb = this.normalizeVitalNumber(this.notes.weightLb);
    if (weightLb !== null && (!Number.isFinite(weightLb) || weightLb < 0)) {
      const msg = "Weight (lb) must be a valid non-negative number.";
      this.reportSaveError(msg);
      return throwError(() => new Error(msg));
    }
    const temperatureF = this.normalizeVitalNumber(this.notes.temperatureF);
    if (temperatureF !== null && (!Number.isFinite(temperatureF) || temperatureF < 0)) {
      const msg = "Temperature (F) must be a valid non-negative number.";
      this.reportSaveError(msg);
      return throwError(() => new Error(msg));
    }
    if ((this.notes.bloodPressure ?? "").length > 32) {
      const msg = "BP cannot exceed 32 characters.";
      this.reportSaveError(msg);
      return throwError(() => new Error(msg));
    }
    if ((this.notes.so2 ?? "").length > 16) {
      const msg = "SO2 cannot exceed 16 characters.";
      this.reportSaveError(msg);
      return throwError(() => new Error(msg));
    }
    const bmiStr = this.calculatedBmi();
    const bmiVal = bmiStr !== null ? Number(bmiStr) : null;

    this.saving.set(true);
    this.saveError.set("");

    const notesPayload = {
      appointmentId: targetAppointmentId,
      customerId: this.customerId,
      noteType: this.visitNoteType(),
      chiefComplaint: this.notes.chiefComplaint,
      history: this.notes.history,
      subjective: this.notes.history,
      reasonForVisit: this.notes.reasonForVisit,
      objective: this.notes.objective,
      heightIn,
      weightLb,
      temperatureF,
      bloodPressure: this.notes.bloodPressure,
      so2: this.notes.so2,
      bmi: bmiVal,
      allergiesReaction: this.notes.allergiesReaction,
      assessment: this.notes.assessment,
      treatment: this.notes.treatment,
      additionalNotes: this.notes.additionalNotes,
      plan: this.notes.additionalNotes,
      followup: this.notes.followup,
      therapistInitials: this.notes.therapistInitials,
    };

    const sanitizedCharges = this.additionalCharges.map(r => ({
      appointmentId: targetAppointmentId,
      customerId: this.customerId,
      description: r.description ?? "",
      code: r.code ?? "",
      qty: Number(r.qty),
      unitPrice: Number(r.unitPrice),
    }));

    const saveNotes$ = this.http.post(`${environment.apiUrl}/appointments/${targetAppointmentId}/notes`, notesPayload).pipe(
      catchError(e => {
        const msg = this.extractSaveErrorMessage(e, "Failed to save visit notes.");
        this.saving.set(false);
        this.reportSaveError(msg);
        return throwError(() => e);
      })
    );
    const saveCharges$ = this.http.put<any[]>(`${environment.apiUrl}/appointments/${targetAppointmentId}/charges`, sanitizedCharges);
    const diagnosisPayload = this.selectedDiagnoses.map(d => ({ code: d.code, originalText: d.originalText ?? "", matchType: d.matchType ?? "DESCRIPTION" }));
    const saveDiagnoses$ = this.isRegularNotes()
      ? of(this.selectedDiagnoses)
      : this.http.put<any[]>(`${environment.apiUrl}/appointments/${targetAppointmentId}/diagnoses`, diagnosisPayload);

    return saveNotes$.pipe(
      switchMap(() => forkJoin([saveCharges$, saveDiagnoses$]).pipe(
        catchError(e => {
          const msg = "Visit notes saved, but charges or diagnoses failed to save: "
            + this.extractSaveErrorMessage(e, "Could not save billing charges or diagnoses.");
          this.saving.set(false);
          this.reportSaveError(msg);
          return throwError(() => e);
        })
      )),
      map(([updatedCharges, updatedDiagnoses]) => {
        this.saving.set(false);
        this.selectedDiagnoses = updatedDiagnoses || this.selectedDiagnoses;
        this.additionalCharges = (updatedCharges || [])
          .filter(r => r.source === "ADDITIONAL")
          .map(r => ({
            id: r.id,
            source: "ADDITIONAL" as const,
            description: r.description ?? "",
            code: r.chargeCode ?? "",
            qty: Number(r.quantity ?? 1),
            unitPrice: Number(r.unitPrice ?? 0),
          }));
        this.markClean();
        this.http.get<PatientClinicalSummary>(
          `${environment.apiUrl}/appointments/customer/${this.customerId}/clinical-summary?excludeAppointmentId=${this.currentAppointmentId}`
        ).pipe(catchError(() => of(null))).subscribe(summary => {
          if (summary) this.patientSummary.set(summary);
        });
        this.snack.open("Visit notes saved.", "×", { duration: 2500 });
        return void 0;
      })
    );
  }

  save(closeAfterSave: boolean): void {
    this.persistNotesAndCharges().subscribe({
      next: () => {
        if (closeAfterSave) {
          this.goBackToSchedule();
        }
      },
      error: () => { /* saveError already set in persistNotesAndCharges */ }
    });
  }

  goBackToSchedule(): void {
    this.router.navigate(["/schedule"]);
  }
}
