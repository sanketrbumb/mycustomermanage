import { Component, signal } from "@angular/core";
import { CommonModule } from "@angular/common";
import { FormsModule } from "@angular/forms";
import { Router } from "@angular/router";
import { TenancyAdminService } from "../../core/services/tenancy-admin.service";

@Component({
  selector: "app-tenancy-admin-reset-password",
  standalone: true,
  imports: [CommonModule, FormsModule],
  template: `
    <div class="ta-reset-shell">
      <div class="ta-reset-card">
        <div class="ta-badge">FIRST-TIME SECURITY SETUP</div>
        <h1 class="ta-title">Reset Password Required</h1>
        <p class="ta-sub">
          You signed in with the initial setup credentials for
          <strong>{{ adminSvc.currentAdmin()?.username }}</strong>.
          Choose a new private password before accessing Tenancy Admin.
        </p>

        <form (ngSubmit)="submit()" class="ta-form">
          <div class="form-group">
            <label class="form-label">Current Password</label>
            <input class="form-control" type="password" [(ngModel)]="currentPassword"
                   name="currentPassword" autocomplete="current-password" required />
          </div>

          <div class="form-group">
            <label class="form-label">New Password (min 8 characters)</label>
            <input class="form-control" type="password" [(ngModel)]="newPassword"
                   name="newPassword" autocomplete="new-password" required />
          </div>

          <div class="form-group">
            <label class="form-label">Confirm New Password</label>
            <input class="form-control" type="password" [(ngModel)]="confirmPassword"
                   name="confirmPassword" autocomplete="new-password" required />
          </div>

          @if (error()) {
            <div class="ta-error">{{ error() }}</div>
          }

          <div class="ta-actions">
            <button type="button" class="btn btn-ghost" (click)="adminSvc.logout()">Sign Out</button>
            <button type="submit" class="btn btn-primary" [disabled]="saving()">
              {{ saving() ? "Updating…" : "Update Password & Continue" }}
            </button>
          </div>
        </form>
      </div>
    </div>
  `,
  styles: [`
    .ta-reset-shell {
      min-height: 100vh;
      display: flex;
      align-items: center;
      justify-content: center;
      padding: 24px;
      background: linear-gradient(135deg, #0b2b22 0%, #164437 55%, #1e5645 100%);
    }
    .ta-reset-card {
      width: 100%;
      max-width: 460px;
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
      color: #92400e;
      background: #fef3c7;
      padding: 4px 10px;
      border-radius: 999px;
      margin-bottom: 12px;
    }
    .ta-title {
      font-family: var(--font-display);
      font-size: 26px;
      color: var(--jade);
      margin: 0 0 8px;
    }
    .ta-sub {
      font-size: 13px;
      color: var(--ink-mid);
      line-height: 1.5;
      margin: 0 0 22px;
    }
    .ta-form {
      display: flex;
      flex-direction: column;
      gap: 14px;
    }
    .ta-error {
      padding: 10px 14px;
      border-radius: var(--radius);
      background: #fde8e6;
      border: 1px solid #f5c6c3;
      color: #9a1f17;
      font-size: 13px;
    }
    .ta-actions {
      display: flex;
      justify-content: space-between;
      align-items: center;
      margin-top: 6px;
      gap: 10px;
    }
  `]
})
export class TenancyAdminResetPasswordComponent {
  currentPassword = "";
  newPassword = "";
  confirmPassword = "";
  saving = signal(false);
  error = signal("");

  constructor(public adminSvc: TenancyAdminService, private router: Router) {}

  submit() {
    if (!this.currentPassword || this.newPassword.length < 8) {
      this.error.set("Enter your current password and a new password of at least 8 characters.");
      return;
    }
    if (this.newPassword !== this.confirmPassword) {
      this.error.set("New password and confirmation do not match.");
      return;
    }
    this.saving.set(true);
    this.error.set("");
    this.adminSvc.resetPassword(this.currentPassword, this.newPassword, this.confirmPassword).subscribe({
      next: () => {
        this.saving.set(false);
        this.router.navigate(["/tenancy-admin"]);
      },
      error: err => {
        this.saving.set(false);
        this.error.set(err?.error?.message ?? "Could not reset password.");
      }
    });
  }
}
