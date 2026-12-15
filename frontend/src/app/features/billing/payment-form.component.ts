import { Component, OnInit, OnDestroy, signal } from "@angular/core";
import { CommonModule } from "@angular/common";
import { FormsModule } from "@angular/forms";
import { MatSnackBar, MatSnackBarModule } from "@angular/material/snack-bar";
import { MatDialog, MatDialogModule } from "@angular/material/dialog";
import { BillingService } from "../../core/services/billing.service";
import { AdminService } from "../../core/services/admin.service";
import { Invoice } from "../../shared/models/invoice.model";
import { Customer, Resource, Location, User, DiscountCode } from "../../shared/models/admin.model";
import { localDateStr } from "../../shared/utils/date.utils";
import { printHtmlDocument } from "../../shared/utils/print.util";
import { AuditLogsDialogComponent } from "../schedule/appointment-dialog.component";

interface Payment {
  id: number;
  paymentNumber: string;
  customerId: number;
  customerFullName: string;
  amount: number;
  tipAmount?: number;
  chargeAmount?: number;
  discountAmount?: number;
  discountCode?: string;
  method: string;
  reference: string;
  paymentDate: string;
  invoiceNumbers: string[];
  notes?: string;
  appointmentId?: number;
  locationName?: string;
  locationAddress?: string;
  resourceName?: string;
  postedBy?: string;
}

