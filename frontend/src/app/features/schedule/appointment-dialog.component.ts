import { Component, OnInit, OnDestroy, Inject, signal } from "@angular/core";
import { CommonModule } from "@angular/common";
import { FormsModule, ReactiveFormsModule, FormBuilder, Validators, FormControl } from "@angular/forms";
import { MatDialogRef, MAT_DIALOG_DATA, MatDialogModule, MatDialog } from "@angular/material/dialog";
import { MatSnackBar, MatSnackBarModule } from "@angular/material/snack-bar";
import { HttpClient } from "@angular/common/http";
import { debounceTime, distinctUntilChanged, switchMap, of, forkJoin } from "rxjs";
import { catchError } from "rxjs/operators";
import { AppointmentService } from "../../core/services/appointment.service";
import { AdminService } from "../../core/services/admin.service";
import { BillingService } from "../../core/services/billing.service";
import { Resource, User, VisitType, VisitStatus, Customer, Location, ChargeCode, DiscountCode } from "../../shared/models/admin.model";
import { Appointment } from "../../shared/models/appointment.model";
import { localDateStr } from "../../shared/utils/date.utils";
import { printHtmlDocument } from "../../shared/utils/print.util";
import { environment } from "../../../environments/environment";
import { ChargeCodePickerDialogComponent } from "../../shared/components/charge-code-picker-dialog.component";

// ═══════════════════════════════════════════════════════════════
// MAIN APPOINTMENT DIALOG
// ═══════════════════════════════════════════════════════════════
@Component({
  selector: "app-appointment-dialog",
  standalone: true,
  imports: [CommonModule, FormsModule, ReactiveFormsModule, MatDialogModule, MatSnackBarModule],
  template: `
    <div class="appt-modal">
      <div class="modal-header">
        <div style="display:flex;align-items:baseline;gap:12px;flex-wrap:wrap;">
          <h3>{{ data.appointment ? "Edit Appointment" : "New Appointment" }}</h3>
          @if (data.appointment && headerCustomer()) {
            <span style="font-size:14px;color:var(--ink-mid);font-weight:500;">
              {{ formatCustomerName(headerCustomer()) }}
              @if (formatDob(headerCustomer())) {
                <span style="color:var(--ink-light);">· DOB {{ formatDob(headerCustomer()) }}</span>
              }
            </span>
          }
        </div>
        <button class="close-btn" (click)="cancel()">✕</button>
      </div>
      <div class="modal-body">
        <form [formGroup]="form">
          <div class="g2">

            <!-- Date — now first in the grid, swapped with Resource/Staff -->
            <div class="form-group">
              <label class="form-label">Date *</label>
              <input type="date" class="form-control" formControlName="apptDate" (change)="onDateOrResourceChange()"/>
            </div>

            <!-- Location — search box -->
            <div class="form-group">
              <label class="form-label">Location *</label>
              <div style="position:relative;">
                <input class="form-control" [formControl]="locationSearch"
                       placeholder="Search location…" autocomplete="off"
                       (focus)="onLocFocus()"
                       (blur)="onLocBlur()"/>
                @if (showLocDrop() && locationResults().length) {
                  <div class="ac-dropdown">
                    @for (loc of locationResults(); track loc.id) {
                      <div class="ac-item" (mousedown)="selectLocation(loc)">{{ loc.name }}</div>
                    }
                  </div>
                }
              </div>
            </div>

            <!-- Customer autocomplete -->
            <div class="form-group gfull">
              <label class="form-label">Customer *</label>
              <div style="position:relative;">
                <input class="form-control" [formControl]="customerSearch"
                       placeholder="Type name, phone, email, or DOB (YYYY-MM-DD)…"
                       autocomplete="off"
                       [readonly]="!!data.appointment"
                       [style.background]="data.appointment ? 'var(--stone)' : ''"
                       [style.cursor]="data.appointment ? 'not-allowed' : ''"
                       [title]="data.appointment ? 'Patient cannot be changed once appointment is saved' : ''"
                       (focus)="onCustFocus()"
                       (blur)="onCustomerBlur()"/>
                @if (!data.appointment && showCustomerDrop() && customerResults().length) {
                  <div class="ac-dropdown">
                    @for (c of customerResults(); track c.id) {
                      <div class="ac-item" (mousedown)="selectCustomer(c)">
                        <strong>{{ c.lastName }}, {{ c.firstName }}</strong>
                        <span class="ac-sub">{{ c.phone }} {{ c.email }}</span>
                      </div>
                    }
                  </div>
                }
              </div>
              @if (selectedCustomer()?.allergies) {
                <div class="allergy-alert">⚠ Allergies/Notes: {{ selectedCustomer()!.allergies }}</div>
              }
            </div>

            <!-- Assigned Staff -->
            <div class="form-group">
              <label class="form-label">Assigned Staff</label>
              <select class="form-control" formControlName="staffId">
                <option [ngValue]="null">— No specific staff —</option>
                @for (s of (data.allStaff || data.activeStaff || []); track s.id) {
                  <option [ngValue]="s.id" [disabled]="!s.active"
                          [style.color]="s.active ? '' : 'var(--ink-light)'"
                          [style.fontStyle]="s.active ? '' : 'italic'">
                    {{ s.firstName }} {{ s.lastName }}{{ s.active ? "" : " (Inactive)" }}
                  </option>
                }
              </select>
            </div>

            <!-- Resource / Staff -->
            <div class="form-group">
              <label class="form-label">Resource / Staff *
                @if (resourceTypeTag()) {
                  <span style="display:inline-block;margin-left:6px;font-size:10px;font-weight:700;padding:2px 7px;border-radius:10px;background:var(--jade-mist);color:var(--jade);">{{ resourceTypeTag() }}</span>
                }
              </label>
              <select class="form-control" formControlName="resourceKey" (change)="onResourceChange(); onDateOrResourceChange()">
                <option value="">— Select resource or staff —</option>
                <optgroup label="🏠 Resources">
                  @for (r of data.activeResources || []; track r.id) {
                    <option [value]="'RES_' + r.id">{{ r.name }}</option>
                  }
                </optgroup>
                <optgroup label="👤 Staff">
                  @for (s of data.activeStaff || []; track s.id) {
                    <option [value]="'STAFF_' + s.id">{{ s.firstName }} {{ s.lastName }}</option>
                  }
                </optgroup>
              </select>
            </div>

            <!-- Start time -->
            <div class="form-group">
              <label class="form-label">Start Time *</label>
              <input type="time" class="form-control" formControlName="startTime" (change)="syncEndTime()"/>
            </div>

            <!-- End time -->
            <div class="form-group">
              <label class="form-label">End Time</label>
              <input type="time" class="form-control" formControlName="endTime"/>
            </div>

            <!-- Appt Type — search box -->
            <div class="form-group">
              <label class="form-label">Appt Type *</label>
              <div style="position:relative;">
                <input class="form-control" [formControl]="visitTypeSearch"
                       placeholder="Search appt type…" autocomplete="off"
                       (focus)="showVtDrop.set(true)"
                       (blur)="onVtBlur()"/>
                @if (showVtDrop() && visitTypeResults().length) {
                  <div class="ac-dropdown">
                    @for (vt of visitTypeResults(); track vt.id) {
                      <div class="ac-item" (mousedown)="selectVisitType(vt)">
                        {{ vt.name }} <span class="ac-sub">{{ vt.durationMin }}min · {{ vt.defaultPrice | currency }}</span>
                      </div>
                    }
                  </div>
                }
              </div>
            </div>

            <!-- Appt Status — search box -->
            <div class="form-group">
              <label class="form-label">Appt Status *</label>
              <div style="position:relative;">
                <input class="form-control" [formControl]="visitStatusSearch"
                       placeholder="Search status…" autocomplete="off"
                       (focus)="showVsDrop.set(true)"
                       (blur)="onVsBlur()"/>
                @if (showVsDrop() && visitStatusResults().length) {
                  <div class="ac-dropdown">
                    @for (vs of visitStatusResults(); track vs.id) {
                      <div class="ac-item" (mousedown)="selectVisitStatus(vs)">
                        <span [style.color]="vs.colorHex">● </span>{{ vs.name }}
                      </div>
                    }
                  </div>
                }
              </div>
            </div>

            <!-- Charge amount + Collect Payment (replaces the old Duration field slot) -->
            <div class="form-group">
              <label class="form-label">Charge Amount ($)</label>
              <input type="number" class="form-control" formControlName="chargeAmount" step="0.01" min="0"/>
            </div>

            <div class="form-group">
              <label class="form-label">&nbsp;</label>
              <button class="btn btn-sm" type="button" (click)="collectPayment()"
                      [disabled]="saving()"
                      [class.btn-gold]="!paidAmount()"
                      [class.btn-success-solid]="!!paidAmount()"
                      style="width:100%;justify-content:center;">
                @if (paidAmount()) {
                  ✓ Paid {{ paidAmount() | currency }}
                } @else {
                  💳 Collect Payment
                }
              </button>
            </div>

            <!-- Notes -->
            <div class="form-group gfull">
              <label class="form-label">Appointment Notes</label>
              <textarea class="form-control" formControlName="notes" rows="2"></textarea>
            </div>
          </div>

        </form>
      </div>

      <div class="modal-footer">
        <div style="flex:1;"></div>
        @if (data.appointment) {
          <button class="btn btn-outline btn-sm" type="button" (click)="openLogs()">📋 Logs</button>
          <button class="btn btn-outline btn-sm" type="button" (click)="openVisitNotes()">📝 Visit Notes</button>
          <button class="btn btn-outline btn-sm" type="button" (click)="openAllVisits()">👁 All Visits</button>
        }
        <button class="btn btn-primary" type="button" (click)="save()"
                [disabled]="saving() || checking()">
          {{ saving() ? "Saving…" : checking() ? "Checking…" : "Save Appointment" }}
        </button>
        <button class="btn btn-ghost" type="button" (click)="cancel()">Cancel</button>
      </div>
    </div>
  `,
  styles: [`
    .appt-modal { display:flex;flex-direction:column;max-height:90vh; }
    .modal-header { padding:11px 24px 8px;border-bottom:1px solid var(--stone-mid);display:flex;align-items:center;justify-content:space-between;flex-shrink:0; }
    .modal-header h3 { font-family:var(--font-display);font-size:22px;color:var(--jade); }
    .modal-body { padding:20px 24px;overflow-y:auto;flex:1; }
    .modal-footer { padding:14px 24px;border-top:1px solid var(--stone-mid);display:flex;align-items:center;gap:8px;flex-shrink:0; }
    .allergy-alert { display:flex;align-items:center;gap:8px;background:#fef0d8;border:1px solid #f5c87a;border-radius:var(--radius);padding:7px 12px;font-size:12px;color:#7a4800;margin-top:6px; }
    .btn-success-solid { background:var(--success);color:#fff;border-color:var(--success); }
    .btn-success-solid:hover { opacity:.9; }
    .ac-dropdown { position:absolute;top:100%;left:0;right:0;background:var(--white);border:1.5px solid var(--jade-light);border-radius:var(--radius);box-shadow:var(--shadow-md);z-index:200;max-height:220px;overflow-y:auto; }
    .ac-item { padding:9px 14px;cursor:pointer;font-size:13px;border-bottom:1px solid var(--stone-mid); }
    .ac-item:hover { background:var(--jade-mist); }
    .ac-item:last-child { border-bottom:none; }
    .ac-sub { font-size:11px;color:var(--ink-light);margin-left:8px; }

    /* Tighter vertical rhythm inside this dialog only (scoped via Angular
       component style encapsulation — does not affect .form-group/.g2
       anywhere else in the app). Reduces row spacing by ~2px each. */
    .appt-modal .form-group { gap: 3px; }
    .appt-modal .g2 { row-gap: 12px; }
    .appt-modal .g3 { row-gap: 12px; }
  `]
})
export class AppointmentDialogComponent implements OnInit {
  form = this.fb.group({
    resourceKey: [""],
    staffId: [null as number | null],
    customerId: [null as number | null, Validators.required],
    apptDate: ["", Validators.required],
    startTime: ["09:00", Validators.required],
    endTime: ["10:00", Validators.required],
    visitTypeId: [null as number | null, Validators.required],
    visitStatusId: [null as number | null, Validators.required],
    durationMin: [60],
    chargeAmount: [0],
    notes: [""],
  });

  // Customer autocomplete — uses debounce for speed
  customerSearch = new FormControl("");
  customerResults = signal<Customer[]>([]);
  selectedCustomer = signal<Customer | null>(null);
  headerCustomer = signal<Customer | null>(null); // full record incl. DOB, for the header display only
  showCustomerDrop = signal(false);

  // Location search
  locationSearch = new FormControl("");
  locationResults = signal<Location[]>([]);
  showLocDrop = signal(false);
  selectedLocationId: number | null = null;
  locationManuallySet = false; // becomes true once user manually picks/clears a location
  selectedLocationName = signal("");

  // Appt Type search
  visitTypeSearch = new FormControl("");
  visitTypeResults = signal<VisitType[]>([]);
  showVtDrop = signal(false);
  selectedVisitTypeName = signal("");
  _allLocations: Location[] = [];
  allVisitTypes: VisitType[] = [];

  // Appt Status search
  visitStatusSearch = new FormControl("");
  visitStatusResults = signal<VisitStatus[]>([]);
  showVsDrop = signal(false);
  selectedStatusName = signal("");
  allVisitStatuses: VisitStatus[] = [];

  saving = signal(false);
  checking = signal(false);
  paidAmount = signal<number | null>(null); // tracks whether payment was collected this session
  private pendingPayload: any = null;  // stored when user sees warning and hits "Book Anyway"

  resourceTypeTag = signal("");

