import { Component, HostListener, OnInit, signal, computed } from "@angular/core";
import { CommonModule } from "@angular/common";
import { FormsModule } from "@angular/forms";
import { ActivatedRoute, CanDeactivateFn, Router } from "@angular/router";
import { HttpClient } from "@angular/common/http";
import { MatDialog, MatDialogModule, MatDialogRef } from "@angular/material/dialog";
import { MatSnackBar, MatSnackBarModule } from "@angular/material/snack-bar";
import { Observable, forkJoin, of } from "rxjs";
import { catchError, map, switchMap } from "rxjs/operators";
import { AppointmentService } from "../../core/services/appointment.service";
import { Appointment } from "../../shared/models/appointment.model";
import { ChargeCode, Customer } from "../../shared/models/admin.model";
import { ChargeCodePickerDialogComponent } from "../../shared/components/charge-code-picker-dialog.component";
import { environment } from "../../../environments/environment";

interface VisitNoteForm {
  chiefComplaint: string;
  history: string;
  objective: string;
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
  lastVisitSummary: LastVisitSummary | null;
}

export type UnsavedNotesChoice = "save" | "discard" | "cancel";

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

      <!-- ── Main Workspace: Left Scrollable Notes (70%) + Right Sticky Patient Panel (30%) ── -->
      <div class="vn-workspace">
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
                  <!-- Section 1: Subjective -->
                  <section class="vn-section">
                    <div class="vn-section-head">
                      <span class="vn-sec-num">1</span>
                      <h2>Subjective</h2>
                    </div>
                    <div class="vn-stack">
                      <div class="form-group">
                        <label class="form-label">Chief Complaint</label>
                        <input class="form-control form-control-sm" [(ngModel)]="notes.chiefComplaint"
                               maxlength="300" placeholder="Primary reason for today's visit…"/>
                      </div>
                      <div class="form-group">
                        <label class="form-label">History</label>
                        <textarea class="form-control vn-ta" [(ngModel)]="notes.history" rows="2"
                                  placeholder="History of present illness, symptom onset, duration, background…"></textarea>
                      </div>
                    </div>
                  </section>

                  <!-- Section 2: Objective -->
                  <section class="vn-section">
                    <div class="vn-section-head">
                      <span class="vn-sec-num">2</span>
                      <h2>Objective</h2>
                    </div>
                    <div class="vn-stack">
                      <div class="form-group">
                        <label class="form-label">Observation Notes</label>
                        <textarea class="form-control vn-ta" [(ngModel)]="notes.objective" rows="2"
                                  placeholder="Clinical observations, physical exam findings, vitals…"></textarea>
                      </div>
                      <div class="form-group">
                        <label class="form-label">
                          Allergies/Reaction
                          @if (patient()?.allergies) {
                            <span style="font-weight:400;color:var(--ink-light);margin-left:4px;">
                              (Profile: {{ patient()!.allergies }})
                            </span>
                          }
                        </label>
                        <textarea class="form-control vn-ta" [(ngModel)]="notes.allergiesReaction" rows="2"
                                  placeholder="Known allergies, sensitivities, or reactions observed…"></textarea>
                      </div>
                    </div>
                  </section>

                  <!-- Section 3: Assessment -->
                  <section class="vn-section">
                    <div class="vn-section-head">
                      <span class="vn-sec-num">3</span>
                      <h2>Assessment</h2>
                    </div>
                    <div class="form-group">
                      <textarea class="form-control vn-ta" [(ngModel)]="notes.assessment" rows="2"
                                placeholder="Clinical impression, response to care, diagnosis or progress assessment…"></textarea>
                    </div>
                  </section>

                  <!-- Section 4: Plan (Treatment) -->
                  <section class="vn-section">
                    <div class="vn-section-head">
                      <span class="vn-sec-num">4</span>
                      <h2>Plan</h2>
                      <span class="vn-section-tag">Treatment</span>
                    </div>
                    <div class="vn-stack">
                      <div class="form-group">
                        <label class="form-label">Treatment Provided</label>
                        <textarea class="form-control vn-ta" [(ngModel)]="notes.treatment" rows="2"
                                  placeholder="Procedures, therapies, modalities, or interventions performed…"></textarea>
                      </div>
                      <div class="form-group">
                        <label class="form-label">Additional Notes</label>
                        <textarea class="form-control vn-ta" [(ngModel)]="notes.additionalNotes" rows="2"
                                  placeholder="Products used, patient instructions, precautions, care plan…"></textarea>
                      </div>
                      <div class="vn-plan-row">
                        <div class="form-group" style="flex:1;">
                          <label class="form-label">Followup</label>
                          <input class="form-control form-control-sm" [(ngModel)]="notes.followup"
                                 placeholder="Recommended next visit, home care exercises, follow-up interval…"/>
                        </div>
                        <div class="form-group" style="width:130px;">
                          <label class="form-label">Initials</label>
                          <input class="form-control form-control-sm" [(ngModel)]="notes.therapistInitials"
                                 maxlength="10" placeholder="e.g. MJ" style="text-transform:uppercase;"/>
                        </div>
                      </div>
                    </div>
                  </section>

                  <!-- Section 5: Charges (Billing) -->
                  <section class="vn-section vn-billing-section">
                    <div class="vn-section-head" style="justify-content:space-between;">
                      <div style="display:flex;align-items:center;gap:8px;">
                        <span class="vn-sec-num">5</span>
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
                </div>

              }
            </div>
          }
        </div>

        <!-- ── Sticky Right Panel (30% width): Patient-specific data exclusive of current/past visit note ── -->
        @if (!loading() && !loadError()) {
          <aside class="vn-right-panel">
            <div class="vn-rp-card">
              <div class="vn-rp-badge">Patient Overview</div>

              <!-- Section 1: Allergies -->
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
                  <div class="vn-rp-empty">No past allergies recorded for this patient.</div>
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
          </aside>
        }
      </div>

      <!-- ── Fixed Footer: Always visible without scrolling ── -->
      @if (!loading() && !loadError()) {
        <footer class="vn-fixed-footer">
          <div class="vn-footer-left">
            @if (saveError()) {
              <span class="vn-footer-err">{{ saveError() }}</span>
            }
          </div>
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
    }
    .vn-scroll {
      flex:1 1 70%;
      min-width:0;
      overflow-y:auto;
      padding-right:4px;
      padding-bottom:8px;
    }
    .vn-content { width:100%; }

    .vn-right-panel {
      flex:0 0 30%;
      width:30%;
      min-width:260px;
      position:sticky;
      top:0;
      align-self:flex-start;
      max-height:100%;
      overflow-y:auto;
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
    .vn-rp-head h3 { margin:0; font-size:13.5px; font-weight:700; color:var(--jade); }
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
    .vn-last-meta { font-size:11px; color:var(--ink-light); font-weight:600; }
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
    .vn-sum-lbl { font-size:10.5px; font-weight:700; text-transform:uppercase; letter-spacing:.04em; color:var(--jade); }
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
    .vn-section-head h2 { margin:0; font-size:18px; font-weight:800; color:var(--jade); line-height:1.15; }
    .vn-sec-num { width:22px; height:22px; border-radius:50%; background:var(--jade-mist); color:var(--jade); font-size:11.5px; font-weight:800; display:inline-flex; align-items:center; justify-content:center; }
    .vn-section-tag { font-size:10px; font-weight:700; text-transform:uppercase; letter-spacing:.06em; color:var(--ink-light); background:var(--stone); border:1px solid var(--stone-mid); padding:1px 6px; border-radius:999px; }
    .vn-stack { display:flex; flex-direction:column; gap:6px; }
    .vn-section .form-group { margin-bottom:0; }
    .vn-section .form-label { font-size:11.5px; margin-bottom:2px; }
    .vn-ta { padding:5px 8px; font-size:12.5px; line-height:1.35; min-height:46px; }
    .vn-plan-row { display:flex; gap:10px; align-items:flex-end; flex-wrap:wrap; }
    .vn-tbl { width:100%; border-collapse:collapse; font-size:12.5px; }
    .vn-tbl th { padding:4px 8px; text-align:left; background:var(--stone); border-bottom:1px solid var(--stone-mid); font-size:11.5px; font-weight:600; color:var(--ink-mid); }
    .vn-tbl td { padding:4px 8px; border-bottom:1px solid var(--stone); vertical-align:middle; }
    .vn-tbl code { font-size:11px; background:var(--stone); padding:1px 5px; border-radius:4px; }
    .vn-base-row { background:#f8fbfa; }
    .vn-charges-total { font-size:13px; color:var(--jade); }
    .vn-fixed-footer {
      flex-shrink:0;
      background:var(--white);
      border:1px solid var(--stone-mid);
      border-radius:var(--radius);
      padding:8px 14px;
      box-shadow:0 -2px 10px rgba(26,74,58,.08);
      display:flex;
      align-items:center;
      justify-content:space-between;
      gap:12px;
      position:sticky;
      bottom:0;
      z-index:20;
    }
    .vn-footer-left { flex:1; min-width:0; }
    .vn-footer-err { color:#9a1f17; font-size:12.5px; font-weight:600; }
    .vn-footer-actions { display:flex; align-items:center; gap:8px; flex-shrink:0; }
    .vn-state-card { background:var(--white); border:1px solid var(--stone-mid); border-radius:var(--radius); padding:28px; text-align:center; color:var(--ink-light); }
    .vn-error-banner { padding:8px 12px; border-radius:var(--radius); background:#fde8e6; border:1px solid #f5c6c3; color:#9a1f17; font-size:12.5px; display:flex; align-items:center; justify-content:space-between; gap:10px; }
    .form-control-sm { padding:4px 8px; font-size:12px; height:29px; }
    @media (max-width:960px) {
      .vn-page { height:auto; overflow:visible; }
      .vn-hdr-one-line { flex-wrap:wrap; }
      .vn-workspace { flex-direction:column; overflow:visible; }
      .vn-scroll { overflow:visible; }
      .vn-right-panel { width:100%; min-width:0; position:static; max-height:none; }
    }
    @media (max-width:720px) {
      .vn-plan-row { flex-direction:column; align-items:stretch; }
      .vn-hdr-right { width:100%; justify-content:space-between; }
      .vn-date-select { max-width:none; flex:1; }
    }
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

  currentAppointmentId = 0;
  activeAppointmentId = signal(0);
  customerId = 0;
  private openedApptDate = "";
  private openedStartTime = "";
  private savedSnapshot = "";

  notes: VisitNoteForm = this.emptyNoteForm();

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
      objective: "",
      allergiesReaction: "",
      assessment: "",
      treatment: "",
      additionalNotes: "",
      followup: "",
      therapistInitials: "",
    };
  }

  private currentSnapshot(): string {
    const normNotes: VisitNoteForm = {
      chiefComplaint: this.notes.chiefComplaint ?? "",
      history: this.notes.history ?? "",
      objective: this.notes.objective ?? "",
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
    return JSON.stringify({ notes: normNotes, charges: normCharges });
  }

  private markClean(): void {
    this.savedSnapshot = this.currentSnapshot();
  }

  hasUnsavedChanges(): boolean {
    if (this.loading() || !!this.loadError()) return false;
    const hasPopulatedNoteData =
      Object.values(this.notes).some(v => typeof v === "string" && v.trim().length > 0)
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

    forkJoin([patient$, picture$, visits$, summary$, notes$, charges$, features$]).subscribe(
      ([p, pic, visits, summary, n, rows, feat]) => {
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
        this.applyNotesAndCharges(this.currentAppointmentId, n, rows, p);
        this.loading.set(false);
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

    forkJoin([notes$, charges$]).subscribe(([n, rows]) => {
      this.loadingNoteSwitch.set(false);
      if (n && n._error) {
        this.saveError.set(n._error);
        return;
      }
      this.applyNotesAndCharges(nextId, n, rows, this.patient());
    });
  }

  private applyNotesAndCharges(apptId: number, n: any, rows: any[], p: Customer | null): void {
    if (n) {
      if ((n.appointmentId && n.appointmentId !== apptId) || (n.customerId && n.customerId !== this.customerId)) {
        this.saveError.set("Clinical note ownership mismatch detected.");
        return;
      }
      const combinedLegacyAdditional = [n.plan, n.products].filter(v => !!(v && String(v).trim())).join("\n");
      this.notes = {
        chiefComplaint: n.chiefComplaint ?? "",
        history: n.history ?? n.subjective ?? "",
        objective: n.objective ?? "",
        allergiesReaction: n.allergiesReaction ?? (apptId === this.currentAppointmentId ? (p?.allergies ?? "") : ""),
        assessment: n.assessment ?? "",
        treatment: n.treatment ?? "",
        additionalNotes: n.additionalNotes ?? combinedLegacyAdditional,
        followup: n.followup ?? "",
        therapistInitials: n.therapistInitials ?? "",
      };
    } else {
      this.notes = this.emptyNoteForm();
      if (apptId === this.currentAppointmentId && p?.allergies) {
        this.notes.allergiesReaction = p.allergies;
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

  private persistNotesAndCharges(): Observable<void> {
    const targetAppointmentId = this.activeAppointmentId();
    if (!targetAppointmentId || !this.customerId) {
      this.saveError.set("Missing appointment or patient context.");
      return of(void 0);
    }
    this.saving.set(true);
    this.saveError.set("");

    const notesPayload = {
      appointmentId: targetAppointmentId,
      customerId: this.customerId,
      noteType: this.visitNoteType(),
      chiefComplaint: this.notes.chiefComplaint,
      history: this.notes.history,
      subjective: this.notes.history,
      objective: this.notes.objective,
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
      qty: Number(r.qty) || 0,
      unitPrice: Number(r.unitPrice) || 0,
    }));

    const saveNotes$ = this.http.post(`${environment.apiUrl}/appointments/${targetAppointmentId}/notes`, notesPayload);
    const saveCharges$ = this.http.put<any[]>(`${environment.apiUrl}/appointments/${targetAppointmentId}/charges`, sanitizedCharges);

    return forkJoin([saveNotes$, saveCharges$]).pipe(
      map(([, updatedCharges]) => {
        this.saving.set(false);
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
        this.snack.open("Visit notes saved.", "×", { duration: 2500 });
        return void 0;
      }),
      catchError(e => {
        this.saving.set(false);
        this.saveError.set(e?.error?.message ?? "Could not save visit notes.");
        throw e;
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