@Component({
  selector: "app-payment-form",
  standalone: true,
  imports: [CommonModule, FormsModule, MatSnackBarModule, MatDialogModule],
  template: `
    <div>
      <!-- Header -->
      <div class="page-header">
        <div>
          <div class="page-title">Payments</div>
          <div class="page-subtitle">All received payments and receipts</div>
        </div>
        <button class="btn btn-primary" (click)="openAddPayment()">+ Add Payment</button>
      </div>

      <!-- Filters -->
      <div class="filters" style="flex-wrap:wrap;gap:10px;">
        <input class="form-control" [(ngModel)]="search"
               placeholder="🔍 Search patient, invoice, ref…" style="width:220px;"/>
        <select class="form-control" [(ngModel)]="methodFilter" style="width:170px;">
          <option value="">All Methods</option>
          <option value="CARD">Card (External)</option>
          <option value="STRIPE_ONLINE">Stripe – Online</option>
          <option value="STRIPE_TERMINAL">Stripe – Terminal</option>
          <option value="CASH">Cash</option>
          <option value="CHECK">Check</option>
          <option value="TRANSFER">Online/ACH</option>
          <option value="OTHER">Other</option>
        </select>
        <div style="position:relative;">
          <input class="form-control" [(ngModel)]="staffSearch"
                 placeholder="🔍 Posted by…" style="width:180px;"
                 (input)="onStaffSearch()"
                 (focus)="showStaffDrop.set(true)"
                 (blur)="onStaffBlur()"/>
          @if (showStaffDrop() && staffSuggestions().length) {
            <div class="ac-dropdown">
              @for (name of staffSuggestions(); track name) {
                <div class="ac-item" (mousedown)="selectStaff(name)">{{ name }}</div>
              }
            </div>
          }
        </div>
        <select class="form-control" [(ngModel)]="locFilter" style="width:180px;">
          <option value="">All Locations</option>
          @for (l of allLocations(); track l.id) {
            <option [value]="l.id">{{ l.name }}</option>
          }
        </select>
        <input type="date" class="form-control" [(ngModel)]="dateFrom" (ngModelChange)="loadPayments()" style="width:150px;"/>
        <input type="date" class="form-control" [(ngModel)]="dateTo"   (ngModelChange)="loadPayments()" style="width:150px;"/>
      </div>

      <!-- Payments flat table -->
      <div class="card">
        <table class="crm-table">
          <thead>
            <tr>
              <th>Payment #</th><th>Customer</th><th>Invoice(s)</th>
              <th>Date</th><th>Method</th>
              @if (showTipsColumn()) {
                <th style="text-align:right;">Tips</th>
              }
              <th style="text-align:right;">Amount</th><th>Reference</th><th>Actions</th>
            </tr>
          </thead>
          <tbody>
            @for (p of filtered(); track p.id) {
              <tr>
                <td><code style="font-size:11px;background:var(--stone);padding:2px 6px;border-radius:4px;">{{ p.paymentNumber }}</code></td>
                <td><strong>{{ p.customerFullName }}</strong></td>
                <td style="font-size:12px;color:var(--ink-light);">
                  {{ p.invoiceNumbers.join(", ") || "—" }}
                </td>
                <td style="font-size:12px;color:var(--ink-light);">{{ p.paymentDate | date:"mediumDate" }}</td>
                <td>
                  <span class="method-pill" [ngClass]="methodClass(p.method)">
                    {{ methodLabel(p.method) }}
                  </span>
                </td>
                @if (showTipsColumn()) {
                  <td style="text-align:right;font-variant-numeric:tabular-nums;color:var(--ink-mid);">
                    {{ (p.tipAmount ?? 0) > 0 ? ((p.tipAmount ?? 0) | currency) : "—" }}
                  </td>
                }
                <td style="font-weight:700;text-align:right;font-variant-numeric:tabular-nums;">{{ p.amount | currency }}</td>
                <td style="font-size:12px;color:var(--ink-light);">
                  {{ p.reference || "—" }}
                </td>
                <td>
                  <button class="btn btn-outline btn-sm"
                          (click)="viewReceipt(p)">Receipt</button>
                </td>
              </tr>
            }
            @if (!filtered().length) {
              <tr><td [attr.colspan]="showTipsColumn() ? 9 : 8" style="text-align:center;padding:32px;color:var(--ink-light);">
                @if (payments().length) { No payments match the current filters. }
                @else { No payments yet. Post a payment using the button above. }
              </td></tr>
            }
          </tbody>
        </table>
      </div>
      <div class="screen-footer">
        <button class="btn btn-outline btn-sm" (click)="openLogs()">📋 Logs</button>
      </div>
    </div>

    <!-- ═══ ADD PAYMENT MODAL ═══ -->
    @if (showAdd()) {
      <div class="crm-overlay">
        <div class="crm-modal modal-wide" (click)="$event.stopPropagation()">
          <div class="modal-header" style="display:flex;align-items:center;justify-content:space-between;gap:12px;">
            <h3>Add Payment</h3>
            <div style="display:flex;align-items:center;gap:8px;margin-left:auto;">
              <label style="font-size:11px;font-weight:700;color:var(--ink-mid);white-space:nowrap;margin:0;">Payment Date</label>
              <input type="date" class="form-control" [(ngModel)]="addDate" style="width:146px;padding:4px 8px;font-size:12px;height:32px;"/>
              <button class="close-btn" (click)="showAdd.set(false)">✕</button>
            </div>
          </div>
          <div class="modal-body">

            <!-- Customer selector -->
            <div class="form-group" style="margin-bottom:14px;">
              <label class="form-label">Customer *</label>
              <div class="autocomplete-wrap">
                <input class="form-control" [(ngModel)]="addCustSearch"
                       (input)="onAddCustSearch()"
                       (focus)="showAddCustDrop.set(true)"
                       (blur)="onAddCustBlur()"
                       placeholder="Type customer name…"/>
                @if (showAddCustDrop() && addCustResults().length) {
                  <div class="ac-dropdown">
                    @for (c of addCustResults(); track c.id) {
                      <div class="ac-item" (mousedown)="selectAddCustomer(c)">
                        <strong>{{ c.lastName }}, {{ c.firstName }}</strong>
                        <span class="ac-sub">{{ c.phone }}</span>
                      </div>
                    }
                  </div>
                }
              </div>
            </div>

            <!-- Invoice selection panel -->
            <div class="inv-pick-panel">
              <div style="display:flex;align-items:center;justify-content:space-between;flex-wrap:wrap;gap:10px;">
                <div>
                  <div class="inv-pick-header">Invoice(s) to Link</div>
                  <div style="font-size:13px;color:var(--ink-light);">
                    @if (selectedInvIds.size === 0) {
                      No invoices selected
                    } @else {
                      <span style="color:var(--jade);font-weight:600;">
                        {{ selectedInvIds.size }} selected:
                      </span>
                      {{ selectedInvNumbers().join(", ") }}
                    }
                  </div>
                </div>
                <div style="display:flex;align-items:center;gap:14px;">
                  <div style="text-align:right;">
                    <div style="font-size:11px;color:var(--ink-light);">Selected Balance</div>
                    <div style="font-size:18px;font-weight:700;color:var(--jade);">
                      {{ selectedBalance() | currency }}
                    </div>
                  </div>
                  <button class="btn btn-outline" (click)="openPicker()">
                    🧾 Select Invoices
                  </button>
                </div>
              </div>
            </div>

            <div class="g2" style="margin-top:14px;">
              <div class="form-group">
                <label class="form-label">Payment Method</label>
                <select class="form-control" [(ngModel)]="addMethod" (ngModelChange)="onAddMethodChange($event)">
                  <option value="CARD">Credit/Debit Card (External)</option>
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
              <div class="form-group">
                <label class="form-label">Reference / Card Last 4</label>
                @if (isStripeMethod()) {
                  <input class="form-control" [value]="stripeVerifiedRef() || 'Auto-filled from verified Stripe transaction'"
                         readonly style="background:var(--stone);color:var(--ink-light);"/>
                } @else {
                  <input class="form-control" [(ngModel)]="addRef"
                         placeholder="e.g. 4242 / Check #101"/>
                }
              </div>
            </div>
            <div class="pay-ledger" style="margin-top:12px;">
              <!-- Row 1: Total Charges -->
              <div class="pay-ledger-row">
                <div class="pay-lbl">Total Charges</div>
                <div class="pay-ctrl"></div>
                <div class="pay-amt"><span class="pay-amt-val">{{ selectedBalance() | currency }}</span></div>
              </div>

              <!-- Row 2: Discount Code, Discount %, Discount Amount -->
              <div class="pay-ledger-row">
                <div class="pay-lbl">Discount</div>
                <div class="pay-ctrl" style="display:flex;align-items:center;gap:8px;">
                  <select class="form-control" [(ngModel)]="addDiscountCodeId" (ngModelChange)="onAddDiscountCodeChange($event)" style="flex:1;min-width:0;height:34px;padding:4px 8px;font-size:12px;">
                    <option [ngValue]="null">— No Discount —</option>
                    @for (dc of discountCodes(); track dc.id) {
                      <option [ngValue]="dc.id">
                        {{ dc.code }} — {{ dc.description }}
                        ({{ dc.discountType === 'FLAT' ? ('$' + dc.discountValue + ' Flat') : (dc.discountValue + '%') }})
                      </option>
                    }
                  </select>
                  @if (addDiscountType !== 'NONE') {
                    <div style="display:flex;align-items:center;gap:4px;flex-shrink:0;">
                      <input type="number" class="form-control" [(ngModel)]="addDiscountValue"
                             (ngModelChange)="onAddDiscountValueChange()" step="0.01" min="0"
                             [max]="addDiscountType === 'PCT' ? 100 : null"
                             style="width:80px;height:34px;padding:4px 8px;font-size:12px;text-align:right;font-variant-numeric:tabular-nums;"/>
                      <span style="font-size:12px;font-weight:700;color:var(--ink-mid);">{{ addDiscountType === 'FLAT' ? '$' : '%' }}</span>
                    </div>
                  }
                </div>
                <div class="pay-amt" [style.color]="addDiscountApplied() > 0 ? 'var(--jade)' : 'var(--ink)'">
                  <span class="pay-amt-val">{{ addDiscountApplied() > 0 ? '−' : '' }}{{ addDiscountApplied() | currency }}</span>
                </div>
              </div>

              <!-- Row 3: Tips (if ADD_TIPS enabled) -->
              @if (addTipsEnabled()) {
                <div class="pay-ledger-row">
                  <div class="pay-lbl">Tips ($)</div>
                  <div class="pay-ctrl" style="font-size:12px;color:var(--ink-light);">Excluded from service discount</div>
                  <div class="pay-amt">
                    <input type="text" inputmode="decimal" class="form-control pay-amt-input"
                           [(ngModel)]="addTipText"
                           (ngModelChange)="onAddTipChange()"
                           (blur)="normalizeAddTipInput()"
                           (focus)="selectAllOnFocus($event)"
                           placeholder="0.00"/>
                  </div>
                </div>
              }

              <!-- Row 4: Paid -->
              <div class="pay-ledger-row">
                <div class="pay-lbl">Paid ($)</div>
                <div class="pay-ctrl" style="font-size:12px;color:var(--ink-light);">
                  @if (addTipsEnabled()) {
                    Service: <strong>{{ addServicePaid() | currency }}</strong>
                    · Tips: <strong style="color:var(--jade);">{{ parsedAddTip() | currency }}</strong>
                  }
                  @if (addMethod === 'CASH' && changeDueDisplay()) {
                    <span style="margin-left:10px;">Change Due: <strong style="color:var(--jade);">{{ changeDueDisplay() }}</strong></span>
                  }
                </div>
                <div class="pay-amt">
                  <input type="number" class="form-control pay-amt-input" [(ngModel)]="addAmount"
                         step="0.01" min="0" (input)="onAmountInput()"/>
                </div>
              </div>

              <!-- Row 5: Total Outstanding -->
              <div class="pay-ledger-row pay-ledger-total">
                <div class="pay-lbl">Total Outstanding</div>
                <div class="pay-ctrl"></div>
                <div class="pay-amt" [style.color]="addRemainingOutstanding() > 0 ? 'var(--danger)' : 'var(--jade)'">
                  <span class="pay-amt-val">{{ addRemainingOutstanding() | currency }}</span>
                </div>
              </div>
            </div>
            <div class="form-group" style="margin-top:10px;">
              <label class="form-label">Notes</label>
              <textarea class="form-control" [(ngModel)]="addNotes" rows="2"
                        placeholder="Optional payment notes…"></textarea>
            </div>

            @if (isStripeMethod()) {
              <div style="margin-top:14px;padding:14px;background:var(--stone);border-radius:var(--radius);border:1px solid var(--stone-mid);">
                @if (stripeStatus() && (!stripeStatus().enabled || !stripeStatus().authenticated)) {
                  <div class="error-alert">
                    Stripe payments are not ready. Enable Stripe and authenticate credentials under
                    <strong>Settings → Payment Settings</strong> before collecting via Stripe.
                  </div>
                } @else if (addMethod === 'STRIPE_ONLINE') {
                  <div style="font-size:13px;font-weight:600;margin-bottom:6px;">Stripe – Online Card Entry</div>
                  <div style="font-size:12px;color:var(--ink-light);margin-bottom:10px;">
                    Creates a PaymentIntent using this business's Stripe account and verifies payment completion before recording in CRM.
                  </div>
                  @if (stripeOnlineReady()) {
                    <div id="add-payment-stripe-element" style="padding:10px;background:#fff;border:1px solid var(--stone-mid);border-radius:6px;"></div>
                  }
                } @else if (addMethod === 'STRIPE_TERMINAL') {
                  <div style="font-size:13px;font-weight:600;margin-bottom:6px;">Stripe – Terminal Reader</div>
                  <div class="g2" style="align-items:end;margin-bottom:8px;">
                    <div class="form-group" style="margin:0;">
                      <label class="form-label">Registered Reader</label>
                      <select class="form-control" [(ngModel)]="selectedReaderId" [disabled]="terminalWaiting()">
                        <option value="">— Select reader —</option>
                        @for (r of terminalReaders(); track r.id) {
                          <option [value]="r.id">{{ r.label }} ({{ r.deviceType || 'Reader' }} · {{ r.status || 'unknown' }})</option>
                        }
                      </select>
                    </div>
                    <div class="form-group" style="margin:0;">
                      <label class="form-label">Or Enter Reader ID</label>
                      <input class="form-control" [(ngModel)]="selectedReaderId" placeholder="tmr_..." [disabled]="terminalWaiting()"/>
                    </div>
                  </div>
                  @if (terminalStatusMsg()) {
                    <div style="padding:10px 12px;background:#eef7ee;border:1px solid #b8dfba;border-radius:6px;font-size:12px;color:#1b5e20;">
                      {{ terminalStatusMsg() }}
                    </div>
                  }
                }
              </div>
            }

            @if (addError()) {
              <div class="error-alert" style="margin-top:12px;">{{ addError() }}</div>
            }
          </div>
          <div class="modal-footer">
            <button class="btn btn-ghost" (click)="closeAddModal()">Cancel</button>
            @if (addMethod === 'STRIPE_ONLINE') {
              @if (!stripeOnlineReady()) {
                <button class="btn btn-primary" (click)="prepareStripeOnline()"
                        [disabled]="addSaving() || !isStripeReady()">
                  {{ addSaving() ? "Preparing…" : "Open Stripe Card Form" }}
                </button>
              } @else {
                <button class="btn btn-primary" (click)="confirmStripeOnline()"
                        [disabled]="addSaving()">
                  {{ addSaving() ? "Verifying…" : "Pay & Verify with Stripe" }}
                </button>
              }
            } @else if (addMethod === 'STRIPE_TERMINAL') {
              @if (terminalWaiting()) {
                <button class="btn btn-outline" (click)="stopTerminalPolling()">Stop Waiting</button>
              } @else {
                <button class="btn btn-primary" (click)="startStripeTerminal()"
                        [disabled]="addSaving() || !isStripeReady()">
                  {{ addSaving() ? "Sending…" : "Send to Terminal Reader" }}
                </button>
              }
            } @else {
              <button class="btn btn-primary" (click)="saveAddPayment()"
                      [disabled]="addSaving()">
                {{ addSaving() ? "Saving…" : "Save Payment" }}
              </button>
            }
          </div>
        </div>
      </div>
    }

    <!-- ═══ INVOICE PICKER ═══ -->
    @if (showPicker()) {
      <div class="crm-overlay">
        <div class="crm-modal modal-wide" (click)="$event.stopPropagation()">
          <div class="modal-header">
            <h3>Select Invoices</h3>
            <button class="close-btn" (click)="showPicker.set(false)">✕</button>
          </div>
          <div class="modal-body">
            <div style="display:flex;gap:10px;margin-bottom:14px;flex-wrap:wrap;">
              <input class="form-control" [(ngModel)]="pickerSearch"
                     placeholder="🔍 Search invoice # or customer…"
                     style="flex:1;min-width:200px;"/>
              <select class="form-control" [(ngModel)]="pickerStatus" style="width:140px;">
                <option value="">All Statuses</option>
                <option value="DRAFT">Draft</option>
                <option value="ISSUED">Issued</option>
                <option value="PARTIAL">Partial</option>
                <option value="PAID">Paid</option>
              </select>
              <button class="btn btn-ghost btn-sm"
                      (click)="selectAllPicker()">Select All</button>
              <button class="btn btn-ghost btn-sm"
                      (click)="clearPicker()">Clear</button>
            </div>

            <div style="overflow-x:auto;max-height:360px;overflow-y:auto;">
              <table class="crm-table">
                <thead style="position:sticky;top:0;z-index:5;">
                  <tr>
                    <th style="width:36px;"></th>
                    <th>Invoice #</th><th>Patient</th><th>Date</th>
                    <th>Service(s)</th>
                    <th>Gross</th><th>Paid</th><th>Balance</th><th>Status</th>
                  </tr>
                </thead>
                <tbody>
                  @for (inv of pickerFiltered(); track inv.id) {
                    <tr style="cursor:pointer;"
                        [style.background]="selectedInvIds.has(inv.id) ? 'var(--jade-mist)' : ''"
                        (click)="togglePicker(inv.id)">
                      <td (click)="$event.stopPropagation()">
                        <input type="checkbox"
                               [checked]="selectedInvIds.has(inv.id)"
                               (change)="togglePicker(inv.id)"
                               style="accent-color:var(--jade);width:15px;height:15px;cursor:pointer;"/>
                      </td>
                      <td><strong>{{ inv.invoiceNumber }}</strong></td>
                      <td>{{ inv.customerFullName }}</td>
                      <td>{{ inv.invoiceDate | date:"mediumDate" }}</td>
                      <td style="font-size:12px;color:var(--ink-light);max-width:160px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;">
                        {{ invServices(inv) }}
                      </td>
                      <td>{{ inv.grossAmount | currency }}</td>
                      <td style="color:var(--success);">{{ inv.paidAmount | currency }}</td>
                      <td [style.color]="inv.balanceDue > 0 ? 'var(--danger)' : 'var(--success)'"
                          style="font-weight:600;">
                        {{ inv.balanceDue | currency }}
                      </td>
                      <td>
                        <span class="badge" [ngClass]="statusClass(inv.status)">
                          {{ inv.status }}
                        </span>
                      </td>
                    </tr>
                  }
                  @if (!pickerFiltered().length) {
                    <tr><td colspan="9"
                            style="text-align:center;padding:24px;color:var(--ink-light);">
                      No invoices found.
                    </td></tr>
                  }
                </tbody>
              </table>
            </div>

            <!-- Selection summary -->
            <div style="margin-top:14px;padding:10px 14px;background:var(--jade-mist);border-radius:var(--radius);display:flex;justify-content:space-between;align-items:center;">
              <span style="font-size:13px;color:var(--jade);font-weight:600;">
                {{ selectedInvIds.size }} invoice{{ selectedInvIds.size !== 1 ? "s" : "" }} selected
              </span>
              <span style="font-size:15px;font-weight:700;color:var(--jade);">
                Balance Total: {{ selectedBalance() | currency }}
              </span>
            </div>
            @if (pickerError()) {
              <div class="error-alert" style="margin-top:12px;">{{ pickerError() }}</div>
            }
          </div>
          <div class="modal-footer">
            <button class="btn btn-ghost" (click)="showPicker.set(false)">Cancel</button>
            <button class="btn btn-primary" (click)="confirmPicker()">
              Confirm Selection
            </button>
          </div>
        </div>
      </div>
    }

    <!-- ═══ RECEIPT MODAL ═══ -->
    @if (showReceipt()) {
      <div class="crm-overlay">
        <div class="crm-modal modal-sm" (click)="$event.stopPropagation()">
          <div class="modal-header">
            <h3>Payment Receipt</h3>
            <button class="close-btn" (click)="showReceipt.set(false)">✕</button>
          </div>
          <div class="modal-body">
            @if (receiptPayment()) {
              <div style="font-family:Georgia,serif;max-width:440px;margin:0 auto;">
                <div style="text-align:center;margin-bottom:14px;">
                  <h2 style="font-size:20px;color:var(--jade);margin:0;">{{ receiptPayment()!.locationName || "Your Own CRM" }}</h2>
                  @if (receiptPayment()!.locationAddress) {
                    <p style="font-size:12px;color:var(--ink-mid);margin:3px 0 0;">{{ receiptPayment()!.locationAddress }}</p>
                  }
                  <p style="font-size:11px;color:var(--ink-light);margin:4px 0 0;text-transform:uppercase;letter-spacing:.08em;">Payment Receipt</p>
                </div>
                <hr style="border:1px solid var(--stone-mid);"/>
                <table style="width:100%;font-size:13px;margin:10px 0;">
                  <tr>
                    <td><strong>Payment #:</strong></td>
                    <td style="text-align:right;">{{ receiptPayment()!.paymentNumber }}</td>
                  </tr>
                  <tr>
                    <td><strong>Date:</strong></td>
                    <td style="text-align:right;">{{ receiptPayment()!.paymentDate | date:"mediumDate" }}</td>
                  </tr>
                  <tr>
                    <td><strong>Customer:</strong></td>
                    <td style="text-align:right;">{{ receiptPayment()!.customerFullName }}</td>
                  </tr>
                  <tr>
                    <td><strong>Method:</strong></td>
                    <td style="text-align:right;">{{ methodLabel(receiptPayment()!.method) }}</td>
                  </tr>
                  @if (receiptPayment()!.reference) {
                    <tr>
                      <td><strong>Reference:</strong></td>
                      <td style="text-align:right;">{{ receiptPayment()!.reference }}</td>
                    </tr>
                  }
                  @if (receiptPayment()!.invoiceNumbers.length) {
                    <tr>
                      <td><strong>Invoice(s):</strong></td>
                      <td style="text-align:right;">{{ receiptPayment()!.invoiceNumbers.join(", ") }}</td>
                    </tr>
                  }
                  @if (receiptPayment()!.chargeAmount != null) {
                    <tr>
                      <td><strong>Total Charge:</strong></td>
                      <td style="text-align:right;">{{ receiptPayment()!.chargeAmount | currency }}</td>
                    </tr>
                  }
                  @if (receiptPayment()!.discountAmount && receiptPayment()!.discountAmount! > 0) {
                    <tr>
                      <td><strong>Discount{{ receiptPayment()!.discountCode ? (' (' + receiptPayment()!.discountCode + ')') : '' }}:</strong></td>
                      <td style="text-align:right;color:var(--jade);">−{{ receiptPayment()!.discountAmount | currency }}</td>
                    </tr>
                  }
                  @if ((receiptPayment()!.tipAmount ?? 0) > 0) {
                    <tr>
                      <td><strong>Tips:</strong></td>
                      <td style="text-align:right;">{{ receiptPayment()!.tipAmount | currency }}</td>
                    </tr>
                  }
                </table>
                <hr style="border:1px solid var(--stone-mid);"/>
                <div style="display:flex;justify-content:space-between;font-weight:700;font-size:18px;color:var(--jade);padding:12px 0;">
                  <span>Amount Paid</span>
                  <span>{{ receiptPayment()!.amount | currency }}</span>
                </div>
                <p style="text-align:center;font-size:11px;color:var(--ink-light);margin-top:12px;">
                  Thank you for your visit.
                </p>
              </div>
            }
          </div>
          <div class="modal-footer">
            @if (receiptPayment()) {
              <button class="btn btn-outline" (click)="openLogs(receiptPayment()!)">📋 Logs</button>
            }
            <button class="btn btn-outline" (click)="printReceipt()">🖨 Print</button>
            <button class="btn btn-ghost" (click)="showReceipt.set(false)">Close</button>
          </div>
        </div>
      </div>
    }
  `,
  styles: [`
    .method-pill { display:inline-flex;align-items:center;gap:5px;padding:3px 10px;border-radius:20px;font-size:11px;font-weight:600; }
    .pill-CARD            { background:#ddeefb;color:#1a5c8a; }
    .pill-STRIPE_ONLINE   { background:#e0e7ff;color:#3730a3; }
    .pill-STRIPE_TERMINAL { background:#ede9fe;color:#5b21b6; }
    .pill-CASH            { background:#d4f0e0;color:#1a7a45; }
    .pill-CHECK    { background:#fef0d8;color:#9a5e0a; }
    .pill-TRANSFER { background:#f0e6fb;color:#6c3483; }
    .pill-OTHER    { background:var(--stone-mid);color:var(--ink-mid); }
    .inv-pick-panel { padding:14px 16px;background:var(--stone);border-radius:var(--radius);border:1px solid var(--stone-mid); }
    .inv-pick-header { font-size:11px;font-weight:700;color:var(--ink-mid);text-transform:uppercase;letter-spacing:.05em;margin-bottom:4px; }
    .autocomplete-wrap { position:relative; }
    .ac-dropdown { position:absolute;top:100%;left:0;right:0;background:var(--white);border:1.5px solid var(--jade-light);border-radius:var(--radius);box-shadow:var(--shadow-md);z-index:100;max-height:220px;overflow-y:auto; }
    .ac-item { padding:9px 14px;cursor:pointer;font-size:13px;border-bottom:1px solid var(--stone-mid); }
    .ac-item:hover { background:var(--jade-mist); }
    .ac-sub { font-size:11px;color:var(--ink-light);margin-left:8px; }
    .error-alert { padding:10px 16px;border-radius:var(--radius);font-size:13px;background:#fde8e6;border:1px solid #f5c6c3;color:#9a1f17; }
    .pay-ledger { background:#fff;border:1px solid var(--stone-mid);border-radius:var(--radius);overflow:hidden; }
    .pay-ledger-row { display:grid;grid-template-columns:145px 1fr 140px;gap:12px;align-items:center;padding:8px 14px;border-bottom:1px solid var(--stone); }
    .pay-ledger-row:last-child { border-bottom:none; }
    .pay-ledger-total { background:var(--stone);font-weight:700; }
    .pay-lbl { font-size:12px;font-weight:600;color:var(--ink); }
    .pay-ctrl { min-width:0; }
    .pay-amt { text-align:right;font-size:13px;font-weight:700;color:var(--ink);font-variant-numeric:tabular-nums; }
    .pay-amt-val { display:block;padding-right:9px;text-align:right; }
    .pay-amt-input { text-align:right;font-variant-numeric:tabular-nums;width:100%;height:34px;padding:4px 8px;font-size:12px;font-weight:600;box-sizing:border-box;-moz-appearance:textfield; }
    .pay-amt-input::-webkit-inner-spin-button,
    .pay-amt-input::-webkit-outer-spin-button { -webkit-appearance:none;margin:0; }
    .screen-footer { margin-top:14px;padding:12px 16px;background:#fff;border-radius:var(--radius-lg);border:1px solid var(--stone-mid);display:flex;justify-content:flex-end;align-items:center;gap:10px; }
  `]
})
export class PaymentFormComponent implements OnInit, OnDestroy {
  payments = signal<Payment[]>([]);
  allInvoices = signal<Invoice[]>([]);
  allResources = signal<Resource[]>([]);
  allLocations = signal<Location[]>([]);
  allUsers = signal<User[]>([]);
  discountCodes = signal<DiscountCode[]>([]);
  search = "";
  methodFilter = "";
  staffSearch = "";
  locFilter = "";
  dateFrom = "";
  dateTo = "";
  showStaffDrop = signal(false);

