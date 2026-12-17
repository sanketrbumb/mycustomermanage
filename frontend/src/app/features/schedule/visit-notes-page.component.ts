import { Component, OnInit, signal, computed } from "@angular/core";
import { CommonModule } from "@angular/common";
import { FormsModule } from "@angular/forms";
import { ActivatedRoute, Router } from "@angular/router";
import { HttpClient } from "@angular/common/http";
import { MatDialog, MatDialogModule } from "@angular/material/dialog";
import { MatSnackBar, MatSnackBarModule } from "@angular/material/snack-bar";
import { forkJoin, of } from "rxjs";
import { catchError } from "rxjs/operators";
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

@Component({
  selector: "app-visit-notes-page",
  standalone: true,
  imports: [CommonModule, FormsModule, MatDialogModule, MatSnackBarModule],
  template: `
    <div class="vn-page">
      <!-- ── Fixed Top Header (outside scroll container so notes never scroll behind it) ── -->
      <header class="vn-header">
        <div class="vn-hdr-top">
          <button type="button" class="btn btn-outline btn-sm" (click)="goBackToSchedule()">
            ← Back to Schedule
          </button>
          <h1 class="vn-title">Visit Notes</h1>
        </div>
        @if (appointment(); as a) {
          <div class="vn-context">
            <span class="vn-pill vn-pill-patient">
              <strong>{{ patientDisplayName() }}</strong> · Patient ID #{{ a.customerId }}
            </span>
            <span class="vn-pill">DOB: <strong>{{ patient()?.dob ? (patient()!.dob | date:"mediumDate") : "—" }}</strong></span>
            <span class="vn-pill">Gender: <strong>{{ patient()?.gender || "—" }}</strong></span>
            <span class="vn-pill">Phone: <strong>{{ patient()?.phone || "—" }}</strong></span>
            <span class="vn-pill">Appt #{{ a.id }}</span>
            <span class="vn-pill">{{ a.apptDate | date:"mediumDate" }} · {{ a.startTime ? a.startTime.slice(0, 5) : "" }}</span>
            @if (a.visitTypeName) { <span class="vn-pill">{{ a.visitTypeName }}</span> }
            @if (a.staffName) { <span class="vn-pill">Provider: {{ a.staffName }}</span> }
            @if (a.locationName) { <span class="vn-pill">{{ a.locationName }}</span> }
          </div>
        }
      </header>

      <!-- ── Dedicated Scroll Container below Header ── -->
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
                    <input class="form-control" [(ngModel)]="notes.chiefComplaint"
                           maxlength="300" placeholder="Primary reason for today's visit…"/>
                  </div>
                  <div class="form-group">
                    <label class="form-label">History</label>
                    <textarea class="form-control" [(ngModel)]="notes.history" rows="3"
                              placeholder="History of present illness, symptom onset, duration, patient-reported background…"></textarea>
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
                    <textarea class="form-control" [(ngModel)]="notes.objective" rows="3"
                              placeholder="Clinical observations, physical exam findings, vitals, range of motion…"></textarea>
                  </div>
                  <div class="form-group">
                    <label class="form-label">
                      Allergies/Reaction
                      @if (patient()?.allergies) {
                        <span style="font-weight:400;color:var(--ink-light);margin-left:6px;">
                          (Profile on file: {{ patient()!.allergies }})
                        </span>
                      }
                    </label>
                    <textarea class="form-control" [(ngModel)]="notes.allergiesReaction" rows="2"
                              placeholder="Known allergies, drug/product sensitivities, or reactions observed…"></textarea>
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
                  <label class="form-label">Assessment</label>
                  <textarea class="form-control" [(ngModel)]="notes.assessment" rows="3"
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
                    <textarea class="form-control" [(ngModel)]="notes.treatment" rows="3"
                              placeholder="Procedures, therapies, modalities, or interventions performed during this visit…"></textarea>
                  </div>
                  <div class="form-group">
                    <label class="form-label">Additional Notes</label>
                    <textarea class="form-control" [(ngModel)]="notes.additionalNotes" rows="2"
                              placeholder="Products used, patient instructions, precautions, care plan notes…"></textarea>
                  </div>
                  <div class="vn-plan-row">
                    <div class="form-group" style="flex:1;">
                      <label class="form-label">Followup</label>
                      <textarea class="form-control" [(ngModel)]="notes.followup" rows="2"
                                placeholder="Recommended next visit, home care exercises, follow-up interval…"></textarea>
                    </div>
                    <div class="form-group" style="width:160px;">
                      <label class="form-label">Initials</label>
                      <input class="form-control" [(ngModel)]="notes.therapistInitials"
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
                  <button type="button" class="btn btn-outline btn-sm" (click)="addChargeRow()">
                    + Add Charge
                  </button>
                </div>

                <div style="overflow-x:auto;">
                  <table class="vn-tbl">
                    <thead>
                      <tr>
                        <th style="width:110px;">Type</th>
                        <th style="width:130px;">Charge Code</th>
                        <th>Description</th>
                        <th style="width:92px;text-align:right;">Units / Qty</th>
                        <th style="width:115px;text-align:right;">Unit Fee</th>
                        <th style="width:115px;text-align:right;">Total</th>
                        <th style="width:44px;"></th>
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
                          <td colspan="7" style="text-align:center;padding:16px;color:var(--ink-light);">
                            No charges recorded for this visit yet. Click <strong>+ Add Charge</strong> to add from Charge Master.
                          </td>
                        </tr>
                      }
                    </tbody>
                  </table>
                </div>

                <div class="vn-charges-total">
                  Total Visit Charges: <strong>{{ chargesTotal() | currency }}</strong>
                </div>
              </section>
            </div>

            @if (saveError()) {
              <div class="vn-error-banner" style="margin-top:10px;">{{ saveError() }}</div>
            }

            <div class="vn-bottom-actions">
              <button type="button" class="btn btn-ghost" (click)="goBackToSchedule()" [disabled]="saving()">Cancel</button>
              <button type="button" class="btn btn-outline" (click)="save(false)" [disabled]="saving()">
                {{ saving() ? "Saving…" : "Save Notes" }}
              </button>
              <button type="button" class="btn btn-primary" (click)="save(true)" [disabled]="saving()">
                {{ saving() ? "Saving…" : "Save & Return to Schedule" }}
              </button>
            </div>
          </div>
        }
      </div>
    </div>
  `,
  styles: [`
    .vn-page { height:100%; display:flex; flex-direction:column; gap:10px; overflow:hidden; }
    .vn-header { flex-shrink:0; background:var(--white); border:1px solid var(--stone-mid); border-radius:var(--radius-lg); padding:10px 16px; box-shadow:var(--shadow-sm); }
    .vn-hdr-top { display:flex; align-items:center; gap:12px; }
    .vn-title { margin:0; font-family:var(--font-display); font-size:21px; color:var(--jade); line-height:1.15; }
    .vn-context { display:flex; align-items:center; gap:6px; flex-wrap:wrap; margin-top:7px; font-size:12px; }
    .vn-pill { background:var(--stone); border:1px solid var(--stone-mid); color:var(--ink-mid); padding:2px 8px; border-radius:999px; }
    .vn-pill-patient { background:var(--jade-mist); border-color:#b8ddd0; color:var(--jade); }
    .vn-scroll { flex:1; min-height:0; overflow-y:auto; padding-right:2px; padding-bottom:16px; }
    .vn-content { max-width:1160px; width:100%; margin:0 auto; }
    .vn-sheet { background:var(--white); border:1px solid var(--stone-mid); border-radius:var(--radius-lg); overflow:hidden; box-shadow:var(--shadow-sm); }
    .vn-section { padding:12px 18px; border-top:1px solid var(--stone-mid); }
    .vn-section:first-child { border-top:none; }
    .vn-billing-section { border-left:4px solid var(--jade); }
    .vn-section-head { display:flex; align-items:center; gap:8px; margin-bottom:8px; }
    .vn-section-head h2 { margin:0; font-size:15px; font-weight:700; color:var(--jade); }
    .vn-sec-num { width:21px; height:21px; border-radius:50%; background:var(--jade-mist); color:var(--jade); font-size:11px; font-weight:700; display:inline-flex; align-items:center; justify-content:center; }
    .vn-section-tag { font-size:10px; font-weight:700; text-transform:uppercase; letter-spacing:.06em; color:var(--ink-light); background:var(--stone); border:1px solid var(--stone-mid); padding:1px 7px; border-radius:999px; }
    .vn-stack { display:flex; flex-direction:column; gap:8px; }
    .vn-stack .form-group, .vn-section .form-group { margin-bottom:0; }
    .vn-plan-row { display:flex; gap:12px; align-items:flex-start; flex-wrap:wrap; }
    .vn-tbl { width:100%; border-collapse:collapse; font-size:13px; }
    .vn-tbl th { padding:6px 10px; text-align:left; background:var(--stone); border-bottom:1px solid var(--stone-mid); font-size:12px; font-weight:600; color:var(--ink-mid); }
    .vn-tbl td { padding:6px 10px; border-bottom:1px solid var(--stone); vertical-align:middle; }
    .vn-tbl code { font-size:11px; background:var(--stone); padding:2px 6px; border-radius:4px; }
    .vn-base-row { background:#f8fbfa; }
    .vn-charges-total { text-align:right; margin-top:8px; font-size:14px; color:var(--jade); }
    .vn-bottom-actions { display:flex; justify-content:flex-end; gap:10px; padding:12px 0 4px; }
    .vn-state-card { background:var(--white); border:1px solid var(--stone-mid); border-radius:var(--radius-lg); padding:40px; text-align:center; color:var(--ink-light); }
    .vn-error-banner { padding:12px 16px; border-radius:var(--radius); background:#fde8e6; border:1px solid #f5c6c3; color:#9a1f17; font-size:13px; display:flex; align-items:center; justify-content:space-between; gap:12px; }
    .form-control-sm { padding:5px 8px; font-size:12px; height:32px; }
    @media (max-width:720px) { .vn-plan-row { flex-direction:column; } }
  `]
})
export class VisitNotesPageComponent implements OnInit {
  appointment = signal<Appointment | null>(null);
  patient = signal<Customer | null>(null);
  loading = signal(true);
  saving = signal(false);
  loadError = signal("");
  saveError = signal("");