  constructor(
    @Inject(MAT_DIALOG_DATA) public data: any,
    private dialogRef: MatDialogRef<AppointmentDialogComponent>,
    private apptSvc: AppointmentService,
    private adminSvc: AdminService,
    private dialog: MatDialog,
    private fb: FormBuilder,
    private snack: MatSnackBar,
    private http: HttpClient
  ) { }

  ngOnInit() {
    this.loadLookups();
    this.setupSearches();
  }

  private loadLookups() {
    forkJoin({
      locations: this.adminSvc.getLocations(),
      visitTypes: this.adminSvc.getVisitTypes(),
      statuses: this.adminSvc.getVisitStatuses(),
    }).subscribe(({ locations, visitTypes, statuses }) => {
      this._allLocations = locations;
      this.locationResults.set(locations);
      this.allVisitTypes = visitTypes;
      this.allVisitStatuses = statuses;
      this.visitTypeResults.set(visitTypes);
      this.visitStatusResults.set(statuses);

      if (this.data.appointment) this.patchFromAppointment();
      else this.patchDefaults(statuses, locations);
    });
  }

  private setupSearches() {
    // Customer search with 250ms debounce — instant lookup on 1+ chars or empty focus (active patients only)
    this.customerSearch.valueChanges.pipe(
      debounceTime(250),
      distinctUntilChanged(),
      switchMap(q => this.http.get<Customer[]>(`${environment.apiUrl}/customers?activeOnly=true&q=${encodeURIComponent(q || '')}`))
    ).subscribe(r => {
      const active = r.filter(c => c.active);
      this.customerResults.set(active);
      if (active.length) this.showCustomerDrop.set(true);
    });

    // Location filter — instant from loaded list
    this.locationSearch.valueChanges.subscribe(q => {
      const locs = this._allLocations;
      if (!q) {
        this.locationResults.set(locs);
        return;
      }
      this.locationResults.set(
        locs.filter((l: Location) => l.name.toLowerCase().includes((q || "").toLowerCase()))
      );
      this.showLocDrop.set(true);
    });

    // Visit type filter — instant from loaded list
    this.visitTypeSearch.valueChanges.subscribe(q => {
      this.visitTypeResults.set(
        !q ? this.allVisitTypes
          : this.allVisitTypes.filter(v => v.name.toLowerCase().includes((q || "").toLowerCase()))
      );
    });

    // Visit status filter — instant
    this.visitStatusSearch.valueChanges.subscribe(q => {
      this.visitStatusResults.set(
        !q ? this.allVisitStatuses
          : this.allVisitStatuses.filter(s => s.name.toLowerCase().includes((q || "").toLowerCase()))
      );
    });
  }

  private patchDefaults(statuses: VisitStatus[], locations: Location[]) {
    const date = this.data.defaultDate ?? localDateStr();
    const time = this.data.defaultTime ?? "09:00";
    const end = this.addMinutes(time, 60);
    const first = statuses.length ? statuses[0] : null;

    this.form.patchValue({
      apptDate: date, startTime: time, endTime: end,
      visitStatusId: first?.id ?? null
    });
    if (first) { this.visitStatusSearch.setValue(first.name, { emitEvent: false }); this.selectedStatusName.set(first.name); }

    if (this.data.resourceId) {
      this.form.patchValue({ resourceKey: "RES_" + this.data.resourceId });
      this.resourceTypeTag.set("Room");
    } else if (this.data.staffId) {
      this.form.patchValue({ resourceKey: "STAFF_" + this.data.staffId, staffId: this.data.staffId });
      this.resourceTypeTag.set("Staff");
    }

    // Auto-populate Location based on the resource's working-hours config
    // for this date, falling back to the resource/staff's profile location
    if (this.data.resourceId || this.data.staffId) {
      this.onDateOrResourceChange();
    }
  }

  /**
   * Formats a customer's name as "LastName, FirstName" for the modal
   * header. NOTE: the requirement also asked for a middle initial
   * ("LastName, First Name, Middle initial"), but no middle name/initial
   * field exists anywhere in this system — not in the database schema,
   * the backend Customer entity, or the frontend Customer model. There is
   * no data to display. Once a middle name field is added to the
   * customer record, extend this method to include it.
   */
  formatCustomerName(c: Customer | null): string {
    if (!c) return "";
    return `${c.lastName}, ${c.firstName}`;
  }

  formatDob(c: Customer | null): string {
    if (!c?.dob) return "";
    const d = new Date(c.dob + "T00:00:00");
    return d.toLocaleDateString("en-US", { year: "numeric", month: "short", day: "numeric" });
  }

  private patchFromAppointment() {
    const a = this.data.appointment as Appointment;
    if (a.resourceId) { this.form.patchValue({ resourceKey: "RES_" + a.resourceId }); this.resourceTypeTag.set("Room"); }
    else if (a.staffResourceId) { this.form.patchValue({ resourceKey: "STAFF_" + a.staffResourceId }); this.resourceTypeTag.set("Staff"); }

    this.form.patchValue({
      staffId: a.staffId ?? null,
      customerId: a.customerId,
      apptDate: a.apptDate ?? "",
      startTime: (a.startTime ?? "09:00").substring(0, 5),
      endTime: (a.endTime ?? "10:00").substring(0, 5),
      visitTypeId: a.visitTypeId ?? null,
      visitStatusId: a.visitStatusId ?? null,
      durationMin: a.durationMin ?? 60,
      chargeAmount: a.chargeAmount ?? 0,
      notes: a.notes ?? "",
    });

    // Load any payment already collected for this appointment
    this.http.get<any>(`${environment.apiUrl}/appointments/${a.id}/payment`)
      .subscribe({
        next: p => { if (p?.amount) this.paidAmount.set(Number(p.amount)); },
        error: () => { /* 204 No Content = no payment, leave paidAmount null */ }
      });

    if (a.customerFullName) {
      this.customerSearch.setValue(a.customerFullName, { emitEvent: false });
      this.selectedCustomer.set({ id: a.customerId } as any);
      // Fetch the full customer record (name parts + DOB) for the header
      // display next to "Edit Appointment" — the appointment payload only
      // carries customerFullName as a single pre-joined string, not DOB.
      if (a.customerId) {
        this.adminSvc.getCustomer(a.customerId).subscribe({
          next: c => this.headerCustomer.set(c),
          error: () => this.headerCustomer.set(null),
        });
      }
    }
    this.customerSearch.disable({ emitEvent: false });

    // Set search display values
    if (a.visitTypeName) { this.visitTypeSearch.setValue(a.visitTypeName, { emitEvent: false }); this.selectedVisitTypeName.set(a.visitTypeName); }
    if (a.visitStatusName) { this.visitStatusSearch.setValue(a.visitStatusName, { emitEvent: false }); this.selectedStatusName.set(a.visitStatusName); }

    // Set location display — lookup from loaded locations
    if (a.locationId) {
      this.selectedLocationId = a.locationId;
      // Use loaded locations from forkJoin — more reliable than data.locations
      const loc = this._allLocations.find((l: Location) => l.id === a.locationId);
      if (loc) { this.locationSearch.setValue(loc.name, { emitEvent: false }); this.selectedLocationName.set(loc.name); }
    }
  }

  // ── Location search ───────────────────────────────────────────
  onLocFocus() { this.locationResults.set(this._allLocations); this.showLocDrop.set(true); }
  onLocBlur() { setTimeout(() => this.showLocDrop.set(false), 200); }
  selectLocation(loc: Location) {
    this.selectedLocationId = loc.id;
    this.selectedLocationName.set(loc.name);
    this.locationSearch.setValue(loc.name, { emitEvent: false });
    this.showLocDrop.set(false);
    this.locationManuallySet = true; // user has taken control — stop auto-populating
  }
  clearLocation() {
    this.selectedLocationId = null;
    this.selectedLocationName.set("");
    this.locationSearch.setValue("", { emitEvent: false });
    this.locationManuallySet = true;
  }

  // ── Visit type search ─────────────────────────────────────────
  onVtBlur() { setTimeout(() => this.showVtDrop.set(false), 200); }
  selectVisitType(vt: VisitType) {
    this.form.patchValue({ visitTypeId: vt.id, durationMin: vt.durationMin, chargeAmount: vt.defaultPrice });
    this.visitTypeSearch.setValue(vt.name, { emitEvent: false });
    this.selectedVisitTypeName.set(vt.name);
    this.showVtDrop.set(false);
    this.syncEndFromDuration();
  }
  clearVisitType() {
    this.form.patchValue({ visitTypeId: null });
    this.visitTypeSearch.setValue("", { emitEvent: false });
    this.selectedVisitTypeName.set("");
    this.visitTypeResults.set(this.allVisitTypes);
  }

  // ── Visit status search ───────────────────────────────────────
  onVsBlur() { setTimeout(() => this.showVsDrop.set(false), 200); }
  selectVisitStatus(vs: VisitStatus) {
    this.form.patchValue({ visitStatusId: vs.id });
    this.visitStatusSearch.setValue(vs.name, { emitEvent: false });
    this.selectedStatusName.set(vs.name);
    this.showVsDrop.set(false);
  }
  clearStatus() {
    this.form.patchValue({ visitStatusId: null });
    this.visitStatusSearch.setValue("", { emitEvent: false });
    this.selectedStatusName.set("");
    this.visitStatusResults.set(this.allVisitStatuses);
  }

  // ── Resource / staff ─────────────────────────────────────────
  onResourceChange() {
    const key = this.form.value.resourceKey ?? "";
    if (!key) { this.resourceTypeTag.set(""); return; }
    const idx = key.indexOf("_"), type = key.substring(0, idx), id = Number(key.substring(idx + 1));
    if (type === "STAFF") { this.resourceTypeTag.set("Staff"); this.form.patchValue({ staffId: id }); }
    else { this.resourceTypeTag.set("Room"); }
  }

  /**
   * Auto-populates the Location field based on the selected Resource/Staff's
   * working-hours configuration for the chosen appointment date:
   *   1. Fetch /api/resource-schedules for the selected entity
   *   2. Find the row matching the date's day-of-week AND within the row's
   *      effective date range (startDate/endDate)
   *   3. If found and it has a location, use that
   *   4. Otherwise, fall back to the Resource/Staff's profile locationId
   * Only runs automatically when the user hasn't manually picked a
   * location themselves (locationManuallySet) — once they touch the
   * Location field directly, auto-population stops overriding their choice.
   */
  onDateOrResourceChange() {
    if (this.locationManuallySet) return;

    const key = this.form.value.resourceKey ?? "";
    const date = this.form.value.apptDate;
    if (!key || !date) return;

    const idx = key.indexOf("_");
    const type = key.substring(0, idx);
    const id = Number(key.substring(idx + 1));
    const entityType = type === "STAFF" ? "STAFF" : "RESOURCE";

    this.http.get<any[]>(`${environment.apiUrl}/resource-schedules?entityType=${entityType}&entityId=${id}`)
      .pipe(catchError(() => of([] as any[])))
      .subscribe(schedules => {
        const d = new Date(date + "T00:00:00");
        const dayName = ['SUNDAY', 'MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY'][d.getDay()];

        const match = (schedules ?? []).find((s: any) => {
          if (!s.open || s.dayOfWeek?.toUpperCase() !== dayName) return false;
          if (s.startDate && date < s.startDate) return false;
          if (s.endDate && date > s.endDate) return false;
          return true;
        });

        if (match?.locationId) {
          this.applyAutoLocation(match.locationId, match.locationName);
        } else {
          // No schedule entry (or no location on it) for this day —
          // fall back to the Resource/Staff's profile default location
          const profileLocId = type === "STAFF"
            ? (this.data.allStaff ?? this.data.activeStaff ?? []).find((s: any) => s.id === id)?.locationId
            : (this.data.activeResources ?? []).find((r: any) => r.id === id)?.locationId;

          if (profileLocId) {
            const loc = this._allLocations.find(l => l.id === profileLocId);
            if (loc) this.applyAutoLocation(loc.id, loc.name);
          }
        }
      });
  }

  private applyAutoLocation(locationId: number, locationName: string) {
    this.selectedLocationId = locationId;
    this.selectedLocationName.set(locationName);
    this.locationSearch.setValue(locationName, { emitEvent: false });
  }

  // ── Customer ──────────────────────────────────────────────────
  onCustFocus() {
    if (this.data.appointment) return;
    this.showCustomerDrop.set(true);
    this.http.get<Customer[]>(`${environment.apiUrl}/customers?activeOnly=true&q=${encodeURIComponent(this.customerSearch.value || '')}`)
      .subscribe(r => this.customerResults.set(r.filter(c => c.active)));
  }
  onCustomerBlur() { setTimeout(() => this.showCustomerDrop.set(false), 200); }
  selectCustomer(c: Customer) {
    if (this.data.appointment || !c.active) return;
    this.selectedCustomer.set(c);
    this.customerSearch.setValue(c.lastName + ", " + c.firstName, { emitEvent: false });
    this.form.patchValue({ customerId: c.id });
    this.showCustomerDrop.set(false);
    this.customerResults.set([]);
  }

  // ── Time helpers ──────────────────────────────────────────────
  syncEndTime() {
    this.form.patchValue({ endTime: this.addMinutes(this.form.value.startTime ?? "09:00", this.form.value.durationMin ?? 60) }, { emitEvent: false });
  }
  syncEndFromDuration() {
    this.form.patchValue({ endTime: this.addMinutes(this.form.value.startTime ?? "09:00", Number(this.form.value.durationMin ?? 60)) }, { emitEvent: false });
  }
  private addMinutes(time: string, mins: number): string {
    const [h, m] = time.substring(0, 5).split(":").map(Number);
    const total = h * 60 + m + mins;
    return String(Math.floor(total / 60) % 24).padStart(2, "0") + ":" + String(total % 60).padStart(2, "0");
  }

  cancel() { this.dialogRef.close(false); }