  // Add payment modal
  showAdd = signal(false);
  addSaving = signal(false);
  addError = signal("");
  addCustSearch = "";
  addCustResults = signal<Customer[]>([]);
  showAddCustDrop = signal(false);
  selectedCust = signal<Customer | null>(null);
  addDate = localDateStr();
  addMethod = "CARD";
  addRef = "";
  addAmount = 0;
  addTipText = "0.00";
  addNotes = "";
  addTipsEnabled = signal(false);
  addDiscountCodeId: number | null = null;
  addDiscountCode = "";
  addDiscountType: "NONE" | "FLAT" | "PCT" = "NONE";
  addDiscountValue = 0;

  // Stripe Online & Terminal inside Add Payment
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

  // Invoice picker
  showPicker = signal(false);
  pickerError = signal("");
  pickerSearch = "";
  pickerStatus = "";
  selectedInvIds = new Set<number>();

  // Receipt modal
  showReceipt = signal(false);
  receiptPayment = signal<Payment | null>(null);

  constructor(
    private billSvc: BillingService,
    private adminSvc: AdminService,
    private snack: MatSnackBar,
    private dialog: MatDialog
  ) { }

  openLogs(p?: Payment | null) {
    this.dialog.open(AuditLogsDialogComponent, {
      width: "820px",
      maxHeight: "82vh",
      data: p
        ? {
          entityType: "PAYMENT",
          entityId: p.id,
          title: `Payment Audit Log — ${p.paymentNumber}`,
        }
        : {
          entityType: "PAYMENT",
          allowAllForType: true,
          title: "Payments Audit Log",
        },
    });
  }

