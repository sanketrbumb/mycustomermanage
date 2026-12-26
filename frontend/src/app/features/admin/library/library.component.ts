import { Component, OnInit, computed, signal } from "@angular/core";
import { CommonModule } from "@angular/common";
import { FormsModule } from "@angular/forms";
import { HttpClient } from "@angular/common/http";
import { MatDialog, MatDialogModule } from "@angular/material/dialog";
import { MatSnackBar, MatSnackBarModule } from "@angular/material/snack-bar";
import { AdminService } from "../../../core/services/admin.service";
import { AuthService } from "../../../core/services/auth.service";
import { BillingService } from "../../../core/services/billing.service";
import { ChargeCode, DiscountCode, Insurance, InsurancePlanType } from "../../../shared/models/admin.model";
import { AuditLogsDialogComponent } from "../../schedule/appointment-dialog.component";
import { environment } from "../../../../environments/environment";

interface MasterListItem {
  key: string;
  name: string;
  description: string;
  available: boolean;
}

const BASE_MASTER_LISTS: MasterListItem[] = [
  { key: "charge-master", name: "Charge Master", description: "Standard charge codes, units, and fees", available: true },
  { key: "discount-codes", name: "Payment Discount Codes", description: "Standard flat & percentage discounts", available: true },
  { key: "zip-codes", name: "Zip Codes", description: "Postal code directory", available: false },
  { key: "payment-types", name: "Payment Types", description: "Custom tender configurations", available: false },
];

const INSURANCES_MASTER_ITEM: MasterListItem = {
  key: "insurances",
  name: "Insurances",
  description: "Payer and insurance plan directory",
  available: true,
};

