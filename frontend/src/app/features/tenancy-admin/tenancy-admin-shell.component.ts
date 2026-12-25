import { Component } from "@angular/core";
import { CommonModule } from "@angular/common";
import { RouterLink, RouterLinkActive, RouterOutlet } from "@angular/router";
import { TenancyAdminService } from "../../core/services/tenancy-admin.service";

@Component({
  selector: "app-tenancy-admin-shell",
  standalone: true,
  imports: [CommonModule, RouterOutlet, RouterLink, RouterLinkActive],
  template: `
    <div class="ta-shell">
      <header class="ta-header">
        <a class="ta-brand" routerLink="/tenancy-admin">
          <div class="ta-logo">✿</div>
          <div>
            <div class="ta-brand-name">Your Own CRM</div>
            <div class="ta-brand-sub">Tenancy Admin Portal</div>
          </div>
        </a>

        <nav class="ta-nav">
          <a class="ta-nav-link" routerLink="/tenancy-admin" routerLinkActive="active" [routerLinkActiveOptions]="{ exact: true }">
            Home
          </a>
          <a class="ta-nav-link" routerLink="/tenancy-admin/tenants" routerLinkActive="active">
            Existing Tenants
          </a>
          <a class="ta-nav-link" routerLink="/tenancy-admin/new-tenant" routerLinkActive="active">
            + New Tenant
          </a>
        </nav>

        <div class="ta-user">
          <span class="ta-user-pill">{{ adminSvc.currentAdmin()?.username }}</span>
          <button type="button" class="ta-signout" (click)="adminSvc.logout()">Sign out</button>
        </div>
      </header>

      <main class="ta-main">
        <router-outlet />
      </main>
    </div>
  `,
  styles: [`
    .ta-shell {
      min-height: 100vh;
      display: flex;
      flex-direction: column;
      background: var(--stone);
    }
    .ta-header {
      height: 60px;
      background: var(--jade);
      color: #fff;
      display: flex;
      align-items: center;
      justify-content: space-between;
      padding: 0 24px;
      gap: 20px;
      box-shadow: 0 2px 10px rgba(0, 0, 0, 0.16);
      flex-shrink: 0;
    }
    .ta-brand {
      display: flex;
      align-items: center;
      gap: 10px;
      text-decoration: none;
      color: #fff;
    }
    .ta-logo {
      width: 34px;
      height: 34px;
      border-radius: 8px;
      background: var(--gold);
      color: var(--jade);
      display: flex;
      align-items: center;
      justify-content: center;
      font-size: 18px;
    }
    .ta-brand-name {
      font-family: var(--font-display);
      font-size: 17px;
      font-weight: 700;
      line-height: 1.1;
    }
    .ta-brand-sub {
      font-size: 10px;
      letter-spacing: 0.08em;
      text-transform: uppercase;
      opacity: 0.78;
    }
    .ta-nav {
      display: flex;
      align-items: center;
      gap: 8px;
    }
    .ta-nav-link {
      color: rgba(255, 255, 255, 0.8);
      text-decoration: none;
      font-size: 13px;
      font-weight: 600;
      padding: 7px 13px;
      border-radius: 8px;
      transition: background 0.15s, color 0.15s;
    }
    .ta-nav-link:hover,
    .ta-nav-link.active {
      background: rgba(255, 255, 255, 0.15);
      color: #fff;
    }
    .ta-user {
      display: flex;
      align-items: center;
      gap: 12px;
      font-size: 13px;
    }
    .ta-user-pill {
      background: rgba(255, 255, 255, 0.14);
      padding: 4px 10px;
      border-radius: 999px;
      font-weight: 600;
    }
    .ta-signout {
      background: none;
      border: 1px solid rgba(255, 255, 255, 0.35);
      color: #fff;
      padding: 5px 11px;
      border-radius: 7px;
      font-size: 12px;
      cursor: pointer;
    }
    .ta-signout:hover {
      background: rgba(255, 255, 255, 0.12);
    }
    .ta-main {
      flex: 1;
      padding: 28px 24px;
      max-width: 1200px;
      width: 100%;
      margin: 0 auto;
    }
  `]
})
export class TenancyAdminShellComponent {
  constructor(public adminSvc: TenancyAdminService) {}
}