  ngOnInit() {
    this.loadPayments();
    this.billSvc.getInvoices().subscribe(inv => this.allInvoices.set(inv));
    this.adminSvc.getResources().subscribe(r => this.allResources.set(r));
    this.adminSvc.getLocations().subscribe(l => this.allLocations.set(l));
    this.adminSvc.getUsers().subscribe(u => this.allUsers.set(u));
    this.adminSvc.getDiscountCodes(true).subscribe({
      next: dcs => this.discountCodes.set(dcs || []),
      error: () => this.discountCodes.set([])
    });
    this.loadStripeStatus();
    this.loadTenantFeatures();
  }

  loadPayments() {
    const params: Record<string, string> = {};
    if (this.dateFrom) params["from"] = this.dateFrom;
    if (this.dateTo) params["to"] = this.dateTo;
    this.billSvc.getPayments(params).subscribe({
      next: p => this.payments.set(p as Payment[]),
      error: () => this.payments.set([])
    });
  }

  filtered(): Payment[] {
    return this.payments().filter(p => {
      const q = this.search.toLowerCase();
      const matchQ = !q || p.customerFullName.toLowerCase().includes(q) ||
        p.paymentNumber.toLowerCase().includes(q) ||
        (p.reference ?? "").toLowerCase().includes(q);
      const matchM = !this.methodFilter || p.method === this.methodFilter;
      const matchF = !this.dateFrom || p.paymentDate >= this.dateFrom;
      const matchT = !this.dateTo || p.paymentDate <= this.dateTo;
      const staffQ = this.staffSearch.toLowerCase();
      const matchS = !staffQ || (p.postedBy ?? "").toLowerCase().includes(staffQ);
      return matchQ && matchM && matchF && matchT && matchS;
    }).sort((a, b) => b.paymentDate.localeCompare(a.paymentDate));
  }