@Component({
  selector: "app-library",
  standalone: true,
  imports: [CommonModule, FormsModule, MatDialogModule, MatSnackBarModule],
  template: `
    <div>
      <div class="page-header" style="margin-bottom:16px;">
        <div>
          <div class="page-title">Library</div>
          <div class="page-subtitle">Organization master lists shared across scheduling, clinical notes, and billing</div>
        </div>
      </div>

      <div class="library-layout">
        <!-- ── Left panel: Master list directory ────────────────────────────── -->
        <div class="master-list-panel">
          <div class="panel-header">
            <span class="panel-title">Master Lists</span>
          </div>

          @for (item of visibleMasterLists(); track item.key) {
            <div class="master-row"
                 [class.active]="selectedList().key === item.key"
                 [class.disabled]="!item.available"
                 (click)="selectMaster(item)">
              <div class="master-row-name">
                {{ item.name }}
                @if (!item.available) {
                  <span class="badge badge-soon">Soon</span>
                }
              </div>
              <div class="master-row-meta">
                @if (item.key === 'charge-master') {
                  {{ chargeCodes().length }} code{{ chargeCodes().length !== 1 ? 's' : '' }}
                } @else if (item.key === 'discount-codes') {
                  {{ discountCodes().length }} code{{ discountCodes().length !== 1 ? 's' : '' }}
                } @else if (item.key === 'insurances') {
                  {{ insurances().length }} plan{{ insurances().length !== 1 ? 's' : '' }}
                } @else {
                  {{ item.description }}
                }
              </div>
            </div>
          }
        </div>

        <!-- ── Right panel: Selected Master List content ────────────────────── -->
        <div class="content-panel">

          <!-- ═══ CHARGE MASTER ═══ -->
          @if (selectedList().key === 'charge-master') {
            <div class="content-header">
              <div>
                <div class="content-title">Charge Master</div>
                <div class="content-desc">Standardized charge codes used across Appt Types, Invoices, and Visit Notes</div>
              </div>
              <div style="display:flex;gap:8px;align-items:center;flex-wrap:wrap;">
                <input class="form-control form-control-sm" [(ngModel)]="search"
                       placeholder="🔍 Search code or description…" style="width:220px;"/>
                @if (canManage()) {
                  <button class="btn btn-primary btn-sm" (click)="openCreateCharge()">+ Add</button>
                }
              </div>
            </div>

            @if (!canManage()) {
              <div class="readonly-note">
                Read-only view — contact an administrator with <code>LIBRARY_MANAGE</code> permission to add, edit, or delete charge codes.
              </div>
            }

            <div style="overflow-x:auto;">
              <table class="crm-table">
                <thead>
                  <tr>
                    <th>Charge Code</th>
                    <th>Description</th>
                    <th>Units</th>
                    <th style="text-align:right;">Charge</th>
                    <th>Status</th>
                    <th style="width:130px;text-align:right;">Actions</th>
                  </tr>
                </thead>
                <tbody>
                  @for (cc of filteredChargeCodes(); track cc.id) {
                    <tr>
                      <td><code class="code-chip">{{ cc.code }}</code></td>
                      <td><strong>{{ cc.description }}</strong></td>
                      <td>{{ cc.unit || "1" }}</td>
                      <td style="text-align:right;font-weight:600;">{{ cc.unitPrice | currency }}</td>
                      <td>
                        <span class="badge" [ngClass]="cc.active ? 'badge-success' : 'badge-neutral'">
                          {{ cc.active ? "Active" : "Inactive" }}
                        </span>
                      </td>
                      <td style="text-align:right;white-space:nowrap;">
                        <button class="btn btn-ghost btn-sm btn-icon" title="View logs for {{ cc.code }}"
                                (click)="openChargeCodeLogs(cc)">📋</button>
                        @if (canManage()) {
                          <button class="btn btn-ghost btn-sm btn-icon" title="Edit charge code"
                                  (click)="openEditCharge(cc)">✏️</button>
                          <button class="btn btn-ghost btn-sm btn-icon" title="Delete charge code"
                                  style="color:var(--danger);" (click)="deleteCode(cc)">🗑</button>
                        }
                      </td>
                    </tr>
                  }
                  @if (!filteredChargeCodes().length) {
                    <tr>
                      <td colspan="6" style="text-align:center;padding:32px;color:var(--ink-light);">
                        @if (loading()) {
                          Loading Charge Master…
                        } @else if (chargeCodes().length) {
                          No charge codes match "{{ search }}".
                        } @else {
                          No charge codes yet. Click "+ Add" to create your first standard charge code.
                        }
                      </td>
                    </tr>
                  }
                </tbody>
              </table>
            </div>
          }

          <!-- ═══ PAYMENT DISCOUNT CODES ═══ -->
          @if (selectedList().key === 'discount-codes') {
            <div class="content-header">
              <div>
                <div class="content-title">Payment Discount Codes</div>
                <div class="content-desc">Standard flat dollar and percentage discounts for Invoices and Payment collection</div>
              </div>
              <div style="display:flex;gap:8px;align-items:center;flex-wrap:wrap;">
                <input class="form-control form-control-sm" [(ngModel)]="discountSearch"
                       placeholder="🔍 Search code or description…" style="width:220px;"/>
                @if (canManage()) {
                  <button class="btn btn-primary btn-sm" (click)="openCreateDiscount()">+ Add</button>
                }
              </div>
            </div>

            @if (!canManage()) {
              <div class="readonly-note">
                Read-only view — contact an administrator with <code>LIBRARY_MANAGE</code> permission to add, edit, or delete discount codes.
              </div>
            }

            <div style="overflow-x:auto;">
              <table class="crm-table">
                <thead>
                  <tr>
                    <th>Code</th>
                    <th>Description</th>
                    <th>Discount Type</th>
                    <th style="text-align:right;">Value</th>
                    <th>Status</th>
                    <th style="width:130px;text-align:right;">Actions</th>
                  </tr>
                </thead>
                <tbody>
                  @for (dc of filteredDiscountCodes(); track dc.id) {
                    <tr>
                      <td><code class="code-chip">{{ dc.code }}</code></td>
                      <td><strong>{{ dc.description }}</strong></td>
                      <td>
                        <span class="type-pill" [class.flat]="dc.discountType === 'FLAT'" [class.pct]="dc.discountType === 'PCT'">
                          {{ dc.discountType === 'FLAT' ? 'Flat Amount ($)' : 'Percentage (%)' }}
                        </span>
                      </td>
                      <td style="text-align:right;font-weight:600;">
                        {{ dc.discountType === 'FLAT' ? (dc.discountValue | currency) : (dc.discountValue + '%') }}
                      </td>
                      <td>
                        <span class="badge" [ngClass]="dc.active ? 'badge-success' : 'badge-neutral'">
                          {{ dc.active ? "Active" : "Inactive" }}
                        </span>
                      </td>
                      <td style="text-align:right;white-space:nowrap;">
                        <button class="btn btn-ghost btn-sm btn-icon" title="View logs for {{ dc.code }}"
                                (click)="openDiscountLogs(dc)">📋</button>
                        @if (canManage()) {
                          <button class="btn btn-ghost btn-sm btn-icon" title="Edit discount code"
                                  (click)="openEditDiscount(dc)">✏️</button>
                          <button class="btn btn-ghost btn-sm btn-icon" title="Delete discount code"
                                  style="color:var(--danger);" (click)="deleteDiscount(dc)">🗑</button>
                        }
                      </td>
                    </tr>
                  }
                  @if (!filteredDiscountCodes().length) {
                    <tr>
                      <td colspan="6" style="text-align:center;padding:32px;color:var(--ink-light);">
                        @if (discountLoading()) {
                          Loading Payment Discount Codes…
                        } @else if (discountCodes().length) {
                          No discount codes match "{{ discountSearch }}".
                        } @else {
                          No discount codes yet. Click "+ Add" to create your first standard discount code.
                        }
                      </td>
                    </tr>
                  }
                </tbody>
              </table>
            </div>
          }

          <!-- ═══ INSURANCES ═══ -->
          @if (selectedList().key === 'insurances' && insurancesEnabled()) {
            <div class="content-header">
              <div>
                <div class="content-title">Insurances</div>
                <div class="content-desc">Payer directory available for subscriber insurance selection on Customer profiles</div>
              </div>
              <div style="display:flex;gap:8px;align-items:center;flex-wrap:wrap;">
                <input class="form-control form-control-sm" [(ngModel)]="insuranceSearch"
                       placeholder="🔍 Search name, payer ID, city…" style="width:230px;"/>
                @if (canManage()) {
                  <button class="btn btn-primary btn-sm" (click)="openCreateInsurance()">+ Add</button>
                }
              </div>
            </div>

            @if (!canManage()) {
              <div class="readonly-note">
                Read-only view — contact an administrator with <code>LIBRARY_MANAGE</code> permission to add, edit, or delete insurances.
              </div>
            }

            <div style="overflow-x:auto;">
              <table class="crm-table">
                <thead>
                  <tr>
                    <th>Name</th>
                    <th>Payer ID</th>
                    <th>Plan Type</th>
                    <th>Address</th>
                    <th>Status</th>
                    <th style="width:130px;text-align:right;">Actions</th>
                  </tr>
                </thead>
                <tbody>
                  @for (ins of filteredInsurances(); track ins.id) {
                    <tr>
                      <td><strong>{{ ins.name }}</strong></td>
                      <td><code class="code-chip">{{ ins.payerId || "—" }}</code></td>
                      <td><span class="type-pill pct">{{ ins.planType }}</span></td>
                      <td style="font-size:12px;color:var(--ink-mid);">
                        {{ formatInsuranceAddress(ins) || "—" }}
                      </td>
                      <td>
                        <span class="badge" [ngClass]="ins.active ? 'badge-success' : 'badge-neutral'">
                          {{ ins.active ? "Active" : "Inactive" }}
                        </span>
                      </td>
                      <td style="text-align:right;white-space:nowrap;">
                        <button class="btn btn-ghost btn-sm btn-icon" title="View logs for {{ ins.name }}"
                                (click)="openInsuranceLogs(ins)">📋</button>
                        @if (canManage()) {
                          <button class="btn btn-ghost btn-sm btn-icon" title="Edit insurance"
                                  (click)="openEditInsurance(ins)">✏️</button>
                          <button class="btn btn-ghost btn-sm btn-icon" title="Delete insurance"
                                  style="color:var(--danger);" (click)="deleteInsurance(ins)">🗑</button>
                        }
                      </td>
                    </tr>
                  }
                  @if (!filteredInsurances().length) {
                    <tr>
                      <td colspan="6" style="text-align:center;padding:32px;color:var(--ink-light);">
                        @if (insuranceLoading()) {
                          Loading Insurances…
                        } @else if (insurances().length) {
                          No insurances match "{{ insuranceSearch }}".
                        } @else {
                          No insurances configured yet. Click "+ Add" to add an insurance payer.
                        }
                      </td>
                    </tr>
                  }
                </tbody>
              </table>
            </div>
          }

        </div>
      </div>
    </div>

    <!-- ── Add / Edit Charge Code Modal ──────────────────────────────────────── -->
    @if (showChargeModal()) {
      <div class="crm-overlay">
        <div class="crm-modal" style="max-width:480px;" (click)="$event.stopPropagation()">
          <div class="modal-header">
            <h3>{{ editingCode() ? "Edit Charge Code" : "Add Charge Code" }}</h3>
            <button class="close-btn" (click)="showChargeModal.set(false)">✕</button>
          </div>
          <div class="modal-body">
            <div class="g2">
              <div class="form-group">
                <label class="form-label">Charge Code *</label>
                <input class="form-control" [(ngModel)]="formCode" maxlength="30"
                       placeholder="e.g. CPT-99213"/>
              </div>
              <div class="form-group">
                <label class="form-label">Units</label>
                <input class="form-control" [(ngModel)]="formUnit" maxlength="40"
                       placeholder="e.g. 1"/>
              </div>
              <div class="form-group gfull">
                <label class="form-label">Description *</label>
                <input class="form-control" [(ngModel)]="formDescription" maxlength="200"
                       placeholder="e.g. Therapeutic Session 60 min"/>
              </div>
              <div class="form-group">
                <label class="form-label">Charge ($) *</label>
                <input type="number" class="form-control" [(ngModel)]="formUnitPrice"
                       step="0.01" min="0"/>
              </div>
              <div class="form-group" style="display:flex;align-items:flex-end;padding-bottom:6px;">
                <label class="toggle-wrap" style="margin:0;">
                  <span class="toggle">
                    <input type="checkbox" [(ngModel)]="formActive"/>
                    <span class="toggle-slider"></span>
                  </span>
                  <span>Active</span>
                </label>
              </div>
            </div>
            @if (modalError()) {
              <div class="err-alert">{{ modalError() }}</div>
            }
          </div>
          <div class="modal-footer" style="justify-content:space-between;">
            <div>
              @if (editingCode()) {
                <button class="btn btn-outline btn-sm" (click)="openChargeCodeLogs(editingCode()!)">📋 Logs</button>
              }
            </div>
            <div style="display:flex;gap:8px;">
              <button class="btn btn-ghost" (click)="showChargeModal.set(false)">Cancel</button>
              <button class="btn btn-primary" (click)="saveCharge()" [disabled]="saving()">
                {{ saving() ? "Saving…" : (editingCode() ? "Update Code" : "Save Code") }}
              </button>
            </div>
          </div>
        </div>
      </div>
    }

    <!-- ── Add / Edit Discount Code Modal ────────────────────────────────────── -->
    @if (showDiscountModal()) {
      <div class="crm-overlay">
        <div class="crm-modal" style="max-width:480px;" (click)="$event.stopPropagation()">
          <div class="modal-header">
            <h3>{{ editingDiscount() ? "Edit Discount Code" : "Add Discount Code" }}</h3>
            <button class="close-btn" (click)="showDiscountModal.set(false)">✕</button>
          </div>
          <div class="modal-body">
            <div class="g2">
              <div class="form-group">
                <label class="form-label">Code *</label>
                <input class="form-control" [(ngModel)]="dcCode" maxlength="30"
                       placeholder="e.g. SAVE20"/>
              </div>
              <div class="form-group" style="display:flex;align-items:flex-end;padding-bottom:6px;">
                <label class="toggle-wrap" style="margin:0;">
                  <span class="toggle">
                    <input type="checkbox" [(ngModel)]="dcActive"/>
                    <span class="toggle-slider"></span>
                  </span>
                  <span>Active</span>
                </label>
              </div>
              <div class="form-group gfull">
                <label class="form-label">Description *</label>
                <input class="form-control" [(ngModel)]="dcDescription" maxlength="200"
                       placeholder="e.g. Loyalty $20 Off"/>
              </div>
              <div class="form-group gfull">
                <label class="form-label">Discount Type *</label>
                <div class="radio-row">
                  <label class="radio-option" [class.checked]="dcType === 'FLAT'">
                    <input type="radio" name="dcDiscountType" value="FLAT" [(ngModel)]="dcType"/>
                    <span>Flat Amount ($)</span>
                  </label>
                  <label class="radio-option" [class.checked]="dcType === 'PCT'">
                    <input type="radio" name="dcDiscountType" value="PCT" [(ngModel)]="dcType"/>
                    <span>Percentage (%)</span>
                  </label>
                </div>
              </div>
              @if (dcType === 'FLAT') {
                <div class="form-group gfull">
                  <label class="form-label">Flat Amount ($) *</label>
                  <input type="text" inputmode="decimal" class="form-control" [(ngModel)]="dcValue"
                         placeholder="e.g. 20.00"/>
                </div>
              } @else {
                <div class="form-group gfull">
                  <label class="form-label">Percentage (%) *</label>
                  <input type="text" inputmode="decimal" class="form-control" [(ngModel)]="dcValue"
                         placeholder="e.g. 15"/>
                </div>
              }
            </div>
            @if (discountError()) {
              <div class="err-alert">{{ discountError() }}</div>
            }
          </div>
          <div class="modal-footer" style="justify-content:space-between;">
            <div>
              @if (editingDiscount()) {
                <button class="btn btn-outline btn-sm" (click)="openDiscountLogs(editingDiscount()!)">📋 Logs</button>
              }
            </div>
            <div style="display:flex;gap:8px;">
              <button class="btn btn-ghost" (click)="showDiscountModal.set(false)">Cancel</button>
              <button class="btn btn-primary" (click)="saveDiscount()" [disabled]="discountSaving()">
                {{ discountSaving() ? "Saving…" : (editingDiscount() ? "Update Code" : "Save Code") }}
              </button>
            </div>
          </div>
        </div>
      </div>
    }
    <!-- ── Add / Edit Insurance Modal ────────────────────────────────────────── -->
    @if (showInsuranceModal()) {
      <div class="crm-overlay">
        <div class="crm-modal" style="max-width:560px;" (click)="$event.stopPropagation()">
          <div class="modal-header">
            <h3>{{ editingInsurance() ? "Edit Insurance" : "Add Insurance" }}</h3>
            <button class="close-btn" (click)="showInsuranceModal.set(false)">✕</button>
          </div>
          <div class="modal-body">
            <div class="g2">
              <div class="form-group gfull">
                <label class="form-label">Name *</label>
                <input class="form-control" [(ngModel)]="insName" maxlength="160"
                       placeholder="e.g. Blue Cross Blue Shield"/>
              </div>
              <div class="form-group">
                <label class="form-label">Payer ID</label>
                <input class="form-control" [(ngModel)]="insPayerId" maxlength="60"
                       placeholder="e.g. 00590"/>
              </div>
              <div class="form-group">
                <label class="form-label">Plan Type *</label>
                <select class="form-control" [(ngModel)]="insPlanType">
                  <option value="CI">CI</option>
                  <option value="MC">MC</option>
                  <option value="MB">MB</option>
                </select>
              </div>
              <div class="form-group gfull">
                <label class="form-label">Address Line 1</label>
                <input class="form-control" [(ngModel)]="insAddress1" maxlength="200"
                       placeholder="Street address"/>
              </div>
              <div class="form-group gfull">
                <label class="form-label">Address Line 2</label>
                <input class="form-control" [(ngModel)]="insAddress2" maxlength="200"
                       placeholder="Suite, floor, PO Box…"/>
              </div>
              <div class="form-group">
                <label class="form-label">City</label>
                <input class="form-control" [(ngModel)]="insCity" maxlength="100"/>
              </div>
              <div class="form-group">
                <label class="form-label">State</label>
                <select class="form-control" [(ngModel)]="insState">
                  <option value="">Select State</option>
                  @for (s of states(); track s.code) {
                    <option [value]="s.code">{{ s.name }}</option>
                  }
                </select>
              </div>
              <div class="form-group">
                <label class="form-label">ZIP</label>
                <input class="form-control" [(ngModel)]="insZip" maxlength="20"/>
              </div>
              <div class="form-group" style="display:flex;align-items:flex-end;padding-bottom:6px;">
                <label class="toggle-wrap" style="margin:0;">
                  <span class="toggle">
                    <input type="checkbox" [(ngModel)]="insActive"/>
                    <span class="toggle-slider"></span>
                  </span>
                  <span>Active</span>
                </label>
              </div>
            </div>
            @if (insuranceError()) {
              <div class="err-alert">{{ insuranceError() }}</div>
            }
          </div>
          <div class="modal-footer" style="justify-content:space-between;">
            <div>
              @if (editingInsurance()) {
                <button class="btn btn-outline btn-sm" (click)="openInsuranceLogs(editingInsurance()!)">📋 Logs</button>
              }
            </div>
            <div style="display:flex;gap:8px;">
              <button class="btn btn-ghost" (click)="showInsuranceModal.set(false)">Cancel</button>
              <button class="btn btn-primary" (click)="saveInsurance()" [disabled]="insuranceSaving()">
                {{ insuranceSaving() ? "Saving…" : (editingInsurance() ? "Update Insurance" : "Save Insurance") }}
              </button>
            </div>
          </div>
        </div>
      </div>
    }
  `,
  styles: [`
    .library-layout { display:grid; grid-template-columns:240px 1fr; gap:16px; min-height:520px; align-items:start; }
    .master-list-panel { background:#fff; border-radius:var(--radius-lg); border:1px solid var(--stone-mid); overflow:hidden; }
    .panel-header { display:flex; justify-content:space-between; align-items:center; padding:12px 14px; border-bottom:1px solid var(--stone-mid); }
    .panel-title { font-weight:700; font-size:13px; color:var(--jade); }
    .master-row { padding:11px 14px; cursor:pointer; border-bottom:1px solid var(--stone-mid); transition:background .12s; }
    .master-row:last-child { border-bottom:none; }
    .master-row:hover { background:var(--jade-mist); }
    .master-row.active { background:var(--jade-mist); border-left:3px solid var(--jade); }
    .master-row.disabled { cursor:not-allowed; opacity:.65; }
    .master-row.disabled:hover { background:transparent; }
    .master-row-name { font-size:13px; font-weight:600; display:flex; align-items:center; gap:6px; color:var(--ink); }
    .master-row-meta { font-size:11px; color:var(--ink-light); margin-top:2px; }
    .badge-soon { font-size:9px; font-weight:700; text-transform:uppercase; letter-spacing:.05em; padding:1px 5px; border-radius:4px; background:var(--stone); color:var(--ink-light); }

    .content-panel { background:#fff; border-radius:var(--radius-lg); border:1px solid var(--stone-mid); overflow:hidden; display:flex; flex-direction:column; }
    .content-header { display:flex; justify-content:space-between; align-items:flex-start; padding:16px 18px; border-bottom:1px solid var(--stone-mid); gap:12px; flex-wrap:wrap; }
    .content-title { font-size:16px; font-weight:700; color:var(--jade); }
    .content-desc { font-size:12px; color:var(--ink-light); margin-top:2px; }
    .readonly-note { padding:8px 18px; font-size:12px; color:var(--ink-mid); background:var(--stone); border-bottom:1px solid var(--stone-mid); }
    .code-chip { font-size:12px; background:var(--stone); padding:2px 7px; border-radius:4px; font-weight:600; color:var(--jade); }
    .type-pill { display:inline-block; padding:2px 8px; border-radius:999px; font-size:11px; font-weight:600; background:var(--stone); color:var(--ink-mid); }
    .type-pill.flat { background:#e6f4ea; color:#137333; }
    .type-pill.pct { background:#e8f0fe; color:#1967d2; }

    .radio-row { display:flex; gap:12px; flex-wrap:wrap; }
    .radio-option { display:flex; align-items:center; gap:8px; padding:8px 14px; border:1px solid var(--stone-mid); border-radius:var(--radius); cursor:pointer; font-size:13px; background:var(--white); transition:all .12s; }
    .radio-option.checked { border-color:var(--jade); background:var(--jade-mist); color:var(--jade); font-weight:600; }

    .g2 { display:grid; grid-template-columns:1fr 1fr; gap:12px; }
    .gfull { grid-column:1/-1; }
    .form-control-sm { padding:5px 8px; font-size:12px; }
    .err-alert { margin-top:12px; padding:10px 14px; border-radius:var(--radius); background:#fde8e6; border:1px solid #f5c6c3; color:#9a1f17; font-size:13px; }
  `]
})
export class LibraryComponent implements OnInit {
  insurancesEnabled = signal(false);
  visibleMasterLists = computed(() => {
    const items = [...BASE_MASTER_LISTS];
    if (this.insurancesEnabled()) {
      items.splice(2, 0, INSURANCES_MASTER_ITEM);
    }
    return items;
  });
  selectedList = signal<MasterListItem>(BASE_MASTER_LISTS[0]);
  states = signal<{ code: string; name: string; country: string }[]>([]);

