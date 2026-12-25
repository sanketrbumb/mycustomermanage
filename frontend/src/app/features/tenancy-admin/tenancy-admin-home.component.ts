import { Component } from "@angular/core";
import { CommonModule } from "@angular/common";
import { Router } from "@angular/router";

@Component({
  selector: "app-tenancy-admin-home",
  standalone: true,
  imports: [CommonModule],
  template: `
    <div class="ta-home">
      <div class="ta-home-hdr">
        <h1>Tenancy Management</h1>
        <p>Select an existing tenant to configure customer details and features, or onboard a new tenant.</p>
      </div>

      <div class="ta-choice-grid">
        <div class="ta-choice-card" (click)="router.navigate(['/tenancy-admin/tenants'])">
          <div class="ta-choice-icon">🏢</div>
          <h2>Select Existing Tenant</h2>
          <p>
            Browse all registered tenants, update encrypted customer onboarding details,
            enable or disable CRM access, configure Payment Tips, SMS credentials, and Visit Note Types.
          </p>
          <button type="button" class="btn btn-primary">Browse Tenants →</button>
        </div>

        <div class="ta-choice-card ta-choice-new" (click)="router.navigate(['/tenancy-admin/new-tenant'])">
          <div class="ta-choice-icon">✨</div>
          <h2>Create New Tenant</h2>
          <p>
            Launch the guided step-by-step tenant registration wizard to provision a new practice workspace
            and its initial Super Admin account.
          </p>
          <button type="button" class="btn btn-outline">Create New Tenant →</button>
        </div>
      </div>
    </div>
  `,
  styles: [`
    .ta-home-hdr {
      margin-bottom: 26px;
    }
    .ta-home-hdr h1 {
      font-family: var(--font-display);
      font-size: 30px;
      color: var(--jade);
      margin: 0 0 6px;
    }
    .ta-home-hdr p {
      font-size: 14px;
      color: var(--ink-light);
      margin: 0;
    }
    .ta-choice-grid {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(300px, 1fr));
      gap: 20px;
    }
    .ta-choice-card {
      background: #fff;
      border: 1px solid var(--stone-mid);
      border-radius: var(--radius-lg);
      padding: 28px;
      box-shadow: var(--shadow-sm);
      cursor: pointer;
      display: flex;
      flex-direction: column;
      align-items: flex-start;
      gap: 12px;
      transition: transform 0.15s, box-shadow 0.15s, border-color 0.15s;
    }
    .ta-choice-card:hover {
      transform: translateY(-2px);
      box-shadow: var(--shadow-lg);
      border-color: var(--jade);
    }
    .ta-choice-icon {
      width: 48px;
      height: 48px;
      border-radius: 12px;
      background: var(--jade-mist);
      display: flex;
      align-items: center;
      justify-content: center;
      font-size: 24px;
    }
    .ta-choice-card h2 {
      margin: 0;
      font-size: 20px;
      color: var(--ink);
    }
    .ta-choice-card p {
      margin: 0 0 6px;
      font-size: 13px;
      color: var(--ink-light);
      line-height: 1.55;
      flex: 1;
    }
  `]
})
export class TenancyAdminHomeComponent {
  constructor(public router: Router) {}
}