  clearFilters() {
    this.search = ""; this.methodFilter = "";
    this.staffSearch = ""; this.locFilter = "";
    this.dateFrom = ""; this.dateTo = "";
    this.loadPayments();
  }

  staffSuggestions(): string[] {
    const q = this.staffSearch.toLowerCase();
    if (!q) return [];
    return this.allUsers()
      .filter(u => u.active && (`${u.firstName} ${u.lastName}`).toLowerCase().includes(q))
      .map(u => `${u.firstName} ${u.lastName}`)
      .slice(0, 8);
  }

  onStaffSearch() { this.showStaffDrop.set(true); }
  onStaffBlur() { setTimeout(() => this.showStaffDrop.set(false), 200); }
  selectStaff(name: string) { this.staffSearch = name; this.showStaffDrop.set(false); }

  methodClass(m: string): string { return `method-pill pill-${m}`; }

  methodLabel(m: string): string {
    switch (m) {
      case "CARD": return "Credit/Debit Card (External)";
      case "STRIPE_ONLINE": return "Stripe – Online";
      case "STRIPE_TERMINAL": return "Stripe – Terminal";
      case "CASH": return "Cash";
      case "CHECK": return "Check";
      case "TRANSFER": return "Online / ACH";
      default: return m;
    }
  }