  // Charge Master state
  chargeCodes = signal<ChargeCode[]>([]);
  loading = signal(false);
  search = "";
  showChargeModal = signal(false);
  editingCode = signal<ChargeCode | null>(null);
  saving = signal(false);
  modalError = signal("");
  formCode = "";
  formDescription = "";
  formUnit = "1";
  formUnitPrice = 0;
  formActive = true;

  // Discount Codes state
  discountCodes = signal<DiscountCode[]>([]);
  discountLoading = signal(false);
  discountSearch = "";
  showDiscountModal = signal(false);
  editingDiscount = signal<DiscountCode | null>(null);
  discountSaving = signal(false);
  discountError = signal("");
  dcCode = "";
  dcDescription = "";
  dcType: "FLAT" | "PCT" = "FLAT";
  dcValue = "";
  dcActive = true;

  // Insurances state
  insurances = signal<Insurance[]>([]);
  insuranceLoading = signal(false);
  insuranceSearch = "";
  showInsuranceModal = signal(false);
  editingInsurance = signal<Insurance | null>(null);
  insuranceSaving = signal(false);
  insuranceError = signal("");
  insName = "";
  insAddress1 = "";
  insAddress2 = "";
  insCity = "";
  insState = "";
  insZip = "";
  insPayerId = "";
  insPlanType: InsurancePlanType = "CI";
  insActive = true;

