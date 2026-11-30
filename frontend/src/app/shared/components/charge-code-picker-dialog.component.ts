import { Component, OnInit, signal } from "@angular/core";
import { CommonModule } from "@angular/common";
import { FormsModule } from "@angular/forms";
import { MatDialogModule, MatDialogRef } from "@angular/material/dialog";
import { AdminService } from "../../core/services/admin.service";
import { ChargeCode } from "../models/admin.model";

@Component({
  selector: "app-charge-code-picker-dialog",
  standalone: true,
  imports: [CommonModule, FormsModule, MatDialogModule],
  template: `
    <div class="picker-modal">
      <div class="modal-header">
        <h3>Select Charge Code</h3>
        <button class="close-btn" (click)="dialogRef.close(null)">✕</button>
      </div>
      <div class="modal-body">
        <div style="margin-bottom:12px;">
          <input class="form-control" [(ngModel)]="search"
                 placeholder="🔍 Search by charge code or description…"
                 autocomplete="off"/>
        </div>
        @if (loading()) {
          <div class="picker-state">Loading Charge Master…</div>
        } @else if (error()) {
          <div class="picker-state picker-err">{{ error() }}</div>
        } @else if (!filtered().length) {
          <div class="picker-state">
            @if (codes().length) {
              No charge codes match "{{ search }}".
            } @else {
              No active charge codes configured. Add them under Admin → Library → Charge Master.
            }
          </div>
        } @else {
          <div class="picker-table-wrap">
            <table class="crm-table picker-table">
              <thead>
                <tr>
                  <th>Charge Code</th>
                  <th>Description</th>
                  <th>Units</th>
                  <th style="text-align:right;">Charge</th>
                  <th style="width:80px;"></th>
                </tr>
              </thead>
              <tbody>
                @for (cc of filtered(); track cc.id) {
                  <tr class="picker-row" (click)="select(cc)">
                    <td><code class="cc-badge">{{ cc.code }}</code></td>
                    <td>{{ cc.description }}</td>
                    <td>{{ cc.unit || "1" }}</td>
                    <td style="text-align:right;font-weight:600;">{{ cc.unitPrice | currency }}</td>
                    <td style="text-align:right;">
                      <button type="button" class="btn btn-outline btn-sm" (click)="$event.stopPropagation(); select(cc)">
                        Select
                      </button>
                    </td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        }
      </div>
      <div class="modal-footer">
        <button class="btn btn-ghost" (click)="dialogRef.close(null)">Cancel</button>
      </div>
    </div>
  `,
  styles: [`
    .picker-modal { display:flex; flex-direction:column; max-height:80vh; }
    .modal-header { padding:16px 22px 12px; border-bottom:1px solid var(--stone-mid); display:flex; align-items:center; justify-content:space-between; }
    .modal-header h3 { font-family:var(--font-display); font-size:21px; color:var(--jade); margin:0; }
    .modal-body { padding:16px 22px; overflow-y:auto; flex:1; }
    .modal-footer { padding:12px 22px; border-top:1px solid var(--stone-mid); display:flex; justify-content:flex-end; }
    .picker-state { padding:24px; text-align:center; font-size:13px; color:var(--ink-light); }
    .picker-err { color:var(--danger); }
    .picker-table-wrap { border:1px solid var(--stone-mid); border-radius:var(--radius-lg); overflow:hidden; max-height:400px; overflow-y:auto; }
    .picker-row { cursor:pointer; }
    .picker-row:hover { background:var(--jade-mist); }
    .cc-badge { font-size:12px; background:var(--stone); padding:2px 7px; border-radius:4px; font-weight:600; color:var(--jade); }
  `]
})
export class ChargeCodePickerDialogComponent implements OnInit {
  loading = signal(true);
  error = signal("");
  codes = signal<ChargeCode[]>([]);
  search = "";

  constructor(
    public dialogRef: MatDialogRef<ChargeCodePickerDialogComponent>,
    private adminSvc: AdminService
  ) {}

  ngOnInit(): void {
    this.adminSvc.getChargeCodes(true).subscribe({
      next: rows => {
        this.codes.set(rows || []);
        this.loading.set(false);
      },
      error: err => {
        this.error.set(err?.error?.message || "Failed to load charge codes.");
        this.loading.set(false);
      }
    });
  }

  filtered(): ChargeCode[] {
    const q = this.search.trim().toLowerCase();
    if (!q) return this.codes();
    return this.codes().filter(c =>
      c.code.toLowerCase().includes(q) ||
      c.description.toLowerCase().includes(q)
    );
  }

  select(cc: ChargeCode): void {
    this.dialogRef.close(cc);
  }
}