  appointmentId = 0;
  customerId = 0;

  notes: VisitNoteForm = {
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

  visitTypeCharges = signal<ChargeRow[]>([]);
  additionalCharges: ChargeRow[] = [];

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

  patientDisplayName(): string {
    const p = this.patient();
    if (p) return `${p.lastName}, ${p.firstName}`.trim();
    return this.appointment()?.customerFullName ?? "Patient";
  }

  ngOnInit(): void {
    const rawId = Number(this.route.snapshot.paramMap.get("id"));
    if (!Number.isFinite(rawId) || rawId <= 0) {
      this.loading.set(false);
      this.loadError.set("Invalid appointment ID.");
      return;
    }
    this.appointmentId = rawId;
    const expectedCustomerParam = this.route.snapshot.queryParamMap.get("customerId");
    const expectedCustomerId = expectedCustomerParam ? Number(expectedCustomerParam) : null;

    this.apptSvc.get(this.appointmentId).subscribe({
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
        this.loadClinicalDetails();
      },
      error: err => {
        this.loading.set(false);
        this.loadError.set(err?.error?.message ?? "Could not load appointment details.");
      }
    });
  }

  private loadClinicalDetails(): void {
    const patient$ = this.http.get<Customer>(`${environment.apiUrl}/customers/${this.customerId}`)
      .pipe(catchError(() => of(null)));
    const notes$ = this.http.get<any>(`${environment.apiUrl}/appointments/${this.appointmentId}/notes`)
      .pipe(catchError(err => (err?.status === 404 ? of(null) : of({ _error: err?.error?.message || "Failed to load visit notes." }))));
    const charges$ = this.http.get<any[]>(`${environment.apiUrl}/appointments/${this.appointmentId}/charges`)
      .pipe(catchError(() => of([])));

    forkJoin([patient$, notes$, charges$]).subscribe(([p, n, rows]) => {
      if (p) this.patient.set(p);

      if (n && n._error) {
        this.loading.set(false);
        this.loadError.set(n._error);
        return;
      }
      if (n) {
        if ((n.appointmentId && n.appointmentId !== this.appointmentId) || (n.customerId && n.customerId !== this.customerId)) {
          this.loading.set(false);
          this.loadError.set("Clinical note ownership mismatch detected.");
          return;
        }
        const combinedLegacyAdditional = [n.plan, n.products].filter(v => !!(v && String(v).trim())).join("\n");
        this.notes = {
          chiefComplaint: n.chiefComplaint ?? "",
          history: n.history ?? n.subjective ?? "",
          objective: n.objective ?? "",
          allergiesReaction: n.allergiesReaction ?? p?.allergies ?? "",
          assessment: n.assessment ?? "",
          treatment: n.treatment ?? "",
          additionalNotes: n.additionalNotes ?? combinedLegacyAdditional,
          followup: n.followup ?? "",
          therapistInitials: n.therapistInitials ?? "",
        };
      } else if (p?.allergies) {
        this.notes.allergiesReaction = p.allergies;
      }

      const validRows = (rows || []).filter(r =>
        (!r.appointmentId || r.appointmentId === this.appointmentId)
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

      this.loading.set(false);
    });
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

  save(closeAfterSave: boolean): void {
    if (!this.appointmentId || !this.customerId) {
      this.saveError.set("Missing appointment or patient context.");
      return;
    }
    this.saving.set(true);
    this.saveError.set("");

    const notesPayload = {
      appointmentId: this.appointmentId,
      customerId: this.customerId,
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
      appointmentId: this.appointmentId,
      customerId: this.customerId,
      description: r.description ?? "",
      code: r.code ?? "",
      qty: Number(r.qty) || 0,
      unitPrice: Number(r.unitPrice) || 0,
    }));

    const saveNotes$ = this.http.post(`${environment.apiUrl}/appointments/${this.appointmentId}/notes`, notesPayload);
    const saveCharges$ = this.http.put<any[]>(`${environment.apiUrl}/appointments/${this.appointmentId}/charges`, sanitizedCharges);

    forkJoin([saveNotes$, saveCharges$]).subscribe({
      next: ([, updatedCharges]) => {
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
        this.snack.open("Visit notes saved.", "×", { duration: 2500 });
        if (closeAfterSave) {
          this.goBackToSchedule();
        }
      },
      error: e => {
        this.saving.set(false);
        this.saveError.set(e?.error?.message ?? "Could not save visit notes.");
      }
    });
  }

  goBackToSchedule(): void {
    this.router.navigate(["/schedule"]);
  }
}