  constructor(
    private adminSvc: AdminService,
    public auth: AuthService,
    private billingSvc: BillingService,
    private http: HttpClient,
    private dialog: MatDialog,
    private snack: MatSnackBar
  ) {}

  ngOnInit(): void {
    this.loadChargeCodes();
    this.loadDiscountCodes();
    this.http.get<{ code: string; name: string; country: string }[]>(
      `${environment.apiUrl}/states?country=US`
    ).subscribe(s => this.states.set(s || []));
    this.billingSvc.getTenantFeatures().subscribe({
      next: res => {
        const enabled = res?.features?.["ENABLE_INSURANCES"] === true;
        this.insurancesEnabled.set(enabled);
        if (enabled) {
          this.loadInsurances();
        }
      },
      error: () => this.insurancesEnabled.set(false)
    });
  }

  canManage(): boolean {
    return this.auth.can("LIBRARY_MANAGE");
  }

  selectMaster(item: MasterListItem): void {
    if (!item.available) return;
    this.selectedList.set(item);
  }

  // ── Charge Master ────────────────────────────────────────────
  loadChargeCodes(): void {
    this.loading.set(true);
    this.adminSvc.getChargeCodes(false).subscribe({
      next: rows => {
        this.chargeCodes.set(rows || []);
        this.loading.set(false);
      },
      error: () => {
        this.chargeCodes.set([]);
        this.loading.set(false);
      }
    });
  }

