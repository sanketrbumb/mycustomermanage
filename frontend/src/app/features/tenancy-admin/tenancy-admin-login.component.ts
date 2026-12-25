import { Component, signal } from "@angular/core";
import { CommonModule } from "@angular/common";
import { FormsModule } from "@angular/forms";
import { Router } from "@angular/router";
import { TenancyAdminService } from "../../core/services/tenancy-admin.service";

@Component({
  selector: "app-tenancy-admin-login",
  standalone: true,
  imports: [CommonModule, FormsModule],
  template: `
    <div class="ta-login-shell">
      <div class="ta-login-card">
        <div class="ta-badge">COMPANY INTERNAL PORTAL</div>
        <h1 class="ta-title">Tenancy Admin</h1>
        <p class="ta-sub">Authorized company administrators only.</p>

        <form (ngSubmit)="submit()" class="ta-form">
          <div class="form-group">
            <label class="form-label">Username</label>
            <input class="form-control" [(ngModel)]="username" name="username"
                   autocomplete="username" placeholder="Enter admin username" required />
          </div>

          <div class="form-group">
            <label class="form-label">Password</label>
            <input class="form-control" type="password" [(ngModel)]="password" name="password"
                   autocomplete="current-password" placeholder="Enter password" required />
          </div>

          @if (error()) {
            <div class="ta-error">{{ error() }}</div>
          }

          <button class="btn btn-primary ta-submit" type="submit" [disabled]="loading()">
            {{ loading() ? "Signing in…" : "Sign In to Tenancy Admin" }}
          </button>
        </form>
      </div>
    </div>
  `,
  styles: [`
    .ta-login-shell {
      min-height: 100vh;
      display: flex;
      align-items: center;
      justify-content: center;
      padding: 24px;
      background: linear-gradient(135deg, #0b2b22 0%, #164437 55%, #1e5645 100%);
    }
    .ta-login-card {
      width: 100%;
      max-width: 420px;
      background: #fff;
      border-radius: 14px;
      padding: 36px 34px;
      box-shadow: 0 24px 60px rgba(0, 0, 0, 0.28);
    }
    .ta-badge {
      display: inline-block;
      font-size: 10px;
      font-weight: 700;
      letter-spacing: 0.1em;
      color: var(--jade);
      background: var(--jade-mist);
      padding: 4px 10px;
      border-radius: 999px;
      margin-bottom: 12px;
    }
    .ta-title {
      font-family: var(--font-display);
      font-size: 28px;
      color: var(--jade);
      margin: 0 0 6px;
    }
    .ta-sub {
      font-size: 13px;
      color: var(--ink-light);
      margin: 0 0 24px;
    }
    .ta-form {
      display: flex;
      flex-direction: column;
      gap: 16px;
    }
    .ta-error {
      padding: 10px 14px;
      border-radius: var(--radius);
      background: #fde8e6;
      border: 1px solid #f5c6c3;
      color: #9a1f17;
      font-size: 13px;
    }
    .ta-submit {
      width: 100%;
      justify-content: center;
      padding: 11px 18px;
      font-size: 14px;
    }
  `]
})
export class TenancyAdminLoginComponent {
  username = "";
  password = "";
  loading = signal(false);
  error = signal("");

  constructor(private adminSvc: TenancyAdminService, private router: Router) {
    if (this.adminSvc.isLoggedIn()) {
      this.router.navigate([this.adminSvc.mustResetPassword() ? "/tenancy-admin/reset-password" : "/tenancy-admin"]);
    }
  }

  submit() {
    if (!this.username.trim() || !this.password) {
      this.error.set("Enter both username and password.");
      return;
    }
    this.loading.set(true);
    this.error.set("");
    this.adminSvc.login(this.username.trim(), this.password).subscribe({
      next: res => {
        this.loading.set(false);
        this.router.navigate([res.mustResetPassword ? "/tenancy-admin/reset-password" : "/tenancy-admin"]);
      },
      error: err => {
        this.loading.set(false);
        this.error.set(err?.error?.message ?? "Invalid credentials.");
      }
    });
  }
}