  // ── Unified pattern for all sub-screens (Visit Notes, All Visits, Logs, Collect Payment) ──
  // 1. Validate + save the appointment (create or update) — same as the Save button
  // 2. Show "Appointment saved. Opening <X>…" message
  // 3. Close THIS dialog
  // 4. After a short delay (lets the CDK overlay tear down cleanly — fixes the
  //    "renders at bottom of page" bug), open the target dialog CENTERED
  //
  // This guarantees: (a) no data loss — every popup saves first,
  // (b) consistent centered positioning for every popup.

  /**
   * Collect Payment now lives inline (replacing the old Charge Amount input
   * slot) instead of in the footer. It saves the appointment first (so the
   * charge amount and other in-progress edits aren't lost), but — unlike
   * Visit Notes/Logs — does NOT close this dialog, since Collect Payment is
   * a quick action the user expects to return from immediately.
   */
  /**
   * Collect Payment uses the SAME close-then-reopen-centered pattern as
   * Visit Notes / Logs / All Visits — this is the pattern that reliably
   * fixed the "renders at bottom of page" bug previously. Opening
   * QuickPayDialogComponent ON TOP of this dialog (without closing it
   * first) reintroduces that exact bug, so we don't do that anymore.
   *
   * Since closing this dialog loses the in-memory "Paid $xx.xx" button
   * state, we reopen THIS SAME appointment dialog after QuickPay closes,
   * now with the freshly-saved appointment data and paidAmount carried
   * forward — so the button correctly shows "Paid $xx.xx" once the
   * dialog reappears.
   */
  collectPayment() {
    if (!this.validateRequiredFields()) {
      this.snack.open("Please complete required fields before collecting payment.", "×", { duration: 3500 });
      return;
    }
    const payload = this.buildPayload();
    payload.allowDoubleBook = true;
    payload.allowOutsideHours = true;
    this.saving.set(true);

    const req = this.data.appointment
      ? this.apptSvc.update(this.data.appointment.id, payload)
      : this.apptSvc.create(payload);

    req.subscribe({
      next: (appt: Appointment) => {
        this.saving.set(false);
        this.snack.open("Appointment saved. Opening Collect Payment…", "×", { duration: 2000 });
        (document.activeElement as HTMLElement)?.blur();
        this.dialogRef.close(true); // true = schedule should refresh

        setTimeout(() => {
          const payRef = this.dialog.open(QuickPayDialogComponent, {
            width: "920px",
            maxWidth: "96vw",
            data: {
              appointment: appt,
              paidAmount: this.paidAmount(),
              locations: this.data.locations ?? [],
              activeResources: this.data.activeResources ?? [],
            },
            disableClose: false,
          });

          payRef.afterClosed().subscribe(result => {
            // Reopen the appointment dialog with fresh data so the user
            // lands back where they were, now showing "Paid $xx.xx" if
            // a payment was posted.
            setTimeout(() => {
              const reopened = this.dialog.open(AppointmentDialogComponent, {
                width: "720px",
                data: { ...this.data, appointment: appt },
                disableClose: true,
              });
              if (result?.paid) {
                // Give the freshly-opened instance its paid state —
                // safe because afterOpened fires after construction.
                reopened.componentInstance.paidAmount.set(result.amount);
                if (this.data.refreshSchedule) this.data.refreshSchedule();
              }
            }, 200);
          });
        }, 200);
      },
      error: e => {
        this.saving.set(false);
        this.snack.open(e.error?.message ?? "Could not save appointment.", "×", { duration: 5000 });
      }
    });
  }

  openAllVisits() {
    if (!this.data.appointment?.customerId && !this.selectedCustomer()?.id) {
      this.snack.open("Select a customer first.", "×", { duration: 3000 });
      return;
    }
    this.saveThenOpen("All Visits", appt => {
      this.dialog.open(AllVisitsDialogComponent, {
        width: "860px",
        maxHeight: "90vh",
        data: {
          customerId: appt.customerId,
          customerFullName: appt.customerFullName,
          currentApptId: appt.id,
        }
      });
    });
  }

  openVisitNotes() {
    this.saveThenOpen("Visit Notes", appt => {
      const ref = this.dialog.open(VisitNotesDialogComponent, {
        width: "820px",
        maxHeight: "90vh",
        data: {
          appointmentId: appt.id,
          customerFullName: appt.customerFullName,
          apptDate: appt.apptDate,
        },
        disableClose: true,
      });

      ref.afterClosed().subscribe(saved => {
        setTimeout(() => {
          if (saved) {
            this.apptSvc.get(appt.id).subscribe(updatedAppt => {
              console.log("Reopening AppointmentDialogComponent with updatedAppt:", updatedAppt);
              this.dialog.open(AppointmentDialogComponent, {
                width: "720px",
                data: { ...this.data, appointment: updatedAppt },
                disableClose: true,
              });
              if (this.data.refreshSchedule) this.data.refreshSchedule();
            });
          } else {
            this.dialog.open(AppointmentDialogComponent, {
              width: "720px",
              data: { ...this.data, appointment: appt },
              disableClose: true,
            });
          }
        }, 200);
      });
    });
  }

  openLogs() {
    if (!this.data.appointment?.id) return;
    this.dialog.open(AuditLogsDialogComponent, {
      width: "780px",
      maxHeight: "82vh",
      data: {
        entityType: "APPOINTMENT",
        entityId: this.data.appointment.id,
        title: "Appointment Audit Log",
        appointment: this.data.appointment
      },
    });
  }

  /**
   * Validates and saves the appointment (create or update), then closes this
   * dialog and opens the target dialog centered after a short delay.
   * If the form is invalid or save fails, the target dialog is NOT opened
   * and the appointment dialog stays open so the user can fix the issue.
   */
  /**
   * Validates both the Angular reactive form AND the standalone Location
   * field (selectedLocationId isn't part of the form group since it's
   * driven by a custom search box, not a plain formControl).
   * Returns true if everything required is filled in.
   */
  private validateRequiredFields(): boolean {
    let ok = true;
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      ok = false;
    }
    if (!this.selectedLocationId) {
      this.snack.open("Location is required.", "×", { duration: 3500 });
      ok = false;
    }
    return ok;
  }

  private saveThenOpen(targetName: string, openFn: (appt: Appointment) => void) {
    if (!this.validateRequiredFields()) {
      this.snack.open(`Please complete required fields before opening ${targetName}.`, "×", { duration: 3500 });
      return;
    }

    const payload = this.buildPayload();
    this.saving.set(true);

    // Skip availability re-check here — if the user already passed it via Save,
    // or hasn't changed anything that affects scheduling, just persist current values.
    // Use allowDoubleBook/allowOutsideHours = true to avoid blocking navigation
    // to sub-screens on pre-existing (already-saved) conflicts.
    payload.allowDoubleBook = true;
    payload.allowOutsideHours = true;

    const req = this.data.appointment
      ? this.apptSvc.update(this.data.appointment.id, payload)
      : this.apptSvc.create(payload);

    req.subscribe({
      next: (appt: Appointment) => {
        this.saving.set(false);
        this.snack.open(`Appointment saved. Opening ${targetName}…`, "×", { duration: 2000 });
        (document.activeElement as HTMLElement)?.blur();
        this.dialogRef.close(true); // true = schedule should refresh
        setTimeout(() => openFn(appt), 200);
      },
      error: e => {
        this.saving.set(false);
        this.snack.open(e.error?.message ?? "Could not save appointment.", "×", { duration: 5000 });
      }
    });
  }

  /** Extracts the current form values into an AppointmentRequest payload. */
  private buildPayload(): any {
    const val = this.form.getRawValue();
    const key = val.resourceKey ?? "";
    const idx = key.indexOf("_"), type = key.substring(0, idx), id = Number(key.substring(idx + 1));

    const payload: any = {
      customerId: val.customerId,
      locationId: this.selectedLocationId,
      staffId: val.staffId,
      visitTypeId: val.visitTypeId,
      visitStatusId: val.visitStatusId,
      apptDate: val.apptDate,
      startTime: val.startTime,
      endTime: val.endTime,
      durationMin: val.durationMin,
      chargeAmount: val.chargeAmount,
      notes: val.notes,
      excludeAppointmentId: this.data.appointment?.id ?? null,
      allowDoubleBook: false,
      allowOutsideHours: false,
    };
    if (type === "RES") payload.resourceId = id;
    if (type === "STAFF") payload.staffResourceId = id;
    return payload;
  }

  // ── Save with double-booking + outside-hours warnings ─────────
  save() {
    if (!this.validateRequiredFields()) return;
    const payload = this.buildPayload();
    this.pendingPayload = payload;
    this.checking.set(true);

    this.apptSvc.checkAvailability(payload).subscribe({
      next: conflict => {
        this.checking.set(false);
        if (!conflict.available) {
          const icons: Record<string, string> = {
            DOUBLE_BOOK: "⚠ Double Booking",
            OUTSIDE_HOURS: "⚠ Outside Working Hours",
            SAME_PATIENT_SAME_DAY: "⚠ Existing Appointment Today",
          };
          const label = icons[conflict.conflictType ?? ""] ?? "⚠ Warning";

          if (conflict.overridable) {
            const msg = `${label}: ${conflict.reason}` +
              (conflict.conflictingCustomerName
                ? ` (${conflict.conflictingCustomerName} at ${conflict.startTime ?? ""})`
                : "");

            const snackRef = this.snack.open(msg, "Book Anyway", { duration: 10000 });
            snackRef.onAction().subscribe(() => {
              this.proceedAnyway();
            });
          } else {
            this.snack.open(conflict.reason ?? "This slot is not available.", "×", { duration: 5000 });
          }
          return;
        }
        this.doSave(payload);
      },
      error: e => {
        this.checking.set(false);
        this.snack.open(
          e.error?.message ?? "Could not check availability. Please try again.",
          "×", { duration: 5000 }
        );
      }
    });
  }

  proceedAnyway() {
    if (!this.pendingPayload) return;
    this.pendingPayload.allowDoubleBook = true;
    this.pendingPayload.allowOutsideHours = true;
    this.doSave(this.pendingPayload);
  }

  private doSave(payload: any) {
    this.saving.set(true);
    const req = this.data.appointment
      ? this.apptSvc.update(this.data.appointment.id, payload)
      : this.apptSvc.create(payload);
    req.subscribe({
      next: (appt: any) => {
        this.saving.set(false);
        // If the status change auto-generated an invoice, show a special message
        if (appt?.invoiceJustCreated && appt?.invoiceNumber) {
          this.snack.open(
            `✅ Visit marked complete — Invoice ${appt.invoiceNumber} created automatically.`,
            "×", { duration: 5000 }
          );
        } else {
          this.snack.open("Appointment saved.", "×", { duration: 2500 });
        }
        this.dialogRef.close(true);
        if (this.data.refreshSchedule) {
          this.data.refreshSchedule();
        }
      },
      error: e => {
        this.saving.set(false);
        this.snack.open(e.error?.message ?? "Could not save.", "×", { duration: 5000 });
      }
    });
  }
}

// ═══════════════════════════════════════════════════════════════
// ALL VISITS DIALOG
// ═══════════════════════════════════════════════════════════════
@Component({
  selector: "app-all-visits-dialog",
  standalone: true,
  imports: [CommonModule, FormsModule, MatDialogModule],
  template: `
    <div class="appt-modal">
      <div class="modal-header">
        <h3>All Visits — {{ data.customerFullName }}</h3>
        <button class="close-btn" (click)="dialogRef.close()">✕</button>
      </div>
      <div class="modal-body">
        <div style="display:flex;gap:10px;flex-wrap:wrap;margin-bottom:16px;align-items:center;">
          <select class="form-control" [(ngModel)]="filter" (change)="applyFilter()" style="width:170px;">
            <option value="">All Visits</option>
            <option value="upcoming">Upcoming</option>
            <option value="past">Past</option>
            <option value="billable">Billable Only</option>
          </select>
          <input type="date" class="form-control" [(ngModel)]="fromDate" (change)="applyFilter()" style="width:150px;"/>
          <input type="date" class="form-control" [(ngModel)]="toDate" (change)="applyFilter()" style="width:150px;"/>
          <span style="margin-left:auto;font-size:12px;color:var(--ink-light);">{{ filtered().length }} visit(s)</span>
        </div>
        @if (loading()) {
          <div style="padding:32px;text-align:center;color:var(--ink-light);">Loading visits…</div>
        } @else {
          <div style="overflow-x:auto;">
            <table class="crm-table">
              <thead>
                <tr><th>Date</th><th>Time</th><th>Resource</th><th>Staff</th><th>Appt Type</th><th>Status</th><th>Charge</th><th>Invoice</th></tr>
              </thead>
              <tbody>
                @for (v of filtered(); track v.id) {
                  <tr [style.background]="v.id === data.currentApptId ? 'rgba(201,168,76,.1)' : ''">
                    <td>{{ v.apptDate | date:"mediumDate" }}</td>
                    <td>{{ v.startTime ? v.startTime.substring(0,5) : '' }} – {{ v.endTime ? v.endTime.substring(0,5) : '' }}</td>
                    <td>{{ v.resourceName || "—" }}</td>
                    <td>{{ v.staffName || "—" }}</td>
                    <td>{{ v.visitTypeName || "—" }}</td>
                    <td><span class="badge badge-info" style="font-size:11px;">{{ v.visitStatusName }}</span></td>
                    <td>{{ v.chargeAmount | currency }}</td>
                    <td>
                      @if (v.invoiceId) { <span class="badge badge-success">Invoiced</span> }
                      @else { <span class="badge badge-neutral">Unpaid</span> }
                    </td>
                  </tr>
                }
                @if (!filtered().length) {
                  <tr><td colspan="8" style="text-align:center;padding:24px;color:var(--ink-light);">No visits found.</td></tr>
                }
              </tbody>
            </table>
          </div>
        }
      </div>
      <div class="modal-footer" style="justify-content:flex-end;padding:14px 24px;border-top:1px solid var(--stone-mid);">
        <button class="btn btn-ghost" (click)="dialogRef.close()">Close</button>
      </div>
    </div>
  `,
  styles: [`.appt-modal{display:flex;flex-direction:column;max-height:90vh;} .modal-header{padding:18px 24px 14px;border-bottom:1px solid var(--stone-mid);display:flex;align-items:center;justify-content:space-between;} .modal-header h3{font-family:var(--font-display);font-size:20px;color:var(--jade);} .modal-body{padding:20px 24px;overflow-y:auto;flex:1;}`]
})
export class AllVisitsDialogComponent implements OnInit {
  visits = signal<Appointment[]>([]);
  loading = signal(true);
  filter = ""; fromDate = ""; toDate = "";
  today = localDateStr();
  filtered = signal<Appointment[]>([]);
  constructor(@Inject(MAT_DIALOG_DATA) public data: any, public dialogRef: MatDialogRef<AllVisitsDialogComponent>, private http: HttpClient) { }
  ngOnInit() {
    this.http.get<Appointment[]>(`${environment.apiUrl}/appointments/customer/${this.data.customerId}`)
      .subscribe({ next: v => { this.visits.set(v); this.loading.set(false); this.applyFilter(); }, error: () => this.loading.set(false) });
  }
  applyFilter() {
    let list = [...this.visits()];
    if (this.filter === "upcoming") list = list.filter(v => (v.apptDate ?? "") >= this.today);
    if (this.filter === "past") list = list.filter(v => (v.apptDate ?? "") < this.today);
    if (this.filter === "billable") list = list.filter(v => v.chargeAmount > 0);
    if (this.fromDate) list = list.filter(v => (v.apptDate ?? "") >= this.fromDate);
    if (this.toDate) list = list.filter(v => (v.apptDate ?? "") <= this.toDate);
    list.sort((a, b) => (b.apptDate ?? "").localeCompare(a.apptDate ?? ""));
    this.filtered.set(list);
  }
}