  filteredChargeCodes(): ChargeCode[] {
    const q = this.search.trim().toLowerCase();
    if (!q) return this.chargeCodes();
    return this.chargeCodes().filter(c =>
      c.code.toLowerCase().includes(q) ||
      c.description.toLowerCase().includes(q)
    );
  }

  openCreateCharge(): void {
    if (!this.canManage()) return;
    this.editingCode.set(null);
    this.formCode = "";
    this.formDescription = "";
    this.formUnit = "1";
    this.formUnitPrice = 0;
    this.formActive = true;
    this.modalError.set("");
    this.showChargeModal.set(true);
  }

  openEditCharge(cc: ChargeCode): void {
    if (!this.canManage()) return;
    this.editingCode.set(cc);
    this.formCode = cc.code;
    this.formDescription = cc.description;
    this.formUnit = cc.unit || "1";
    this.formUnitPrice = Number(cc.unitPrice ?? 0);
    this.formActive = cc.active;
    this.modalError.set("");
    this.showChargeModal.set(true);
  }

  saveCharge(): void {
    if (!this.formCode.trim() || !this.formDescription.trim()) {
      this.modalError.set("Charge Code and Description are required.");
      return;
    }
    if (this.formUnitPrice == null || Number(this.formUnitPrice) < 0 || Number.isNaN(Number(this.formUnitPrice))) {
      this.modalError.set("Charge must be zero or greater.");
      return;
    }

    const payload: Partial<ChargeCode> = {
      code: this.formCode.trim(),
      description: this.formDescription.trim(),
      unit: this.formUnit.trim() || "1",
      unitPrice: Number(this.formUnitPrice),
      active: this.formActive,
    };

    this.saving.set(true);
    this.modalError.set("");
    const editing = this.editingCode();
    const req$ = editing
      ? this.adminSvc.updateChargeCode(editing.id, payload)
      : this.adminSvc.createChargeCode(payload);

    req$.subscribe({
      next: () => {
        this.saving.set(false);
        this.showChargeModal.set(false);
        this.snack.open(editing ? "Charge code updated." : "Charge code added.", "×", { duration: 2500 });
        this.loadChargeCodes();
      },
      error: err => {
        this.saving.set(false);
        this.modalError.set(err?.error?.message || "Could not save charge code.");
      }
    });
  }