  invServices(inv: Invoice): string {
    if (!inv.lineItems?.length) return "—";
    return inv.lineItems.map(l => l.description).filter(Boolean).slice(0, 2).join(", ");
  }

  changeDueDisplay(): string {
    const paid = this.addAmount || 0;
    const total = Number((this.addFinalDue() + this.parsedAddTip()).toFixed(2));
    const change = Math.max(0, paid - total);
    return change > 0 ? change.toLocaleString("en-US", { style: "currency", currency: "USD" }) : "";
  }

  onAmountInput() { /* triggers change-due recompute via binding */ }

  statusClass(status: string): string {
    const m: Record<string, string> = {
      PAID: "badge-success", PARTIAL: "badge-warning",
      ISSUED: "badge-info", DRAFT: "badge-neutral", VOID: "badge-danger"
    };
    return m[status] ?? "badge-neutral";
  }

  // ── Customer autocomplete ─────────────────────────────────────
  onAddCustSearch() {
    this.adminSvc.searchCustomers(this.addCustSearch)
      .subscribe(c => this.addCustResults.set(c));
    this.showAddCustDrop.set(true);
  }
  onAddCustBlur() { setTimeout(() => this.showAddCustDrop.set(false), 200); }
  selectAddCustomer(c: Customer) {
    this.selectedCust.set(c);
    this.addCustSearch = `${c.lastName}, ${c.firstName}`;
    this.showAddCustDrop.set(false);
    this.addCustResults.set([]);
    this.selectedInvIds.clear();
  }

  // ── Invoice picker ────────────────────────────────────────────
  openPicker() {
    this.pickerError.set("");
    this.pickerSearch = "";
    this.pickerStatus = "";
    this.showPicker.set(true);
  }

  pickerFiltered(): Invoice[] {
    const custId = this.selectedCust()?.id;
    return this.allInvoices().filter(inv => {
      if (inv.status === "VOID") return false;
      const q = this.pickerSearch.toLowerCase();
      const matchC = !custId || inv.customerId === custId || q.length > 0;
      const matchQ = !q || inv.invoiceNumber.toLowerCase().includes(q) ||
        inv.customerFullName.toLowerCase().includes(q);
      const matchS = !this.pickerStatus || inv.status === this.pickerStatus;
      return matchC && matchQ && matchS;
    });
  }

  togglePicker(id: number) {
    this.pickerError.set("");
    this.selectedInvIds.has(id) ? this.selectedInvIds.delete(id) : this.selectedInvIds.add(id);
  }

  selectAllPicker() {
    this.pickerError.set("");
    this.pickerFiltered().forEach(inv => this.selectedInvIds.add(inv.id));
  }

  clearPicker() {
    this.pickerError.set("");
    this.selectedInvIds.clear();
  }

  confirmPicker() {
    const selectedInvoices = this.allInvoices().filter(inv => this.selectedInvIds.has(inv.id));
    const distinctCustomerIds = new Set(selectedInvoices.map(inv => inv.customerId));
    if (distinctCustomerIds.size > 1) {
      this.pickerError.set("Selected invoices must belong to the same patient.");
      return;
    }

    if (selectedInvoices.length > 0) {
      const firstInv = selectedInvoices[0];
      if (!this.selectedCust() || this.selectedCust()!.id !== firstInv.customerId) {
        const parts = (firstInv.customerFullName ?? "").trim().split(/\s+/);
        const firstName = parts.slice(0, Math.max(1, parts.length - 1)).join(" ");
        const lastName = parts.length > 1 ? parts[parts.length - 1] : "";
        this.selectedCust.set({
          id: firstInv.customerId,
          firstName,
          lastName,
          active: true,
        } as Customer);
        this.addCustSearch = firstInv.customerFullName ?? "";
        this.adminSvc.getCustomer(firstInv.customerId).subscribe({
          next: c => {
            if (this.selectedCust()?.id === c.id) {
              this.selectedCust.set(c);
              this.addCustSearch = `${c.lastName}, ${c.firstName}`;
            }
          },
          error: () => { /* fallback customerFullName already set */ }
        });
      }
    }

    this.pickerError.set("");
    this.lastAddTip = this.parsedAddTip();
    this.addAmount = Number((this.addFinalDue() + this.lastAddTip).toFixed(2));
    this.showPicker.set(false);
  }

  onAddDiscountCodeChange(codeId: number | null) {
    if (codeId == null) {
      this.addDiscountCodeId = null;
      this.addDiscountCode = "";
      this.addDiscountType = "NONE";
      this.addDiscountValue = 0;
      this.lastAddTip = this.parsedAddTip();
      this.addAmount = Number((this.addFinalDue() + this.lastAddTip).toFixed(2));
      return;
    }
    const dc = this.discountCodes().find(d => d.id === codeId);
    if (dc) {
      this.addDiscountCodeId = dc.id;
      this.addDiscountCode = dc.code;
      this.addDiscountType = dc.discountType;
      this.addDiscountValue = Number(dc.discountValue ?? 0);
      this.lastAddTip = this.parsedAddTip();
      this.addAmount = Number((this.addFinalDue() + this.lastAddTip).toFixed(2));
    }
  }

  onAddDiscountValueChange() {
    if (this.addDiscountType === "PCT" && this.addDiscountValue > 100) {
      this.addDiscountValue = 100;
    }
    if (this.addDiscountValue < 0 || Number.isNaN(this.addDiscountValue)) {
      this.addDiscountValue = 0;
    }
    this.lastAddTip = this.parsedAddTip();
    this.addAmount = Number((this.addFinalDue() + this.lastAddTip).toFixed(2));
  }

  addDiscountApplied(): number {
    const gross = Math.max(0, this.selectedBalance());
    const val = Math.max(0, Number(this.addDiscountValue) || 0);
    if (this.addDiscountType === "FLAT") return Math.min(val, gross);
    if (this.addDiscountType === "PCT") return Math.min(gross, Number(((gross * val) / 100).toFixed(2)));
    return 0;
  }

  addFinalDue(): number {
    return Number(Math.max(0, this.selectedBalance() - this.addDiscountApplied()).toFixed(2));
  }

  selectedBalance(): number {
    let total = 0;
    this.selectedInvIds.forEach(id => {
      const inv = this.allInvoices().find(i => i.id === id);
      if (inv) total += Math.max(0, inv.balanceDue);
    });
    return total;
  }

  selectedInvNumbers(): string[] {
    const nums: string[] = [];
    this.selectedInvIds.forEach(id => {
      const inv = this.allInvoices().find(i => i.id === id);
      if (inv) nums.push(inv.invoiceNumber);
    });
    return nums;
  }