// ═══════════════════════════════════════════════════════════════
// VISIT NOTES DIALOG
// ═══════════════════════════════════════════════════════════════
@Component({
  selector: "app-visit-notes-dialog",
  standalone: true,
  imports: [CommonModule, FormsModule, MatDialogModule, MatSnackBarModule],
  template: `
    <div class="appt-modal">
      <div class="modal-header">
        <h3>Visit Notes</h3>
        <div style="font-size:12px;color:var(--ink-light);margin-left:12px;">{{ data.customerFullName }} — {{ data.apptDate | date:"mediumDate" }}</div>
        <button class="close-btn" (click)="dialogRef.close(false)">✕</button>
      </div>
      <div class="modal-body">
        <div class="notes-tabs">
          <div class="ntab" [class.active]="tab === 'soap'" (click)="tab = 'soap'">SOAP Notes</div>
          <div class="ntab" [class.active]="tab === 'treat'" (click)="tab = 'treat'">Treatment</div>
          <div class="ntab" [class.active]="tab === 'charges'" (click)="tab = 'charges'">Add'l Charges</div>
        </div>
        @if (tab === 'soap') {
          <div class="g2">
            <div class="form-group"><label class="form-label">S — Subjective</label><textarea class="form-control" [(ngModel)]="notes.subjective" rows="3" placeholder="What the patient reports…"></textarea></div>
            <div class="form-group"><label class="form-label">O — Objective</label><textarea class="form-control" [(ngModel)]="notes.objective" rows="3" placeholder="Therapist observations…"></textarea></div>
            <div class="form-group"><label class="form-label">A — Assessment</label><textarea class="form-control" [(ngModel)]="notes.assessment" rows="3"></textarea></div>
            <div class="form-group"><label class="form-label">P — Plan</label><textarea class="form-control" [(ngModel)]="notes.plan" rows="3"></textarea></div>
            <div class="form-group gfull"><label class="form-label">Chief Complaint</label><input class="form-control" [(ngModel)]="notes.chiefComplaint"/></div>
            <div class="form-group gfull"><label class="form-label">Follow-up</label><textarea class="form-control" [(ngModel)]="notes.followup" rows="2"></textarea></div>
          </div>
        }
        @if (tab === 'treat') {
          <div class="g2">
            <div class="form-group gfull"><label class="form-label">Treatment Provided</label><textarea class="form-control" [(ngModel)]="notes.treatment" rows="4"></textarea></div>
            <div class="form-group gfull"><label class="form-label">Products Used</label><textarea class="form-control" [(ngModel)]="notes.products" rows="3" placeholder="Oils, creams, equipment…"></textarea></div>
            <div class="form-group"><label class="form-label">Therapist Initials</label><input class="form-control" [(ngModel)]="notes.therapistInitials" placeholder="e.g. MJ"/></div>
          </div>
        }
        @if (tab === 'charges') {
          @if (visitTypeCharge) {
            <div style="display:flex;justify-content:space-between;align-items:center;padding:8px 12px;background:var(--jade-mist);border-radius:var(--radius);margin-bottom:10px;font-size:13px;">
              <span style="color:var(--jade);font-weight:600;">Base charge (Appt Type)</span>
              <span style="font-weight:700;">{{ visitTypeCharge.description }} — {{ visitTypeCharge.unitPrice | currency }}</span>
            </div>
          }
          <table style="width:100%;border-collapse:collapse;font-size:13px;">
            <thead><tr>
              <th style="padding:7px 10px;text-align:left;background:var(--stone);border-bottom:1px solid var(--stone-mid);">Description</th>
              <th style="padding:7px 10px;text-align:left;background:var(--stone);border-bottom:1px solid var(--stone-mid);">Code</th>
              <th style="padding:7px 10px;text-align:left;background:var(--stone);border-bottom:1px solid var(--stone-mid);width:78px;">Qty</th>
              <th style="padding:7px 10px;text-align:left;background:var(--stone);border-bottom:1px solid var(--stone-mid);width:100px;">Unit Fee</th>
              <th style="padding:7px 10px;text-align:left;background:var(--stone);border-bottom:1px solid var(--stone-mid);">Total</th>
              <th style="padding:7px 10px;background:var(--stone);border-bottom:1px solid var(--stone-mid);"></th>
            </tr></thead>
            <tbody>
              @for (row of charges; track $index; let i = $index) {
                <tr>
                  <td style="padding:6px 8px;"><input class="form-control" [(ngModel)]="row.description"/></td>
                  <td style="padding:6px 8px;">
                    <input class="form-control" [value]="row.code || '—'" readonly
                           title="Charge code from Charge Master"
                           style="max-width:100px;background:var(--stone);color:var(--ink-mid);cursor:default;"/>
                  </td>
                  <td style="padding:6px 8px;"><input type="text" inputmode="numeric" class="form-control" [(ngModel)]="row.qty" style="width:72px;"/></td>
                  <td style="padding:6px 8px;"><input type="text" inputmode="decimal" class="form-control" [(ngModel)]="row.unitPrice" style="width:92px;"/></td>
                  <td style="padding:6px 8px;font-weight:600;">{{ ((+row.qty || 0) * (+row.unitPrice || 0)) | currency }}</td>
                  <td style="padding:6px 8px;"><button class="btn btn-ghost btn-sm btn-icon" (click)="charges.splice(i,1)" style="color:var(--danger);">✕</button></td>
                </tr>
              }
            </tbody>
          </table>
          <button class="btn btn-outline btn-sm" style="margin-top:10px;" (click)="addChargeRow()">+ Add Row</button>
          <div style="text-align:right;font-size:13px;margin-top:12px;color:var(--jade);">Total: <strong>{{ chargesTotal() | currency }}</strong></div>
        }
        @if (saveError()) { <div class="error-alert" style="margin-top:12px;">{{ saveError() }}</div> }
      </div>
      <div class="modal-footer" style="padding:14px 24px;border-top:1px solid var(--stone-mid);display:flex;justify-content:flex-end;gap:8px;">
        <button class="btn btn-ghost" (click)="dialogRef.close(false)">Cancel</button>
        <button class="btn btn-primary" (click)="save()" [disabled]="saving()">{{ saving() ? "Saving…" : "Save Notes" }}</button>
      </div>
    </div>
  `,
  styles: [`.appt-modal{display:flex;flex-direction:column;max-height:90vh;} .modal-header{padding:18px 24px 14px;border-bottom:1px solid var(--stone-mid);display:flex;align-items:center;gap:0;justify-content:space-between;} .modal-header h3{font-family:var(--font-display);font-size:22px;color:var(--jade);} .modal-body{padding:20px 24px;overflow-y:auto;flex:1;} .notes-tabs{display:flex;gap:2px;background:var(--stone-mid);padding:3px;border-radius:8px;margin-bottom:16px;} .ntab{padding:6px 14px;border-radius:6px;cursor:pointer;font-size:12px;color:var(--ink-mid);font-weight:500;transition:all .12s;} .ntab.active{background:var(--white);color:var(--jade);box-shadow:var(--shadow-sm);} .error-alert{padding:10px 16px;border-radius:var(--radius);font-size:13px;background:#fde8e6;border:1px solid #f5c6c3;color:#9a1f17;}`]
})
export class VisitNotesDialogComponent implements OnInit {
  tab = "soap"; saving = signal(false); saveError = signal("");
  notes = { subjective: "", objective: "", assessment: "", plan: "", chiefComplaint: "", followup: "", treatment: "", products: "", therapistInitials: "" };

  /** Only ADDITIONAL charges — VISIT_TYPE row is shown read-only */
  charges: { description: string; code: string; qty: number; unitPrice: number; }[] = [];
  visitTypeCharge: { description: string; unitPrice: number } | null = null;

  constructor(
    @Inject(MAT_DIALOG_DATA) public data: any,
    public dialogRef: MatDialogRef<VisitNotesDialogComponent>,
    private http: HttpClient,
    private snack: MatSnackBar,
    private dialog: MatDialog
  ) { }

  addChargeRow() {
    const ref = this.dialog.open(ChargeCodePickerDialogComponent, {
      width: "680px",
      maxHeight: "82vh",
    });
    ref.afterClosed().subscribe((cc: ChargeCode | null) => {
      if (!cc) return;
      const qty = cc.unit && Number(cc.unit) > 0 ? Number(cc.unit) : 1;
      this.charges.push({
        description: cc.description,
        code: cc.code,
        qty,
        unitPrice: Number(cc.unitPrice ?? 0),
      });
    });
  }

  ngOnInit() {
    // Load SOAP notes
    this.http.get<any>(`${environment.apiUrl}/appointments/${this.data.appointmentId}/notes`)
      .subscribe({ next: n => { if (n) { Object.assign(this.notes, { subjective: n.subjective ?? "", objective: n.objective ?? "", assessment: n.assessment ?? "", plan: n.plan ?? "", chiefComplaint: n.chiefComplaint ?? "", followup: n.followup ?? "", treatment: n.treatment ?? "", products: n.products ?? "", therapistInitials: n.therapistInitials ?? "" }); } }, error: () => { } });

    // Load charges from the new appt_charges table
    this.http.get<any[]>(`${environment.apiUrl}/appointments/${this.data.appointmentId}/charges`)
      .subscribe({
        next: rows => {
          this.visitTypeCharge = rows.find(r => r.source === 'VISIT_TYPE') ?? null;
          this.charges = rows
            .filter(r => r.source === 'ADDITIONAL')
            .map(r => ({ description: r.description ?? '', code: r.chargeCode ?? '', qty: Number(r.quantity ?? 1), unitPrice: Number(r.unitPrice ?? 0) }));
        },
        error: () => { }
      });
  }

  chargesTotal(): number {
    const addl = this.charges.reduce((s, r) => s + (Number(r.qty) || 0) * (Number(r.unitPrice) || 0), 0);
    const base = this.visitTypeCharge ? Number(this.visitTypeCharge.unitPrice) : 0;
    return base + addl;
  }

  save() {
    this.saving.set(true); this.saveError.set("");
    const sanitizedCharges = this.charges.map(r => ({
      description: r.description ?? "",
      code: r.code ?? "",
      qty: Number(r.qty) || 0,
      unitPrice: Number(r.unitPrice) || 0,
    }));
    const saveNotes$ = this.http.post(`${environment.apiUrl}/appointments/${this.data.appointmentId}/notes`, { ...this.notes });
    const saveCharges$ = this.http.put(`${environment.apiUrl}/appointments/${this.data.appointmentId}/charges`, sanitizedCharges);
    forkJoin([saveNotes$, saveCharges$]).subscribe({
      next: () => { this.saving.set(false); this.snack.open("Notes saved.", "×", { duration: 2500 }); this.dialogRef.close(true); },
      error: e => { this.saving.set(false); this.saveError.set(e.error?.message ?? "Could not save."); }
    });
  }
}

// ═══════════════════════════════════════════════════════════════
// AUDIT LOGS DIALOG
// ═══════════════════════════════════════════════════════════════
interface AuditLogEntry {
  id: number | null;
  action: string;
  entityType: string;
  entityId: number;
  entityLabel?: string | null;
  userId: number | null;
  userName: string | null;
  details: string | null;
  createdAt: string | null;
}