  deleteCode(cc: ChargeCode): void {
    if (!this.canManage()) return;
    if (!confirm(`Delete charge code ${cc.code} (${cc.description})?`)) return;
    this.adminSvc.deleteChargeCode(cc.id).subscribe({
      next: () => {
        this.snack.open("Charge code deleted.", "×", { duration: 2500 });
        this.loadChargeCodes();
      },
      error: err => {
        this.snack.open(err?.error?.message || "Could not delete charge code.", "×", { duration: 4000 });
      }
    });
  }

  openChargeCodeLogs(cc: ChargeCode): void {
    this.dialog.open(AuditLogsDialogComponent, {
      width: "780px",
      maxHeight: "82vh",
      data: {
        entityType: "CHARGE_CODE",
        entityId: cc.id,
        title: `Charge Code Audit Log — ${cc.code}`,
      }
    });
  }

  // ── Discount Codes ───────────────────────────────────────────
  loadDiscountCodes(): void {
    this.discountLoading.set(true);
    this.adminSvc.getDiscountCodes(false).subscribe({
      next: rows => {
        this.discountCodes.set(rows || []);
        this.discountLoading.set(false);
      },
      error: () => {
        this.discountCodes.set([]);
        this.discountLoading.set(false);
      }
    });
  }

  filteredDiscountCodes(): DiscountCode[] {
    const q = this.discountSearch.trim().toLowerCase();
    if (!q) return this.discountCodes();
    return this.discountCodes().filter(d =>
      d.code.toLowerCase().includes(q) ||
      d.description.toLowerCase().includes(q)
    );
  }