  // ── Add payment ───────────────────────────────────────────────
  openAddPayment() {
    this.resetStripeUi();
    this.selectedCust.set(null);
    this.addCustSearch = "";
    this.selectedInvIds.clear();
    this.addDate = localDateStr();
    this.addMethod = "CARD";
    this.addRef = "";
    this.addAmount = 0;
    this.addTipText = "0.00";
    this.lastAddTip = 0;
    this.addNotes = "";
    this.addDiscountCodeId = null;
    this.addDiscountCode = "";
    this.addDiscountType = "NONE";
    this.addDiscountValue = 0;
    this.addError.set("");
    this.billSvc.getInvoices().subscribe(inv => this.allInvoices.set(inv));
    this.loadStripeStatus();
    this.loadTenantFeatures();
    this.showAdd.set(true);
  }

  private loadTenantFeatures() {
    this.billSvc.getTenantFeatures().subscribe({
      next: res => this.addTipsEnabled.set(res?.features?.["ADD_TIPS"] === true),
      error: () => this.addTipsEnabled.set(false),
    });
  }

  showTipsColumn(): boolean {
    return this.addTipsEnabled() || this.payments().some(p => (p.tipAmount ?? 0) > 0);
  }

  parsedAddTip(): number {
    if (!this.addTipsEnabled()) return 0;
    const raw = Number(String(this.addTipText ?? "").replace(/[^0-9.-]/g, ""));
    if (!Number.isFinite(raw) || raw <= 0) return 0;
    return Number(raw.toFixed(2));
  }

  private lastAddTip = 0;

  onAddTipChange() {
    const newTip = this.parsedAddTip();
    const delta = Number((newTip - this.lastAddTip).toFixed(2));
    if (Math.abs(delta) >= 0.001) {
      const base = Math.max(0, Number(this.addAmount) || 0);
      this.addAmount = Number(Math.max(newTip, base + delta).toFixed(2));
      this.lastAddTip = newTip;
    }
  }

  normalizeAddTipInput() {
    this.onAddTipChange();
    this.addTipText = this.parsedAddTip().toFixed(2);
  }

  selectAllOnFocus(event: Event) {
    const input = event.target as HTMLInputElement | null;
    if (input) setTimeout(() => input.select(), 0);
  }

  addServicePaid(): number {
    const total = Math.max(0, Number(this.addAmount) || 0);
    return Number(Math.max(0, total - this.parsedAddTip()).toFixed(2));
  }

  addTotalAmount(): number {
    return Number(Math.max(0, Number(this.addAmount) || 0).toFixed(2));
  }

  addRemainingOutstanding(): number {
    return Number(Math.max(0, this.addFinalDue() + this.parsedAddTip()).toFixed(2));
  }

  private loadStripeStatus() {
    this.billSvc.getStripeConnectStatus().subscribe({
      next: s => {
        this.stripeStatus.set(s);
        if (!s?.enabled && this.isStripeMethod()) {
          this.addMethod = "CARD";
          this.resetStripeUi();
        }
      },
      error: () => {
        this.stripeStatus.set({ enabled: false, authenticated: false });
        if (this.isStripeMethod()) {
          this.addMethod = "CARD";
          this.resetStripeUi();
        }
      }
    });
  }

  closeAddModal() {
    this.resetStripeUi();
    this.showAdd.set(false);
  }

  ngOnDestroy() {
    this.resetStripeUi();
  }

  isStripeMethod(): boolean {
    return this.addMethod === "STRIPE_ONLINE" || this.addMethod === "STRIPE_TERMINAL";
  }

  stripePaymentsEnabled(): boolean {
    return this.stripeStatus()?.enabled === true;
  }

  isStripeReady(): boolean {
    const s = this.stripeStatus();
    return !!(s && s.enabled === true && s.authenticated === true);
  }

  onAddMethodChange(method: string) {
    this.resetStripeUi();
    this.addError.set("");
    if (method === "STRIPE_TERMINAL" && this.isStripeReady()) {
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

  private validateStripeAmountAndInvoices(): number | null {
    if (!this.selectedCust()?.id) { this.addError.set("Select a customer."); return null; }
    if (this.selectedInvIds.size === 0) { this.addError.set("Select at least one invoice to link."); return null; }
    if (!this.isStripeReady()) { this.addError.set("Enable and authenticate Stripe under Settings → Payment Settings first."); return null; }
    const total = Number((Number(this.addAmount ?? 0)).toFixed(2));
    const tip = this.parsedAddTip();
    if (!Number.isFinite(total) || total <= 0) {
      this.addError.set("Stripe payment amount must be greater than $0.00.");
      return null;
    }
    if (tip > 0 && total < tip) {
      this.addError.set(`Paid amount ($${total.toFixed(2)}) cannot be less than Tips ($${tip.toFixed(2)}).`);
      return null;
    }
    return total;
  }

  private buildStripeIntentPayload(paidTotal: number, readerId?: string) {
    return {
      invoiceIds: Array.from(this.selectedInvIds),
      amount: paidTotal,
      tipAmount: this.parsedAddTip(),
      readerId,
      discountCodeId: this.addDiscountCodeId,
      discountCode: this.addDiscountCode || null,
      discountType: this.addDiscountType,
      discountValue: this.addDiscountType === "NONE" ? 0 : Number(this.addDiscountValue || 0),
    };
  }

  prepareStripeOnline() {
    this.addError.set("");
    const paid = this.validateStripeAmountAndInvoices();
    if (paid == null) return;

    this.addSaving.set(true);
    this.billSvc.createStripeOnlineIntent(this.buildStripeIntentPayload(paid)).subscribe({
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
          setTimeout(() => this.stripePaymentEl?.mount("#add-payment-stripe-element"), 0);
        } catch (err: any) {
          this.addError.set(err?.message ?? "Unable to initialize Stripe card form.");
        }
        this.addSaving.set(false);
      },
      error: e => {
        this.addSaving.set(false);
        this.addError.set(e.error?.message ?? "Could not create Stripe PaymentIntent.");
      }
    });
  }

  async confirmStripeOnline() {
    if (!this.stripeClient || !this.stripeElements || !this.stripeIntentId) return;
    this.addSaving.set(true);
    this.addError.set("");
    try {
      const result = await this.stripeClient.confirmPayment({
        elements: this.stripeElements,
        redirect: "if_required",
      });
      if (result.error) {
        this.addSaving.set(false);
        this.addError.set(result.error.message ?? "Stripe payment failed. Payment was not recorded.");
        return;
      }
      this.verifyStripeIntent(this.stripeIntentId, true);
    } catch (err: any) {
      this.addSaving.set(false);
      this.addError.set(err?.message ?? "Stripe payment failed. Payment was not recorded.");
    }
  }