@Component({
  selector: "app-audit-logs-dialog",
  standalone: true,
  imports: [CommonModule, MatDialogModule],
  template: `
    <div class="appt-modal">
      <div class="modal-header">
        <h3>{{ data?.title || "Audit Log" }}</h3>
        <button class="close-btn" (click)="dialogRef.close()">✕</button>
      </div>
      <div class="modal-body">
        @if (loading()) {
          <div class="audit-state">Loading audit logs...</div>
        } @else if (error()) {
          <div class="audit-state audit-error">{{ error() }}</div>
        } @else if (!logs().length) {
          <div class="audit-state">No audit logs recorded yet.</div>
        } @else {
          <div class="audit-table-wrap">
            <table class="audit-table">
              <thead>
                <tr>
                  @if (showRecordColumn) {
                    <th>Record</th>
                  }
                  <th>Action</th>
                  <th>Who</th>
                  <th>When</th>
                  <th>Details</th>
                </tr>
              </thead>
              <tbody>
                @for (entry of logs(); track $index) {
                  <tr>
                    @if (showRecordColumn) {
                      <td class="record-cell">{{ entry.entityLabel || ("#" + entry.entityId) }}</td>
                    }
                    <td>
                      <span class="action-badge" [class.created]="entry.action === 'CREATED'"
                            [class.updated]="entry.action === 'UPDATED'"
                            [class.deleted]="entry.action === 'DELETED'">
                        {{ entry.action }}
                      </span>
                    </td>
                    <td class="who-cell">{{ entry.userName || (entry.userId ? "User #" + entry.userId : "System") }}</td>
                    <td class="when-cell">{{ entry.createdAt ? (entry.createdAt | date:"MMM d, y, h:mm:ss a") : "—" }}</td>
                    <td class="details-cell">{{ entry.details || "—" }}</td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        }
      </div>
      <div class="modal-footer" style="padding:14px 24px;border-top:1px solid var(--stone-mid);display:flex;justify-content:flex-end;">
        <button class="btn btn-ghost" (click)="dialogRef.close()">Close</button>
      </div>
    </div>
  `,
  styles: [`
    .appt-modal{display:flex;flex-direction:column;max-height:82vh;}
    .modal-header{padding:18px 24px 14px;border-bottom:1px solid var(--stone-mid);display:flex;align-items:center;justify-content:space-between;}
    .modal-header h3{font-family:var(--font-display);font-size:22px;color:var(--jade);margin:0;}
    .modal-body{padding:20px 24px;overflow-y:auto;flex:1;}
    .audit-state{padding:24px;text-align:center;color:var(--ink-light);font-size:13px;}
    .audit-error{color:var(--error,#b91c1c);}
    .audit-table-wrap{border:1px solid var(--stone-mid);border-radius:var(--radius-lg);overflow-x:auto;}
    .audit-table{width:100%;border-collapse:collapse;font-size:13px;}
    .audit-table th{text-align:left;padding:10px 14px;background:var(--stone);color:var(--ink-mid);font-size:11px;font-weight:700;text-transform:uppercase;letter-spacing:.05em;border-bottom:1px solid var(--stone-mid);}
    .audit-table td{padding:11px 14px;border-bottom:1px solid var(--stone-mid);vertical-align:top;color:var(--ink);}
    .audit-table tbody tr:last-child td{border-bottom:none;}
    .audit-table tbody tr:hover{background:rgba(0,0,0,0.015);}
    .action-badge{display:inline-block;padding:2px 8px;border-radius:999px;font-size:11px;font-weight:700;letter-spacing:.03em;background:var(--stone);color:var(--ink-mid);}
    .action-badge.created{background:#e6f4ea;color:#137333;}
    .action-badge.updated{background:#e8f0fe;color:#1967d2;}
    .action-badge.deleted{background:#fce8e6;color:#c5221f;}
    .record-cell{font-family:monospace;font-size:12px;font-weight:600;white-space:nowrap;color:var(--jade);}
    .who-cell{font-weight:600;white-space:nowrap;}
    .when-cell{white-space:nowrap;color:var(--ink-mid);font-size:12px;}
    .details-cell{color:var(--ink-mid);word-break:break-word;line-height:1.45;}
  `]
})
export class AuditLogsDialogComponent implements OnInit {
  loading = signal(true);
  error = signal("");
  logs = signal<AuditLogEntry[]>([]);
  showRecordColumn = false;

  constructor(
    @Inject(MAT_DIALOG_DATA) public data: any,
    public dialogRef: MatDialogRef<AuditLogsDialogComponent>,
    private http: HttpClient
  ) { }

  ngOnInit(): void {
    const entityType = this.data?.entityType || "APPOINTMENT";
    const entityId = this.data?.entityId ?? this.data?.appointment?.id ?? null;
    this.showRecordColumn = entityId == null;
    if (entityId == null && !this.data?.allowAllForType) {
      this.loading.set(false);
      this.error.set("Missing record ID.");
      return;
    }
    const url = entityId != null
      ? `${environment.apiUrl}/audit-logs?entityType=${encodeURIComponent(entityType)}&entityId=${entityId}`
      : `${environment.apiUrl}/audit-logs?entityType=${encodeURIComponent(entityType)}`;
    this.http
      .get<AuditLogEntry[]>(url)
      .subscribe({
        next: rows => {
          this.logs.set(rows || []);
          this.loading.set(false);
        },
        error: err => {
          this.error.set(err?.error?.message || "Failed to load audit logs.");
          this.loading.set(false);
        }
      });
  }
}

// ═══════════════════════════════════════════════════════════════
// QUICK PAY DIALOG — opens on top of appointment dialog
// ═══════════════════════════════════════════════════════════════
@Component({
  selector: "app-quick-pay-dialog",
  standalone: true,
  imports: [CommonModule, FormsModule, MatDialogModule, MatSnackBarModule],
  template: `
    <div class="appt-modal qp-modal">
      <div class="modal-header qp-header">
        <div>
          <h3 style="margin:0;">💳 Collect Payment</h3>
          <div style="font-size:11px;color:var(--ink-light);margin-top:2px;">
            {{ data.appointment.apptDate | date:"mediumDate" }} · {{ data.appointment.visitTypeName || "Visit" }}
          </div>
        </div>
        <div class="qp-hdr-right">
          <label class="qp-hdr-date-lbl">Payment Date</label>
          <input type="date" class="form-control form-control-sm" [(ngModel)]="payDate" style="width:138px;"/>
          <button class="close-btn" (click)="closeDialog()">✕</button>
        </div>
      </div>
      <div class="modal-body qp-body">
        <div class="qp-split">
          <!-- ══ LEFT 40%: Postal Envelope Patient Window + Charges Tab ══ -->
          <div class="qp-left">
            <!-- Postal Envelope Patient Window -->
            <div class="env-window">
              <div class="env-tag">PATIENT</div>
              <div class="env-name">{{ customerFullName() }}</div>
              <div class="env-dob">
                DOB: {{ customerInfo()?.dob ? (customerInfo()!.dob | date:"mediumDate") : "—" }}
              </div>
              <div class="env-addr">
                @for (line of customerAddressLines(); track $index) {
                  <div>{{ line }}</div>
                }
                @if (!customerAddressLines().length) {
                  <div style="color:var(--ink-light);">No address on file</div>
                }
              </div>
            </div>

            <!-- Below Patient Info: Charges Tab -->
            <div class="charges-panel">
              <div class="charges-tabs">
                <button type="button" class="charges-tab active">Charges ({{ chargeRows().length }})</button>
                <span style="margin-left:auto;font-size:11px;font-weight:700;color:var(--jade);">
                  Total: {{ chargeAmount | currency }}
                </span>
              </div>
              <div class="charges-table-wrap">
                <table class="qp-tbl">
                  <thead>
                    <tr>
                      <th>Code</th>
                      <th>Description</th>
                      <th style="text-align:right;">Qty</th>
                      <th style="text-align:right;">Amt</th>
                    </tr>
                  </thead>
                  <tbody>
                    @for (r of chargeRows(); track $index) {
                      <tr>
                        <td><code>{{ r.chargeCode || "—" }}</code></td>
                        <td>{{ r.description }}</td>
                        <td style="text-align:right;">{{ r.quantity }}</td>
                        <td style="text-align:right;font-weight:600;">{{ r.totalPrice | currency }}</td>
                      </tr>
                    }
                    @if (!chargeRows().length) {
                      <tr>
                        <td colspan="4" style="text-align:center;padding:10px;color:var(--ink-light);">
                          {{ data.appointment.visitTypeName || "Visit Charge" }} — {{ chargeAmount | currency }}
                        </td>
                      </tr>
                    }
                  </tbody>
                </table>
              </div>
            </div>
          </div>

          <!-- ══ RIGHT 60%: Compact Payment Summary & Collection ══ -->
          <div class="qp-right">
            <!-- Stacked Line Items: Charges -> Discount -> Tips (if enabled) -> Paid -> Total Outstanding -->
            <div class="qp-ledger">
              <!-- Row 1: Total Charges -->
              <div class="qp-ledger-row">
                <div class="qp-lbl">Total Charges</div>
                <div class="qp-ctrl"></div>
                <div class="qp-amt"><span class="qp-amt-val">{{ chargeAmount | currency }}</span></div>
              </div>

              <!-- Row 2: Discount Code, Discount %, Discount Amount -->
              <div class="qp-ledger-row">
                <div class="qp-lbl">Discount</div>
                <div class="qp-ctrl qp-disc-ctrls">
                  <select class="form-control form-control-sm" [(ngModel)]="selectedDiscountCodeId" (ngModelChange)="onDiscountCodeChange($event)">
                    <option [ngValue]="null">— No Discount —</option>
                    @for (dc of discountCodes(); track dc.id) {
                      <option [ngValue]="dc.id">
                        {{ dc.code }} — {{ dc.description }}
                        ({{ dc.discountType === 'FLAT' ? ('$' + dc.discountValue + ' Flat') : (dc.discountValue + '%') }})
                      </option>
                    }
                  </select>
                  @if (discountType !== 'NONE') {
                    <div class="qp-disc-val-wrap">
                      <input type="number" class="form-control form-control-sm" [(ngModel)]="discountValue"
                             (ngModelChange)="onDiscountValueChange()" step="0.01" min="0"
                             [max]="discountType === 'PCT' ? 100 : null"
                             style="width:74px;text-align:right;font-variant-numeric:tabular-nums;"/>
                      <span class="qp-unit-tag">{{ discountType === 'FLAT' ? '$' : '%' }}</span>
                    </div>
                  }
                </div>
                <div class="qp-amt" [style.color]="computedDiscountAmount() > 0 ? 'var(--jade)' : 'var(--ink)'">
                  <span class="qp-amt-val">{{ computedDiscountAmount() > 0 ? '−' : '' }}{{ computedDiscountAmount() | currency }}</span>
                </div>
              </div>

              <!-- Row 3: Tips (if ADD_TIPS enabled) -->
              @if (addTipsEnabled()) {
                <div class="qp-ledger-row">
                  <div class="qp-lbl">Tips ($)</div>
                  <div class="qp-ctrl"><span class="qp-sub-hint">Excluded from service discount</span></div>
                  <div class="qp-amt">
                    <input type="text" inputmode="decimal" class="form-control form-control-sm qp-amt-input"
                           [(ngModel)]="tipAmountText"
                           (ngModelChange)="onTipChange()"
                           (focus)="selectPaidAmount($event)" (click)="selectPaidAmount($event)" (blur)="normalizeTipInput()"
                           placeholder="0.00"/>
                  </div>
                </div>
              }

              <!-- Row 4: Paid -->
              <div class="qp-ledger-row">
                <div class="qp-lbl">Paid ($)</div>
                <div class="qp-ctrl">
                  @if (addTipsEnabled()) {
                    <span class="qp-sub-hint">
                      Service: <strong>{{ servicePaidAmount() | currency }}</strong>
                      · Tips: <strong style="color:var(--jade);">{{ parsedTipAmount() | currency }}</strong>
                    </span>
                  }
                </div>
                <div class="qp-amt">
                  <input type="number" class="form-control form-control-sm qp-amt-input" [(ngModel)]="amount" step="0.01" min="0"
                         (focus)="selectPaidAmount($event)" (click)="selectPaidAmount($event)"/>
                </div>
              </div>

              <!-- Row 5: Total Outstanding -->
              <div class="qp-ledger-row qp-ledger-total">
                <div class="qp-lbl">Total Outstanding</div>
                <div class="qp-ctrl"></div>
                <div class="qp-amt" [style.color]="finalOutstandingAmount() > 0 ? 'var(--danger)' : 'var(--jade)'">
                  <span class="qp-amt-val">{{ finalOutstandingAmount() | currency }}</span>
                </div>
              </div>
            </div>

            <!-- Payment Type + Reference / Last 4 -->
            <div class="qp-grid-2">
              <div class="form-group" style="margin:0;">
                <label class="form-label">Payment Type</label>
                <select class="form-control form-control-sm" [(ngModel)]="method" (ngModelChange)="onMethodChange($event)">
                  <option value="CARD">Credit / Debit Card (External)</option>
                  @if (stripePaymentsEnabled()) {
                    <option value="STRIPE_ONLINE">Stripe – Online</option>
                    <option value="STRIPE_TERMINAL">Stripe – Terminal</option>
                  }
                  <option value="CASH">Cash</option>
                  <option value="CHECK">Check</option>
                  <option value="TRANSFER">Online / ACH</option>
                  <option value="OTHER">Other</option>
                </select>
              </div>
              <div class="form-group" style="margin:0;">
                <label class="form-label">Reference / Last 4</label>
                @if (isStripeMethod()) {
                  <input class="form-control form-control-sm" [value]="stripeVerifiedRef() || 'Auto-filled after Stripe verification'"
                         readonly style="background:var(--stone);color:var(--ink-light);"/>
                } @else {
                  <input class="form-control form-control-sm" [(ngModel)]="reference"
                         placeholder="e.g. 4242, Check #101"/>
                }
              </div>
            </div>

            @if (isStripeMethod()) {
              <div class="qp-box" style="margin-top:2px;">
                @if (stripeStatus() && (!stripeStatus().enabled || !stripeStatus().authenticated)) {
                  <div style="padding:8px 10px;border-radius:6px;background:#fde8e6;border:1px solid #f5c6c3;color:#9a1f17;font-size:12px;">
                    Stripe payments are not ready. Enable &amp; authenticate Stripe in <strong>Settings → Payment Settings</strong>.
                  </div>
                } @else if (method === 'STRIPE_ONLINE') {
                  <div style="font-size:12px;font-weight:600;margin-bottom:4px;">Stripe – Online Card Entry</div>
                  @if (stripeOnlineReady()) {
                    <div id="quick-pay-stripe-element" style="padding:8px;background:#fff;border:1px solid var(--stone-mid);border-radius:6px;"></div>
                  } @else {
                    <div style="font-size:11px;color:var(--ink-light);">
                      Click <strong>Open Stripe Card Form</strong> below to process and verify card payment.
                    </div>
                  }
                } @else if (method === 'STRIPE_TERMINAL') {
                  <div style="font-size:12px;font-weight:600;margin-bottom:6px;">Stripe – Terminal Reader</div>
                  <div class="qp-grid-2">
                    <div class="form-group" style="margin:0;">
                      <label class="form-label">Registered Reader</label>
                      <select class="form-control form-control-sm" [(ngModel)]="selectedReaderId" [disabled]="terminalWaiting()">
                        <option value="">— Select reader —</option>
                        @for (r of terminalReaders(); track r.id) {
                          <option [value]="r.id">{{ r.label }} ({{ r.status || 'unknown' }})</option>
                        }
                      </select>
                    </div>
                    <div class="form-group" style="margin:0;">
                      <label class="form-label">Or Reader ID</label>
                      <input class="form-control form-control-sm" [(ngModel)]="selectedReaderId" placeholder="tmr_..." [disabled]="terminalWaiting()"/>
                    </div>
                  </div>
                  @if (terminalStatusMsg()) {
                    <div style="margin-top:6px;padding:7px 10px;background:#eef7ee;border:1px solid #b8dfba;border-radius:6px;font-size:11px;color:#1b5e20;">
                      {{ terminalStatusMsg() }}
                    </div>
                  }
                }
              </div>
            }

            @if (error()) {
              <div style="padding:8px 12px;border-radius:var(--radius);background:#fde8e6;border:1px solid #f5c6c3;color:#9a1f17;font-size:12px;">
                {{ error() }}
              </div>
            }
          </div>
        </div>
      </div>
      <div class="modal-footer qp-footer">
        <div style="flex:1;font-size:12px;color:var(--ink-light);">
          Charges Due: <strong>{{ netAfterDiscount() | currency }}</strong>
          @if (addTipsEnabled()) {
            <span style="margin-left:10px;color:var(--jade);">Total Paid: <strong>{{ totalCollectedAmount() | currency }}</strong></span>
          }
        </div>
        <button class="btn btn-outline" type="button" (click)="printReceipt()" [disabled]="saving()">
          {{ saving() ? "Saving…" : "🖨 Print Receipt" }}
        </button>
        <button class="btn btn-ghost" (click)="closeDialog()">Cancel</button>
        @if (method === 'STRIPE_ONLINE') {
          @if (!stripeOnlineReady()) {
            <button class="btn btn-primary" (click)="prepareStripeOnline()" [disabled]="saving() || !isStripeReady()">
              {{ saving() ? "Preparing…" : "Open Stripe Card Form" }}
            </button>
          } @else {
            <button class="btn btn-primary" (click)="confirmStripeOnline()" [disabled]="saving()">
              {{ saving() ? "Verifying…" : "Pay & Verify with Stripe" }}
            </button>
          }
        } @else if (method === 'STRIPE_TERMINAL') {
          @if (terminalWaiting()) {
            <button class="btn btn-outline" (click)="stopTerminalPolling()">Stop Waiting</button>
          } @else {
            <button class="btn btn-primary" (click)="startStripeTerminal()" [disabled]="saving() || !isStripeReady()">
              {{ saving() ? "Sending…" : "Send to Terminal Reader" }}
            </button>
          }
        } @else {
          <button class="btn btn-primary" (click)="save()" [disabled]="saving()">
            {{ saving() ? "Posting…" : "Post Payment" }}
          </button>
        }
      </div>
    </div>
  `,
  styles: [`
    .qp-modal { display:flex; flex-direction:column; max-height:88vh; }
    .qp-header { padding:12px 18px; border-bottom:1px solid var(--stone-mid); display:flex; align-items:center; justify-content:space-between; gap:12px; }
    .qp-header h3 { font-family:var(--font-display); font-size:19px; color:var(--jade); }
    .qp-hdr-right { display:flex; align-items:center; gap:8px; margin-left:auto; }
    .qp-hdr-date-lbl { font-size:11px; font-weight:700; color:var(--ink-mid); white-space:nowrap; margin:0; }
    .qp-body { padding:14px 18px; overflow-y:auto; flex:1; }
    .qp-footer { padding:10px 18px; border-top:1px solid var(--stone-mid); display:flex; align-items:center; gap:8px; }
    .qp-split { display:grid; grid-template-columns:40% 1fr; gap:14px; align-items:start; }
    .qp-left { display:flex; flex-direction:column; gap:10px; }
    .qp-right { display:flex; flex-direction:column; gap:10px; }
    .env-window { position:relative; background:#fff; border:1.5px solid #cbd5e1; border-radius:10px; padding:10px 12px; box-shadow:inset 0 1px 3px rgba(0,0,0,.06); font-size:12px; line-height:1.4; }
    .env-tag { position:absolute; top:8px; right:10px; font-size:9px; font-weight:700; letter-spacing:.08em; color:var(--ink-light); }
    .env-name { font-weight:700; font-size:13px; color:var(--ink); }
    .env-dob { font-size:11px; color:var(--ink-mid); margin-bottom:4px; }
    .env-addr { font-size:11px; color:var(--ink); }
    .charges-panel { border:1px solid var(--stone-mid); border-radius:8px; background:#fff; overflow:hidden; }
    .charges-tabs { display:flex; align-items:center; padding:6px 10px; background:var(--stone); border-bottom:1px solid var(--stone-mid); }
    .charges-tab { border:none; background:#fff; color:var(--jade); font-size:11px; font-weight:700; padding:4px 10px; border-radius:5px; border-bottom:2px solid var(--jade); cursor:default; }
    .charges-table-wrap { max-height:175px; overflow-y:auto; }
    .qp-tbl { width:100%; border-collapse:collapse; font-size:11px; }
    .qp-tbl th { text-align:left; padding:5px 8px; background:var(--stone); color:var(--ink-mid); font-weight:600; border-bottom:1px solid var(--stone-mid); }
    .qp-tbl td { padding:5px 8px; border-bottom:1px solid var(--stone); }
    .qp-tbl code { font-size:10px; background:var(--stone); padding:1px 4px; border-radius:3px; }
    .qp-ledger { background:#fff; border:1px solid var(--stone-mid); border-radius:8px; overflow:hidden; }
    .qp-ledger-row { display:grid; grid-template-columns:128px 1fr 122px; gap:10px; align-items:center; padding:7px 12px; border-bottom:1px solid var(--stone); }
    .qp-ledger-row:last-child { border-bottom:none; }
    .qp-ledger-total { background:var(--stone); font-weight:700; }
    .qp-lbl { font-size:12px; font-weight:600; color:var(--ink); }
    .qp-ctrl { min-width:0; }
    .qp-disc-ctrls { display:flex; align-items:center; gap:6px; }
    .qp-disc-ctrls select { flex:1; min-width:0; }
    .qp-disc-val-wrap { display:flex; align-items:center; gap:4px; flex-shrink:0; }
    .qp-unit-tag { font-size:12px; font-weight:700; color:var(--ink-mid); }
    .qp-sub-hint { font-size:11px; color:var(--ink-light); }
    .qp-amt { text-align:right; font-size:13px; font-weight:700; color:var(--ink); font-variant-numeric:tabular-nums; }
    .qp-amt-val { display:block; padding-right:9px; text-align:right; }
    .qp-amt-input { text-align:right; font-variant-numeric:tabular-nums; width:100%; font-weight:600; box-sizing:border-box; padding-right:8px; -moz-appearance:textfield; }
    .qp-amt-input::-webkit-inner-spin-button,
    .qp-amt-input::-webkit-outer-spin-button { -webkit-appearance:none; margin:0; }
    .qp-box { padding:9px 11px; background:var(--stone); border:1px solid var(--stone-mid); border-radius:8px; }
    .qp-grid-2 { display:grid; grid-template-columns:1fr 1fr; gap:8px 10px; }
    .form-control-sm { padding:5px 8px; font-size:12px; height:32px; }
    @media (max-width:740px) { .qp-split { grid-template-columns:1fr; } }
  `]
})
export class QuickPayDialogComponent implements OnInit, OnDestroy {
  chargeAmount = 0;
  amount = 0;
  tipAmountText = "0.00";
  addTipsEnabled = signal(false);
  method = "CARD";
  reference = "";
  payDate = localDateStr();
  saving = signal(false);
  error = signal("");

