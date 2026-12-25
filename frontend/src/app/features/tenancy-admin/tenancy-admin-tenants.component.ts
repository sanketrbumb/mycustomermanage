import { Component, OnInit, computed, signal } from "@angular/core";
import { CommonModule } from "@angular/common";
import { FormsModule } from "@angular/forms";
import { Router } from "@angular/router";
import { TenancyAdminService, TenancyTenantSummary } from "../../core/services/tenancy-admin.service";

@Component({
  selector: "app-tenancy-admin-tenants",
  standalone: true,
  imports: [CommonModule, FormsModule],
  template: `
    <div>
      <div class="page-header">
        <div>
          <div class="page-title">Existing Tenants</div>
          <div class="page-subtitle">Select a tenant to manage CRM access, customer details, and features</div>
        </div>
        <div style="display:flex;gap:10px;">
          <button class="btn btn-outline" (click)="router.navigate(['/tenancy-admin'])">← Home</button>
          <button class="btn btn-primary" (click)="router.navigate(['/tenancy-admin/new-tenant'])">+ Create New Tenant</button>
        </div>
      </div>

      <div class="filters" style="margin-bottom:16px;">
        <input class="form-control" [ngModel]="search()" (ngModelChange)="search.set($event)"
               placeholder="🔍 Search by business name, slug, contact…" style="width:320px;" />
      </div>

      @if (loading()) {
        <div class="card" style="padding:36px;text-align:center;color:var(--ink-light);">Loading tenants…</div>
      } @else if (error()) {
        <div class="card" style="padding:24px;color:#9a1f17;background:#fde8e6;">{{ error() }}</div>
      } @else {
        <div class="card">
          <table class="crm-table">
            <thead>
              <tr>
                <th>Tenant</th>
                <th>Slug</th>
                <th>Customer Contact</th>
                <th>CRM Access</th>
                <th>Tips</th>
                <th>SMS</th>
                <th>Visit Note Type</th>
                <th>Action</th>
              </tr>
            </thead>
            <tbody>
              @for (t of filtered(); track t.id) {
                <tr class="tenant-row" (click)="openTenant(t.id)">
                  <td><strong>{{ t.name }}</strong></td>
                  <td><code>{{ t.slug }}</code></td>
                  <td>
                    <div>{{ t.contactName || "—" }}</div>
                    @if (t.contactEmail) {
                      <div style="font-size:11px;color:var(--ink-light);">{{ t.contactEmail }}</div>
                    }
                  </td>
                  <td>
                    <span class="badge" [ngClass]="t.active ? 'badge-success' : 'badge-danger'">
                      {{ t.active ? 'Enabled' : 'Disabled' }}
                    </span>
                  </td>
                  <td>
                    <span class="badge" [ngClass]="t.addTipsEnabled ? 'badge-info' : 'badge-neutral'">
                      {{ t.addTipsEnabled ? 'On' : 'Off' }}
                    </span>
                  </td>
                  <td>
                    <span class="badge" [ngClass]="t.smsEnabled ? 'badge-info' : 'badge-neutral'">
                      {{ t.smsEnabled ? 'On' : 'Off' }}
                    </span>
                  </td>
                  <td><span class="badge badge-neutral">{{ t.visitNoteTypeName || t.visitNoteType }}</span></td>
                  <td>
                    <button type="button" class="btn btn-outline btn-sm" (click)="$event.stopPropagation(); openTenant(t.id)">
                      Configure →
                    </button>
                  </td>
                </tr>
              }
              @if (!filtered().length) {
                <tr>
                  <td colspan="8" style="text-align:center;padding:32px;color:var(--ink-light);">
                    No tenants found.
                  </td>
                </tr>
              }
            </tbody>
          </table>
        </div>
      }
    </div>
  `,
  styles: [`
    .tenant-row { cursor: pointer; }
    .tenant-row:hover { background: var(--jade-mist); }
  `]
})
export class TenancyAdminTenantsComponent implements OnInit {
  tenants = signal<TenancyTenantSummary[]>([]);
  loading = signal(true);
  error = signal("");
  search = signal("");

  filtered = computed(() => {
    const q = this.search().trim().toLowerCase();
    if (!q) return this.tenants();
    return this.tenants().filter(t =>
      t.name.toLowerCase().includes(q)
      || t.slug.toLowerCase().includes(q)
      || (t.contactName || "").toLowerCase().includes(q)
      || (t.contactEmail || "").toLowerCase().includes(q)
    );
  });

  constructor(private adminSvc: TenancyAdminService, public router: Router) {}

  ngOnInit() {
    this.adminSvc.listTenants().subscribe({
      next: rows => {
        this.tenants.set(rows || []);
        this.loading.set(false);
      },
      error: err => {
        this.error.set(err?.error?.message ?? "Failed to load tenants.");
        this.loading.set(false);
      }
    });
  }

  openTenant(tenantId: string) {
    this.router.navigate(["/tenancy-admin/tenants", tenantId]);
  }
}