  openCreateDiscount(): void {
    if (!this.canManage()) return;
    this.editingDiscount.set(null);
    this.dcCode = "";
    this.dcDescription = "";
    this.dcType = "FLAT";
    this.dcValue = "";
    this.dcActive = true;
    this.discountError.set("");
    this.showDiscountModal.set(true);
  }

  openEditDiscount(dc: DiscountCode): void {
    if (!this.canManage()) return;
    this.editingDiscount.set(dc);
    this.dcCode = dc.code;
    this.dcDescription = dc.description;
    this.dcType = dc.discountType;
    this.dcValue = String(dc.discountValue ?? 0);
    this.dcActive = dc.active;
    this.discountError.set("");
    this.showDiscountModal.set(true);
  }

  saveDiscount(): void {
    if (!this.dcCode.trim() || !this.dcDescription.trim()) {
      this.discountError.set("Code and Description are required.");
      return;
    }
    const parsedVal = Number(this.dcValue);
    if (this.dcValue === "" || Number.isNaN(parsedVal) || parsedVal < 0) {
      this.discountError.set(this.dcType === "PCT"
        ? "Enter a valid percentage (0 to 100)."
        : "Enter a valid flat dollar amount (0 or greater).");
      return;
    }
    if (this.dcType === "PCT" && parsedVal > 100) {
      this.discountError.set("Percentage discount cannot exceed 100%.");
      return;
    }

    const payload: Partial<DiscountCode> = {
      code: this.dcCode.trim(),
      description: this.dcDescription.trim(),
      discountType: this.dcType,
      discountValue: Number(parsedVal.toFixed(2)),
      active: this.dcActive,
    };

    this.discountSaving.set(true);
    this.discountError.set("");
    const editing = this.editingDiscount();
    const req$ = editing
      ? this.adminSvc.updateDiscountCode(editing.id, payload)
      : this.adminSvc.createDiscountCode(payload);

    req$.subscribe({
      next: () => {
        this.discountSaving.set(false);
        this.showDiscountModal.set(false);
        this.snack.open(editing ? "Discount code updated." : "Discount code added.", "×", { duration: 2500 });
        this.loadDiscountCodes();
      },
      error: err => {
        this.discountSaving.set(false);
        this.discountError.set(err?.error?.message || "Could not save discount code.");
      }
    });
  }