  discountCodes = signal<DiscountCode[]>([]);
  customerInfo = signal<Customer | null>(null);
  apptLocation = signal<Location | null>(null);
  chargeRows = signal<Array<{ description: string; chargeCode: string; quantity: number; unitPrice: number; totalPrice: number }>>([]);
  selectedDiscountCodeId: number | null = null;
  discountCode = "";
  discountType: "NONE" | "FLAT" | "PCT" = "NONE";
  discountValue = 0;
  hasExistingPayment = false;
  postedPaidAmount = 0;
  postedTipAmount = 0;
  private savedPaymentSnapshot: any = null;
  private paymentSavedInSession = false;
  private lastAppliedTip = 0;

  stripeStatus = signal<any>(null);
  stripeOnlineReady = signal(false);
  stripeVerifiedRef = signal("");
  terminalReaders = signal<any[]>([]);
  selectedReaderId = "";
  terminalWaiting = signal(false);
  terminalStatusMsg = signal("");
  private stripeClient: any = null;
  private stripeElements: any = null;
  private stripePaymentEl: any = null;
  private stripeIntentId = "";
  private terminalPollTimer: any = null;
  private stripeScriptEl?: HTMLScriptElement;

  constructor(
    @Inject(MAT_DIALOG_DATA) public data: any,
    public dialogRef: MatDialogRef<QuickPayDialogComponent>,
    private http: HttpClient,
    private snack: MatSnackBar,
    private billSvc: BillingService
  ) {
    this.chargeAmount = Number(data.appointment?.chargeAmount ?? 0);
    const existingPaid = data.paidAmount != null ? Number(data.paidAmount) : 0;
    this.hasExistingPayment = existingPaid > 0;
    this.postedPaidAmount = existingPaid;
    this.amount = this.hasExistingPayment ? existingPaid : this.chargeAmount;
  }

  ngOnInit(): void {
    this.billSvc.getStripeConnectStatus().subscribe({
      next: s => {
        this.stripeStatus.set(s);
        if (!s?.enabled && this.isStripeMethod()) {
          this.method = "CARD";
          this.resetStripeUi();
        }
      },
      error: () => this.stripeStatus.set({ enabled: false, authenticated: false })
    });
    this.billSvc.getTenantFeatures().subscribe({
      next: res => this.addTipsEnabled.set(res?.features?.["ADD_TIPS"] === true),
      error: () => this.addTipsEnabled.set(false)
    });
    this.http.get<DiscountCode[]>(`${environment.apiUrl}/discount-codes?activeOnly=true`).subscribe({
      next: rows => this.discountCodes.set(rows || []),
      error: () => this.discountCodes.set([])
    });

    const custId = this.data?.appointment?.customerId;
    if (custId) {
      this.http.get<Customer>(`${environment.apiUrl}/customers/${custId}`).subscribe({
        next: c => this.customerInfo.set(c),
        error: () => { }
      });
    }

    this.resolveAppointmentLocation();

    const apptId = this.data?.appointment?.id;
    if (!apptId) return;
    this.http.get<any[]>(`${environment.apiUrl}/appointments/${apptId}/charges`).subscribe({
      next: rows => {
        const mapped = (rows || []).map(r => {
          const qty = Number(r.quantity ?? 1);
          const unitPrice = Number(r.unitPrice ?? 0);
          return {
            description: r.description ?? "",
            chargeCode: r.chargeCode ?? "",
            quantity: qty,
            unitPrice,
            totalPrice: r.totalPrice != null ? Number(r.totalPrice) : qty * unitPrice,
          };
        });
        this.chargeRows.set(mapped);
      },
      error: () => { }
    });
    this.http.get<any>(`${environment.apiUrl}/appointments/${apptId}/payment`).subscribe({
      next: p => {
        if (p) {
          this.applySavedPaymentState(p);
        }
      },
      error: () => { }
    });
  }

  private applySavedPaymentState(p: any) {
    this.hasExistingPayment = true;
    this.savedPaymentSnapshot = p;
    const existingTip = p.tipAmount != null ? Number(p.tipAmount) : 0;
    const existingTotal = p.amount != null ? Number(p.amount) : 0;
    this.postedPaidAmount = Number(existingTotal.toFixed(2));
    this.postedTipAmount = Number(existingTip.toFixed(2));
    this.lastAppliedTip = this.postedTipAmount;
    if (p.amount != null) this.amount = this.postedPaidAmount;
    this.tipAmountText = existingTip > 0 ? existingTip.toFixed(2) : "0.00";
    if (p.method) this.method = p.method;
    if (p.reference != null) this.reference = p.reference;
    if (p.paymentDate) this.payDate = p.paymentDate;
    if (p.discountType && p.discountType !== "NONE") {
      this.selectedDiscountCodeId = p.discountCodeId ?? null;
      this.discountCode = p.discountCode ?? "";
      this.discountType = p.discountType;
      this.discountValue = Number(p.discountValue ?? 0);
    }
  }

  customerFullName(): string {
    const c = this.customerInfo();
    if (c) return `${c.lastName}, ${c.firstName}`.trim();
    return this.data?.appointment?.customerFullName ?? "Patient";
  }