  startStripeTerminal() {
    this.addError.set("");
    const paid = this.validateStripeAmountAndInvoices();
    if (paid == null) return;
    const readerId = (this.selectedReaderId || "").trim();
    if (!readerId) { this.addError.set("Select or enter a Stripe Terminal reader ID."); return; }

    this.addSaving.set(true);
    this.billSvc.startStripeTerminalPayment(this.buildStripeIntentPayload(paid, readerId)).subscribe({
      next: res => {
        this.addSaving.set(false);
        this.stripeIntentId = res.paymentIntentId;
        this.terminalWaiting.set(true);
        this.terminalStatusMsg.set(`Payment sent to reader ${readerId} (${res.readerActionStatus}). Waiting for customer card tap/insert…`);
        this.pollTerminalVerification();
      },
      error: e => {
        this.addSaving.set(false);
        this.addError.set(e.error?.message ?? "Could not send payment to Terminal reader.");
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
          this.addError.set("Timed out waiting for Terminal reader confirmation. Payment was not recorded.");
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
          this.addSaving.set(false);
          this.stripeVerifiedRef.set(res.transactionId ?? intentId);
          this.showAdd.set(false);
          this.resetStripeUi();
          this.snack.open(`Stripe payment verified (${res.transactionId}).`, "×", { duration: 3500 });
          this.loadPayments();
          this.billSvc.getInvoices().subscribe(inv => this.allInvoices.set(inv));
          return;
        }
        if (singleShot) {
          this.addSaving.set(false);
          this.addError.set(res?.failureMessage ?? `Stripe payment status is "${res?.status ?? "incomplete"}". Payment was not recorded.`);
        } else if (res?.failureMessage || res?.status === "canceled") {
          this.stopTerminalPolling();
          this.addError.set(res?.failureMessage ?? "Terminal payment was canceled or declined. Payment was not recorded.");
        }
      },
      error: e => {
        if (singleShot) {
          this.addSaving.set(false);
          this.addError.set(e.error?.message ?? "Unable to verify Stripe payment.");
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

  saveAddPayment() {
    if (this.isStripeMethod()) {
      this.addError.set("Use the Stripe payment controls above to process and verify Stripe payments.");
      return;
    }
    if (!this.selectedCust()?.id) {
      this.addError.set("Select a customer."); return;
    }
    if (this.selectedInvIds.size === 0) {
      this.addError.set("Select at least one invoice to link."); return;
    }
    const total = Number((Number(this.addAmount ?? 0)).toFixed(2));
    const tip = this.parsedAddTip();
    const hasDiscount = this.addDiscountType !== "NONE" && this.addDiscountApplied() > 0;
    if (total < 0 || Number.isNaN(total) || (total === 0 && !hasDiscount)) {
      this.addError.set("Enter a valid amount."); return;
    }
    if (tip > 0 && total < tip) {
      this.addError.set(`Paid amount ($${total.toFixed(2)}) cannot be less than Tips ($${tip.toFixed(2)}).`); return;
    }

    this.addSaving.set(true);
    this.addError.set("");

    this.billSvc.postPayment({
      customerId: this.selectedCust()!.id,
      invoiceIds: Array.from(this.selectedInvIds),
      amount: total,
      tipAmount: tip,
      method: this.addMethod,
      reference: this.addRef,
      paymentDate: this.addDate,
      discountCodeId: this.addDiscountCodeId,
      discountCode: this.addDiscountCode || null,
      discountType: this.addDiscountType,
      discountValue: this.addDiscountType === "NONE" ? 0 : Number(this.addDiscountValue || 0),
      notes: this.addNotes,
    }).subscribe({
      next: () => {
        this.addSaving.set(false);
        this.showAdd.set(false);
        this.snack.open("Payment saved.", "×", { duration: 3000 });
        this.loadPayments();
        this.billSvc.getInvoices().subscribe(inv => this.allInvoices.set(inv));
      },
      error: e => {
        this.addSaving.set(false);
        this.addError.set(e.error?.message ?? "Could not save payment.");
      }
    });
  }

  // ── Receipt ───────────────────────────────────────────────────
  viewReceipt(p: Payment) {
    this.receiptPayment.set(p);
    this.showReceipt.set(true);
  }

  printReceipt() {
    const p = this.receiptPayment();
    if (!p) return;
    const fmt = (v: number) => Number(v || 0).toLocaleString("en-US", { style: "currency", currency: "USD" });
    printHtmlDocument(`<!DOCTYPE html><html><head><title>Receipt ${p.paymentNumber}</title></head>
      <body style="font-family:Georgia,serif;padding:30px;max-width:480px;margin:0 auto;color:#1f2937;">
        <div style="text-align:center;margin-bottom:14px;">
          <h2 style="color:#1a4a3a;margin:0;">${p.locationName || "Your Own CRM"}</h2>
          ${p.locationAddress ? `<p style="margin:4px 0 0;color:#4b5563;font-size:12px;">${p.locationAddress}</p>` : ""}
          <p style="margin:6px 0 0;color:#7a7a7a;font-size:11px;text-transform:uppercase;letter-spacing:.08em;">Payment Receipt</p>
        </div>
        <hr style="border:1px solid #e8dfd6;"/>
        <table style="width:100%;font-size:13px;margin:12px 0;border-collapse:collapse;">
          <tr><td style="padding:3px 0;"><b>Payment #:</b></td><td style="text-align:right;">${p.paymentNumber}</td></tr>
          <tr><td style="padding:3px 0;"><b>Date:</b></td><td style="text-align:right;">${p.paymentDate}</td></tr>
          <tr><td style="padding:3px 0;"><b>Customer:</b></td><td style="text-align:right;">${p.customerFullName}</td></tr>
          <tr><td style="padding:3px 0;"><b>Method:</b></td><td style="text-align:right;">${this.methodLabel(p.method)}</td></tr>
          ${p.reference ? `<tr><td style="padding:3px 0;"><b>Reference:</b></td><td style="text-align:right;">${p.reference}</td></tr>` : ""}
          ${p.invoiceNumbers?.length ? `<tr><td style="padding:3px 0;"><b>Invoice(s):</b></td><td style="text-align:right;">${p.invoiceNumbers.join(", ")}</td></tr>` : ""}
          ${p.chargeAmount != null ? `<tr><td style="padding:3px 0;"><b>Total Charge:</b></td><td style="text-align:right;">${fmt(p.chargeAmount)}</td></tr>` : ""}
          ${p.discountAmount && p.discountAmount > 0 ? `<tr><td style="padding:3px 0;"><b>Discount${p.discountCode ? ` (${p.discountCode})` : ""}:</b></td><td style="text-align:right;color:#1a4a3a;">−${fmt(p.discountAmount)}</td></tr>` : ""}
          ${(p.tipAmount ?? 0) > 0 ? `<tr><td style="padding:3px 0;"><b>Tips:</b></td><td style="text-align:right;">${fmt(p.tipAmount!)}</td></tr>` : ""}
        </table>
        <hr style="border:1px solid #e8dfd6;"/>
        <div style="display:flex;justify-content:space-between;font-size:18px;font-weight:700;color:#1a4a3a;padding:12px 0;">
          <span>Amount Paid</span>
          <span>${fmt(p.amount)}</span>
        </div>
        <p style="text-align:center;font-size:11px;color:#7a7a7a;margin-top:12px;">Thank you for your visit.</p>
      </body></html>`);
  }
}