  deleteDiscount(dc: DiscountCode): void {
    if (!this.canManage()) return;
    if (!confirm(`Delete discount code ${dc.code} (${dc.description})?`)) return;
    this.adminSvc.deleteDiscountCode(dc.id).subscribe({
      next: () => {
        this.snack.open("Discount code deleted.", "×", { duration: 2500 });
        this.loadDiscountCodes();
      },
      error: err => {
        this.snack.open(err?.error?.message || "Could not delete discount code.", "×", { duration: 4000 });
      }
    });
  }

  openDiscountLogs(dc: DiscountCode): void {
    this.dialog.open(AuditLogsDialogComponent, {
      width: "780px",
      maxHeight: "82vh",
      data: {
        entityType: "DISCOUNT_CODE",
        entityId: dc.id,
        title: `Discount Code Audit Log — ${dc.code}`,
      }
    });
  }

  // ── Insurances ───────────────────────────────────────────────
  loadInsurances(): void {
    this.insuranceLoading.set(true);
    this.adminSvc.getInsurances(false).subscribe({
      next: rows => {
        this.insurances.set(rows || []);
        this.insuranceLoading.set(false);
      },
      error: () => {
        this.insurances.set([]);
        this.insuranceLoading.set(false);
      }
    });
  }

  filteredInsurances(): Insurance[] {
    const q = this.insuranceSearch.trim().toLowerCase();
    if (!q) return this.insurances();
    return this.insurances().filter(i =>
      i.name.toLowerCase().includes(q)
      || (i.payerId || "").toLowerCase().includes(q)
      || (i.city || "").toLowerCase().includes(q)
      || (i.planType || "").toLowerCase().includes(q)
    );
  }

  formatInsuranceAddress(ins: Insurance): string {
    const line1 = [ins.address1, ins.address2].filter(Boolean).join(", ");
    const cityStateZip = [ins.city, [ins.state, ins.zip].filter(Boolean).join(" ")].filter(Boolean).join(", ");
    return [line1, cityStateZip].filter(Boolean).join(" · ");
  }

  openCreateInsurance(): void {
    if (!this.canManage() || !this.insurancesEnabled()) return;
    this.editingInsurance.set(null);
    this.insName = "";
    this.insAddress1 = "";
    this.insAddress2 = "";
    this.insCity = "";
    this.insState = "";
    this.insZip = "";
    this.insPayerId = "";
    this.insPlanType = "CI";
    this.insActive = true;
    this.insuranceError.set("");
    this.showInsuranceModal.set(true);
  }

  openEditInsurance(ins: Insurance): void {
    if (!this.canManage() || !this.insurancesEnabled()) return;
    this.editingInsurance.set(ins);
    this.insName = ins.name || "";
    this.insAddress1 = ins.address1 || "";
    this.insAddress2 = ins.address2 || "";
    this.insCity = ins.city || "";
    this.insState = ins.state || "";
    this.insZip = ins.zip || "";
    this.insPayerId = ins.payerId || "";
    this.insPlanType = ins.planType || "CI";
    this.insActive = ins.active;
    this.insuranceError.set("");
    this.showInsuranceModal.set(true);
  }

  saveInsurance(): void {
    if (!this.insName.trim()) {
      this.insuranceError.set("Insurance Name is required.");
      return;
    }
    const payload: Partial<Insurance> = {
      name: this.insName.trim(),
      address1: this.insAddress1.trim(),
      address2: this.insAddress2.trim(),
      city: this.insCity.trim(),
      state: this.insState.trim(),
      zip: this.insZip.trim(),
      payerId: this.insPayerId.trim(),
      planType: this.insPlanType,
      active: this.insActive,
    };

    this.insuranceSaving.set(true);
    this.insuranceError.set("");
    const editing = this.editingInsurance();
    const req$ = editing
      ? this.adminSvc.updateInsurance(editing.id, payload)
      : this.adminSvc.createInsurance(payload);

    req$.subscribe({
      next: () => {
        this.insuranceSaving.set(false);
        this.showInsuranceModal.set(false);
        this.snack.open(editing ? "Insurance updated." : "Insurance added.", "×", { duration: 2500 });
        this.loadInsurances();
      },
      error: err => {
        this.insuranceSaving.set(false);
        this.insuranceError.set(err?.error?.message || "Could not save insurance.");
      }
    });
  }

  deleteInsurance(ins: Insurance): void {
    if (!this.canManage() || !this.insurancesEnabled()) return;
    if (!confirm(`Delete insurance "${ins.name}"?`)) return;
    this.adminSvc.deleteInsurance(ins.id).subscribe({
      next: () => {
        this.snack.open("Insurance deleted.", "×", { duration: 2500 });
        this.loadInsurances();
      },
      error: err => {
        this.snack.open(err?.error?.message || "Could not delete insurance.", "×", { duration: 4000 });
      }
    });
  }

  openInsuranceLogs(ins: Insurance): void {
    this.dialog.open(AuditLogsDialogComponent, {
      width: "780px",
      maxHeight: "82vh",
      data: {
        entityType: "INSURANCE",
        entityId: ins.id,
        title: `Insurance Audit Log — ${ins.name}`,
      }
    });
  }
}