  customerAddressLines(): string[] {
    const c = this.customerInfo();
    if (!c) return [];
    const lines: string[] = [];
    if (c.address1) lines.push(c.address1);
    if (c.address2) lines.push(c.address2);
    const cityStateZip = [c.city, [c.state, c.zip].filter(Boolean).join(" ")].filter(Boolean).join(", ");
    if (cityStateZip) lines.push(cityStateZip);
    return lines;
  }

  finalOutstandingAmount(): number {
    const totalDueWithTip = this.netAfterDiscount() + this.parsedTipAmount();
    return Number(Math.max(0, totalDueWithTip - this.postedPaidAmount).toFixed(2));
  }

  private resolveAppointmentLocation() {
    const appt = this.data?.appointment;
    if (!appt) return;
    const directLocId = appt.locationId ?? null;
    const resources: Resource[] = this.data?.activeResources ?? [];
    const matchedRes = appt.resourceId ? resources.find(r => r.id === appt.resourceId) : null;
    const targetLocId = directLocId ?? matchedRes?.locationId ?? null;
    const passedLocs: Location[] = this.data?.locations ?? [];

    if (passedLocs.length && targetLocId) {
      const found = passedLocs.find(l => l.id === targetLocId);
      if (found) { this.apptLocation.set(found); return; }
    }
    this.http.get<Location[]>(`${environment.apiUrl}/locations`).subscribe({
      next: locs => {
        const list = locs || [];
        let found = targetLocId ? list.find(l => l.id === targetLocId) : undefined;
        if (!found && appt.locationName) {
          found = list.find(l => l.name === appt.locationName);
        }
        if (found) this.apptLocation.set(found);
      },
      error: () => { }
    });
  }

  private quickPayMethodLabel(m: string): string {
    switch (m) {
      case "CARD": return "Credit / Debit Card (External)";
      case "STRIPE_ONLINE": return "Stripe – Online";
      case "STRIPE_TERMINAL": return "Stripe – Terminal";
      case "CASH": return "Cash";
      case "CHECK": return "Check";
      case "TRANSFER": return "Online / ACH";
      default: return m;
    }
  }

  private hasUnsavedChanges(): boolean {
    if (!this.hasExistingPayment || !this.savedPaymentSnapshot) return true;
    const p = this.savedPaymentSnapshot;
    const curAmt = Number((Number(this.amount) || 0).toFixed(2));
    const savedAmt = Number((Number(p.amount) || 0).toFixed(2));
    const curTip = this.parsedTipAmount();
    const savedTip = Number((Number(p.tipAmount) || 0).toFixed(2));
    const curRef = (this.reference || "").trim();
    const savedRef = (p.reference || "").trim();
    const curDiscType = this.discountType || "NONE";
    const savedDiscType = p.discountType || "NONE";
    const curDiscVal = curDiscType === "NONE" ? 0 : Number((Number(this.discountValue) || 0).toFixed(2));
    const savedDiscVal = savedDiscType === "NONE" ? 0 : Number((Number(p.discountValue) || 0).toFixed(2));
    return Math.abs(curAmt - savedAmt) >= 0.01
      || Math.abs(curTip - savedTip) >= 0.01
      || this.method !== (p.method || "CARD")
      || this.payDate !== (p.paymentDate || "")
      || curRef !== savedRef
      || curDiscType !== savedDiscType
      || Math.abs(curDiscVal - savedDiscVal) >= 0.01;
  }

  printReceipt() {
    const apptId = this.data?.appointment?.id;
    if (!this.hasUnsavedChanges()) {
      if (apptId) {
        this.http.get<any>(`${environment.apiUrl}/appointments/${apptId}/payment`).subscribe({
          next: p => this.renderAndPrintReceipt(p ?? this.savedPaymentSnapshot),
          error: () => this.renderAndPrintReceipt(this.savedPaymentSnapshot)
        });
      } else {
        this.renderAndPrintReceipt(this.savedPaymentSnapshot);
      }
      return;
    }

    if (this.isStripeMethod()) {
      this.error.set("Complete and verify the Stripe payment before printing a receipt.");
      return;
    }

    const total = Number((Number(this.amount ?? 0)).toFixed(2));
    const tip = this.parsedTipAmount();
    const hasDiscount = this.discountType !== "NONE" && this.computedDiscountAmount() > 0;
    if (total < 0 || Number.isNaN(total) || (total === 0 && !hasDiscount)) {
      this.error.set("Enter a valid amount.");
      return;
    }
    if (tip > 0 && total < tip) {
      this.error.set(`Paid amount ($${total.toFixed(2)}) cannot be less than Tips ($${tip.toFixed(2)}).`);
      return;
    }
    if (this.discountType === "PCT" && (this.discountValue < 0 || this.discountValue > 100)) {
      this.error.set("Discount percentage must be between 0 and 100.");
      return;
    }
    const paidService = Number(Math.max(0, total - tip).toFixed(2));
    if (!this.confirmAmountDifference(paidService)) return;

    this.saving.set(true);
    this.error.set("");
    this.http.post(`${environment.apiUrl}/payments`, this.buildPaymentPayload(total, tip)).subscribe({
      next: () => {
        this.paymentSavedInSession = true;
        this.snack.open("Payment saved.", "×", { duration: 2500 });
        if (apptId) {
          this.http.get<any>(`${environment.apiUrl}/appointments/${apptId}/payment`).subscribe({
            next: p => {
              this.saving.set(false);
              if (p) this.applySavedPaymentState(p);
              this.renderAndPrintReceipt(p ?? {
                amount: total,
                tipAmount: tip,
                method: this.method,
                reference: this.reference,
                paymentDate: this.payDate,
                discountCode: this.discountCode,
                discountAmount: this.computedDiscountAmount()
              });
            },
            error: () => {
              this.saving.set(false);
              this.renderAndPrintReceipt({
                amount: total,
                tipAmount: tip,
                method: this.method,
                reference: this.reference,
                paymentDate: this.payDate,
                discountCode: this.discountCode,
                discountAmount: this.computedDiscountAmount()
              });
            }
          });
        } else {
          this.saving.set(false);
          this.postedPaidAmount = total;
          this.postedTipAmount = tip;
          this.renderAndPrintReceipt({
            amount: total,
            tipAmount: tip,
            method: this.method,
            reference: this.reference,
            paymentDate: this.payDate,
            discountCode: this.discountCode,
            discountAmount: this.computedDiscountAmount()
          });
        }
      },
      error: e => {
        this.saving.set(false);
        this.error.set(e.error?.message ?? "Could not post payment before printing receipt.");
      }
    });
  }

  private renderAndPrintReceipt(savedPayment: any) {
    const appt = this.data?.appointment;
    const loc = this.apptLocation();
    const locName = loc?.name || appt?.locationName || "Your Own CRM";
    const locAddr = loc
      ? [loc.address1, [loc.city, [loc.state, loc.zip].filter(Boolean).join(" ")].filter(Boolean).join(", ")]
        .filter(Boolean).join(", ")
      : "";
    const fmt = (v: number) => Number(v || 0).toLocaleString("en-US", { style: "currency", currency: "USD" });
    const rows = this.chargeRows();
    const rowsHtml = rows.length
      ? rows.map(r => `<tr>
          <td style="padding:4px 6px;border-bottom:1px solid #eee;">${r.chargeCode || "—"}</td>
          <td style="padding:4px 6px;border-bottom:1px solid #eee;">${r.description}</td>
          <td style="padding:4px 6px;border-bottom:1px solid #eee;text-align:right;">${r.quantity}</td>
          <td style="padding:4px 6px;border-bottom:1px solid #eee;text-align:right;">${fmt(r.totalPrice)}</td>
        </tr>`).join("")
      : `<tr>
          <td style="padding:4px 6px;border-bottom:1px solid #eee;">—</td>
          <td style="padding:4px 6px;border-bottom:1px solid #eee;">${appt?.visitTypeName || "Visit Charge"}</td>
          <td style="padding:4px 6px;border-bottom:1px solid #eee;text-align:right;">1</td>
          <td style="padding:4px 6px;border-bottom:1px solid #eee;text-align:right;">${fmt(this.chargeAmount)}</td>
        </tr>`;

    const disc = savedPayment?.discountAmount != null
      ? Number(savedPayment.discountAmount)
      : this.computedDiscountAmount();
    const discCodeLabel = savedPayment?.discountCode || this.discountCode;
    const tip = Number(savedPayment?.tipAmount ?? 0);
    const actualPaid = Number(savedPayment?.amount ?? 0);
    const serviceNet = Number(Math.max(0, this.chargeAmount - disc).toFixed(2));
    const totalWithTip = Number((serviceNet + tip).toFixed(2));
    const outstanding = Number(Math.max(0, totalWithTip - actualPaid).toFixed(2));
    const methodVal = savedPayment?.method || this.method;
    const refVal = savedPayment?.reference ?? (this.isStripeMethod() ? this.stripeVerifiedRef() : this.reference);
    const dateVal = savedPayment?.paymentDate || this.payDate;
    const payNum = savedPayment?.paymentNumber;
    const custAddr = this.customerAddressLines().join(", ");
    const custDob = this.customerInfo()?.dob ? new Date(this.customerInfo()!.dob!).toLocaleDateString() : "";

    printHtmlDocument(`<!DOCTYPE html><html><head><title>Receipt - ${this.customerFullName()}</title></head>
      <body style="font-family:Georgia,serif;padding:28px;max-width:540px;margin:0 auto;color:#1f2937;">
        <div style="text-align:center;margin-bottom:14px;">
          <h2 style="color:#1a4a3a;margin:0;">${locName}</h2>
          ${locAddr ? `<p style="margin:4px 0 0;color:#4b5563;font-size:12px;">${locAddr}</p>` : ""}
          ${loc?.phone ? `<p style="margin:2px 0 0;color:#6b7280;font-size:11px;">${loc.phone}</p>` : ""}
          <p style="margin:6px 0 0;color:#7a7a7a;font-size:11px;text-transform:uppercase;letter-spacing:.08em;">Payment Receipt</p>
        </div>
        <hr style="border:1px solid #e8dfd6;"/>
        <div style="display:flex;justify-content:space-between;font-size:12px;margin:10px 0;gap:12px;">
          <div>
            <div><b>Patient:</b> ${this.customerFullName()}</div>
            ${custDob ? `<div><b>DOB:</b> ${custDob}</div>` : ""}
            ${custAddr ? `<div><b>Address:</b> ${custAddr}</div>` : ""}
          </div>
          <div style="text-align:right;">
            ${payNum ? `<div><b>Payment #:</b> ${payNum}</div>` : ""}
            <div><b>Service Date:</b> ${appt?.apptDate || "—"}</div>
            <div><b>Payment Date:</b> ${dateVal}</div>
            <div><b>Visit Type:</b> ${appt?.visitTypeName || "Visit"}</div>
          </div>
        </div>
        <table style="width:100%;font-size:12px;border-collapse:collapse;margin:10px 0;">
          <thead>
            <tr style="background:#f5f2ed;">
              <th style="text-align:left;padding:5px 6px;">Code</th>
              <th style="text-align:left;padding:5px 6px;">Description</th>
              <th style="text-align:right;padding:5px 6px;">Qty</th>
              <th style="text-align:right;padding:5px 6px;">Amount</th>
            </tr>
          </thead>
          <tbody>${rowsHtml}</tbody>
        </table>
        <table style="width:100%;font-size:13px;margin:12px 0;border-collapse:collapse;">
          <tr><td style="padding:3px 0;"><b>Total Charges:</b></td><td style="text-align:right;">${fmt(this.chargeAmount)}</td></tr>
          ${disc > 0 ? `<tr><td style="padding:3px 0;"><b>Discount${discCodeLabel ? ` (${discCodeLabel})` : ""}:</b></td><td style="text-align:right;color:#1a4a3a;">−${fmt(disc)}</td></tr>` : ""}
          ${disc > 0 || tip > 0 ? `<tr><td style="padding:3px 0;"><b>Net Service Charges:</b></td><td style="text-align:right;">${fmt(serviceNet)}</td></tr>` : ""}
          ${tip > 0 ? `<tr><td style="padding:3px 0;"><b>Tips:</b></td><td style="text-align:right;">${fmt(tip)}</td></tr>` : ""}
          ${tip > 0 ? `<tr><td style="padding:3px 0;"><b>Total Amount (incl. Tips):</b></td><td style="text-align:right;"><b>${fmt(totalWithTip)}</b></td></tr>` : ""}
          <tr><td style="padding:3px 0;"><b>Payment Method:</b></td><td style="text-align:right;">${this.quickPayMethodLabel(methodVal)}</td></tr>
          ${refVal ? `<tr><td style="padding:3px 0;"><b>Reference / Txn ID:</b></td><td style="text-align:right;">${refVal}</td></tr>` : ""}
        </table>
        <hr style="border:1px solid #e8dfd6;"/>
        <div style="display:flex;justify-content:space-between;font-size:17px;font-weight:700;color:#1a4a3a;padding:8px 0;">
          <span>Amount Paid</span><span>${fmt(actualPaid)}</span>
        </div>
        <div style="display:flex;justify-content:space-between;font-size:13px;font-weight:600;color:${outstanding > 0 ? "#b91c1c" : "#1a4a3a"};">
          <span>Total Outstanding</span><span>${fmt(outstanding)}</span>
        </div>
        <p style="text-align:center;font-size:11px;color:#7a7a7a;margin-top:16px;">Thank you for your visit.</p>
      </body></html>`);
  }

  onDiscountCodeChange(codeId: number | null) {
    if (codeId == null) {
      this.selectedDiscountCodeId = null;
      this.discountCode = "";
      this.discountType = "NONE";
      this.discountValue = 0;
      const tip = this.parsedTipAmount();
      this.lastAppliedTip = tip;
      if (!this.hasExistingPayment) this.amount = Number((this.netAfterDiscount() + tip).toFixed(2));
      return;
    }
    const dc = this.discountCodes().find(d => d.id === codeId);
    if (dc) {
      this.selectedDiscountCodeId = dc.id;
      this.discountCode = dc.code;
      this.discountType = dc.discountType;
      this.discountValue = Number(dc.discountValue ?? 0);
      const tip = this.parsedTipAmount();
      this.lastAppliedTip = tip;
      this.amount = Number((this.netAfterDiscount() + tip).toFixed(2));
    }
  }

  onDiscountValueChange() {
    if (this.discountType === "PCT" && this.discountValue > 100) {
      this.discountValue = 100;
    }
    if (this.discountValue < 0 || Number.isNaN(this.discountValue)) {
      this.discountValue = 0;
    }
    if (this.discountType !== "NONE") {
      const tip = this.parsedTipAmount();
      this.lastAppliedTip = tip;
      this.amount = Number((this.netAfterDiscount() + tip).toFixed(2));
    }
  }

  computedDiscountAmount(): number {
    const gross = Math.max(0, Number(this.chargeAmount) || 0);
    const val = Math.max(0, Number(this.discountValue) || 0);
    if (this.discountType === "FLAT") return Math.min(val, gross);
    if (this.discountType === "PCT") return Math.min(gross, Number(((gross * val) / 100).toFixed(2)));
    return 0;
  }

  netAfterDiscount(): number {
    const gross = Math.max(0, Number(this.chargeAmount) || 0);
    return Number(Math.max(0, gross - this.computedDiscountAmount()).toFixed(2));
  }

  ngOnDestroy(): void {
    this.resetStripeUi();
  }

  closeDialog() {
    this.resetStripeUi();
    if (this.paymentSavedInSession) {
      this.dialogRef.close({ paid: true, amount: this.postedPaidAmount, tipAmount: this.postedTipAmount });
    } else {
      this.dialogRef.close();
    }
  }

  isStripeMethod(): boolean {
    return this.method === "STRIPE_ONLINE" || this.method === "STRIPE_TERMINAL";
  }

  stripePaymentsEnabled(): boolean {
    return this.stripeStatus()?.enabled === true;
  }

  isStripeReady(): boolean {
    const s = this.stripeStatus();
    return !!(s && s.enabled === true && s.authenticated === true);
  }

  onMethodChange(m: string) {
    this.resetStripeUi();
    this.error.set("");
    if (m === "STRIPE_TERMINAL" && this.isStripeReady()) {
      this.billSvc.getStripeTerminalReaders().subscribe({
        next: list => {
          this.terminalReaders.set(list || []);
          if (list?.length && !this.selectedReaderId) {
            const online = list.find(r => r.status === "online");
            this.selectedReaderId = (online ?? list[0]).id;
          }
        },
        error: () => this.terminalReaders.set([])
      });
    }
  }

  parsedTipAmount(): number {
    if (!this.addTipsEnabled()) return 0;
    const raw = Number(String(this.tipAmountText ?? "").replace(/[^0-9.-]/g, ""));
    if (!Number.isFinite(raw) || raw <= 0) return 0;
    return Number(raw.toFixed(2));
  }

  onTipChange() {
    const newTip = this.parsedTipAmount();
    const delta = Number((newTip - this.lastAppliedTip).toFixed(2));
    if (Math.abs(delta) >= 0.001) {
      const base = Math.max(0, Number(this.amount) || 0);
      this.amount = Number(Math.max(newTip, base + delta).toFixed(2));
      this.lastAppliedTip = newTip;
    }
  }

  normalizeTipInput() {
    this.onTipChange();
    this.tipAmountText = this.parsedTipAmount().toFixed(2);
  }

  servicePaidAmount(): number {
    const total = Math.max(0, Number(this.amount) || 0);
    return Number(Math.max(0, total - this.parsedTipAmount()).toFixed(2));
  }

  totalCollectedAmount(): number {
    return Number(Math.max(0, Number(this.amount) || 0).toFixed(2));
  }

  private validateStripeAmount(): { paidService: number; total: number } | null {
    if (!this.isStripeReady()) {
      this.error.set("Enable and authenticate Stripe under Settings → Payment Settings first.");
      return null;
    }
    const total = Number((Number(this.amount ?? 0)).toFixed(2));
    const tip = this.parsedTipAmount();
    if (!Number.isFinite(total) || total <= 0) {
      this.error.set("Stripe payment amount must be greater than $0.00.");
      return null;
    }
    if (tip > 0 && total < tip) {
      this.error.set(`Paid amount ($${total.toFixed(2)}) cannot be less than Tips ($${tip.toFixed(2)}).`);
      return null;
    }
    const paidService = Number(Math.max(0, total - tip).toFixed(2));
    return { paidService, total };
  }

  private buildStripePayload(totalAmount: number, readerId?: string) {
    return {
      invoiceId: this.data.appointment.invoiceId ?? null,
      invoiceIds: this.data.appointment.invoiceId ? [this.data.appointment.invoiceId] : [],
      appointmentId: this.data.appointment.id,
      amount: totalAmount,
      tipAmount: this.parsedTipAmount(),
      readerId,
      discountCodeId: this.selectedDiscountCodeId,
      discountCode: this.discountCode || null,
      discountType: this.discountType,
      discountValue: this.discountType === "NONE" ? 0 : Number(this.discountValue || 0),
    };
  }

  selectPaidAmount(event: Event) {
    const input = event.target as HTMLInputElement | null;
    if (input) setTimeout(() => input.select(), 0);
  }

  private confirmAmountDifference(paid: number): boolean {
    if (this.addTipsEnabled()) return true;
    const charged = this.netAfterDiscount();
    if (Math.abs(paid - charged) < 0.01) return true;
    const relation = paid < charged ? "less than" : "more than";
    return confirm(`Paid amount ($${paid.toFixed(2)}) is ${relation} the charged amount ($${charged.toFixed(2)}). Do you want to save this payment?`);
  }

  prepareStripeOnline() {
    this.error.set("");
    const stripeAmt = this.validateStripeAmount();
    if (stripeAmt == null || !this.confirmAmountDifference(stripeAmt.paidService)) return;

    this.saving.set(true);
    this.billSvc.createStripeOnlineIntent(this.buildStripePayload(stripeAmt.total)).subscribe({
      next: async res => {
        try {
          await this.loadStripeJs();
          const StripeFn = (window as any).Stripe;
          if (!StripeFn) throw new Error("Stripe.js failed to load.");
          this.stripeIntentId = res.paymentIntentId;
          this.stripeClient = StripeFn(res.publishableKey);
          this.stripeElements = this.stripeClient.elements({ clientSecret: res.clientSecret });
          this.stripePaymentEl = this.stripeElements.create("payment");
          this.stripeOnlineReady.set(true);
          setTimeout(() => this.stripePaymentEl?.mount("#quick-pay-stripe-element"), 0);
        } catch (err: any) {
          this.error.set(err?.message ?? "Unable to initialize Stripe card form.");
        }
        this.saving.set(false);
      },
      error: e => {
        this.saving.set(false);
        this.error.set(e.error?.message ?? "Could not create Stripe PaymentIntent.");
      }
    });
  }

  async confirmStripeOnline() {
    if (!this.stripeClient || !this.stripeElements || !this.stripeIntentId) return;
    this.saving.set(true);
    this.error.set("");
    try {
      const result = await this.stripeClient.confirmPayment({
        elements: this.stripeElements,
        redirect: "if_required",
      });
      if (result.error) {
        this.saving.set(false);
        this.error.set(result.error.message ?? "Stripe payment failed. Payment was not recorded.");
        return;
      }
      this.verifyStripeIntent(this.stripeIntentId, true);
    } catch (err: any) {
      this.saving.set(false);
      this.error.set(err?.message ?? "Stripe payment failed. Payment was not recorded.");
    }
  }

  startStripeTerminal() {
    this.error.set("");
    const stripeAmt = this.validateStripeAmount();
    if (stripeAmt == null || !this.confirmAmountDifference(stripeAmt.paidService)) return;
    const readerId = (this.selectedReaderId || "").trim();
    if (!readerId) { this.error.set("Select or enter a Stripe Terminal reader ID."); return; }

    this.saving.set(true);
    this.billSvc.startStripeTerminalPayment(this.buildStripePayload(stripeAmt.total, readerId)).subscribe({
      next: res => {
        this.saving.set(false);
        this.stripeIntentId = res.paymentIntentId;
        this.terminalWaiting.set(true);
        this.terminalStatusMsg.set(`Payment sent to reader ${readerId} (${res.readerActionStatus}). Waiting for customer card tap/insert…`);
        this.pollTerminalVerification();
      },
      error: e => {
        this.saving.set(false);
        this.error.set(e.error?.message ?? "Could not send payment to Terminal reader.");
      }
    });
  }

  private pollTerminalVerification() {
    this.stopTerminalPollingOnly();
    let attempts = 0;
    this.terminalPollTimer = setInterval(() => {
      attempts++;
      if (!this.terminalWaiting() || !this.stripeIntentId || attempts > 60) {
        if (attempts > 60 && this.terminalWaiting()) {
          this.stopTerminalPolling();
          this.error.set("Timed out waiting for Terminal reader confirmation. Payment was not recorded.");
        }
        return;
      }
      this.verifyStripeIntent(this.stripeIntentId, false);
    }, 2000);
  }

  private verifyStripeIntent(intentId: string, singleShot: boolean) {
    this.billSvc.verifyStripePayment(intentId).subscribe({
      next: res => {
        if (res?.verified === true) {
          this.stopTerminalPollingOnly();
          this.terminalWaiting.set(false);
          this.saving.set(false);
          this.stripeVerifiedRef.set(res.transactionId ?? intentId);
          this.resetStripeUi();
          this.snack.open(`Stripe payment verified (${res.transactionId}).`, "×", { duration: 3500 });
          this.dialogRef.close({ paid: true, amount: Number(res.amount ?? this.amount) });
          return;
        }
        if (singleShot) {
          this.saving.set(false);
          this.error.set(res?.failureMessage ?? `Stripe payment status is "${res?.status ?? "incomplete"}". Payment was not recorded.`);
        } else if (res?.failureMessage || res?.status === "canceled") {
          this.stopTerminalPolling();
          this.error.set(res?.failureMessage ?? "Terminal payment was canceled or declined. Payment was not recorded.");
        }
      },
      error: e => {
        if (singleShot) {
          this.saving.set(false);
          this.error.set(e.error?.message ?? "Unable to verify Stripe payment.");
        }
      }
    });
  }

  stopTerminalPolling() {
    this.stopTerminalPollingOnly();
    this.terminalWaiting.set(false);
    this.terminalStatusMsg.set("");
  }

  private stopTerminalPollingOnly() {
    if (this.terminalPollTimer) {
      clearInterval(this.terminalPollTimer);
      this.terminalPollTimer = null;
    }
  }

  private resetStripeUi() {
    this.stopTerminalPollingOnly();
    this.terminalWaiting.set(false);
    this.terminalStatusMsg.set("");
    this.stripeOnlineReady.set(false);
    this.stripeVerifiedRef.set("");
    this.stripeIntentId = "";
    this.stripeClient = null;
    this.stripeElements = null;
    try { this.stripePaymentEl?.unmount(); } catch { }
    this.stripePaymentEl = null;
  }

  private loadStripeJs(): Promise<void> {
    if ((window as any).Stripe) return Promise.resolve();
    return new Promise((resolve, reject) => {
      if (this.stripeScriptEl) { resolve(); return; }
      const s = document.createElement("script");
      s.src = "https://js.stripe.com/v3/";
      s.async = true;
      s.onload = () => resolve();
      s.onerror = () => reject(new Error("Could not load Stripe.js."));
      document.head.appendChild(s);
      this.stripeScriptEl = s;
    });
  }

  private buildPaymentPayload(total: number, tip: number) {
    return {
      customerId: this.data.appointment.customerId,
      invoiceIds: this.data.appointment.invoiceId ? [this.data.appointment.invoiceId] : [],
      appointmentId: this.data.appointment.id,
      amount: total,
      tipAmount: tip,
      method: this.method,
      reference: this.reference,
      paymentDate: this.payDate,
      discountCodeId: this.selectedDiscountCodeId,
      discountCode: this.discountCode || null,
      discountType: this.discountType,
      discountValue: this.discountType === "NONE" ? 0 : Number(this.discountValue || 0),
      notes: `Payment for appointment on ${this.data.appointment.apptDate}`,
    };
  }

  save() {
    if (this.isStripeMethod()) {
      this.error.set("Use the Stripe payment controls above to process and verify Stripe payments.");
      return;
    }
    const total = Number((Number(this.amount ?? 0)).toFixed(2));
    const tip = this.parsedTipAmount();
    const hasDiscount = this.discountType !== "NONE" && this.computedDiscountAmount() > 0;
    if (total < 0 || Number.isNaN(total) || (total === 0 && !hasDiscount)) {
      this.error.set("Enter a valid amount.");
      return;
    }
    if (tip > 0 && total < tip) {
      this.error.set(`Paid amount ($${total.toFixed(2)}) cannot be less than Tips ($${tip.toFixed(2)}).`);
      return;
    }
    if (this.discountType === "PCT" && (this.discountValue < 0 || this.discountValue > 100)) {
      this.error.set("Discount percentage must be between 0 and 100.");
      return;
    }
    const paidService = Number(Math.max(0, total - tip).toFixed(2));
    if (!this.confirmAmountDifference(paidService)) return;
    this.saving.set(true);
    this.error.set("");
    this.http.post(`${environment.apiUrl}/payments`, this.buildPaymentPayload(total, tip)).subscribe({
      next: () => {
        this.saving.set(false);
        this.snack.open("Payment posted successfully.", "×", { duration: 3000 });
        this.dialogRef.close({ paid: true, amount: total, tipAmount: tip });
      },
      error: e => {
        this.saving.set(false);
        this.error.set(e.error?.message ?? "Could not post payment.");
      }
    });
  }
}
