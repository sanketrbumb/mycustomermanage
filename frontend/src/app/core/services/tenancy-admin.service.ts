import { Injectable, computed, signal } from "@angular/core";
import { HttpClient } from "@angular/common/http";
import { Router } from "@angular/router";
import { Observable, tap } from "rxjs";
import { environment } from "../../../environments/environment";

export interface TenancyAdminUser {
  username: string;
  mustResetPassword: boolean;
}

export interface TenancyTenantSummary {
  id: string;
  name: string;
  slug: string;
  active: boolean;
  subscriptionStatus?: string;
  planId?: string | null;
  visitNoteType: string;
  visitNoteTypeName: string;
  addTipsEnabled: boolean;
  membershipEnabled?: boolean;
  insurancesEnabled?: boolean;
  smsEnabled: boolean;
  contactName?: string;
  contactEmail?: string;
  contactPhone?: string;
  createdAt?: string;
}

export interface TenancyTenantDetail {
  tenant: {
    id: string;
    name: string;
    slug: string;
    timezone: string;
    currencyCode: string;
    active: boolean;
    subscriptionStatus: string;
    planId?: string | null;
    visitNoteType: string;
    createdAt?: string;
  };
  customerDetails: {
    contactName: string;
    contactEmail: string;
    contactPhone: string;
    businessAddress: string;
    city: string;
    state: string;
    zip: string;
    notes: string;
  };
  features: Record<string, boolean>;
  featureItems: Array<{ key: string; label: string; description: string; enabled: boolean }>;
  tipChargeCodeId?: number | null;
  tipChargeCode?: string | null;
  tipChargeCodeDescription?: string | null;
  chargeCodes: Array<{ id: number; code: string; description: string }>;
  smsSettings: {
    smsEnabled: boolean;
    senderNumber: string;
    monthlySmsLimit: number;
    apiKeyConfigured: boolean;
  };
  visitNoteTypes: Array<{
    code: string;
    name: string;
    description: string;
    isDefault: boolean;
    active: boolean;
  }>;
}

const TOKEN_KEY = "tenancy_admin_jwt";
const USER_KEY = "tenancy_admin_user";

@Injectable({ providedIn: "root" })
export class TenancyAdminService {
  private base = `${environment.apiUrl}/tenancy-admin`;
  private _token = signal<string | null>(localStorage.getItem(TOKEN_KEY));
  private _user = signal<TenancyAdminUser | null>(this.readStoredUser());
  private loggingOut = false;

  readonly currentAdmin = this._user.asReadonly();
  readonly isLoggedIn = computed(() => !!this._token() && !!this._user());
  readonly mustResetPassword = computed(() => this._user()?.mustResetPassword === true);

  constructor(private http: HttpClient, private router: Router) {}

  private readStoredUser(): TenancyAdminUser | null {
    const raw = localStorage.getItem(USER_KEY);
    if (!raw) return null;
    try {
      return JSON.parse(raw);
    } catch {
      return null;
    }
  }

  getToken(): string | null {
    return this._token();
  }

  login(username: string, password: string): Observable<{ accessToken: string; username: string; mustResetPassword: boolean }> {
    return this.http.post<{ accessToken: string; username: string; mustResetPassword: boolean }>(
      `${this.base}/auth/login`,
      { username, password }
    ).pipe(
      tap(res => {
        this.loggingOut = false;
        const user: TenancyAdminUser = {
          username: res.username,
          mustResetPassword: res.mustResetPassword === true,
        };
        this._token.set(res.accessToken);
        this._user.set(user);
        localStorage.setItem(TOKEN_KEY, res.accessToken);
        localStorage.setItem(USER_KEY, JSON.stringify(user));
      })
    );
  }

  resetPassword(currentPassword: string, newPassword: string, confirmPassword: string) {
    return this.http.post<{ accessToken: string; username: string; mustResetPassword: boolean; message: string }>(
      `${this.base}/auth/reset-password`,
      { currentPassword, newPassword, confirmPassword }
    ).pipe(
      tap(res => {
        const user: TenancyAdminUser = {
          username: res.username,
          mustResetPassword: res.mustResetPassword === true,
        };
        this._token.set(res.accessToken);
        this._user.set(user);
        localStorage.setItem(TOKEN_KEY, res.accessToken);
        localStorage.setItem(USER_KEY, JSON.stringify(user));
      })
    );
  }

  refreshMe() {
    return this.http.get<TenancyAdminUser>(`${this.base}/auth/me`).pipe(
      tap(res => {
        const user: TenancyAdminUser = {
          username: res.username,
          mustResetPassword: res.mustResetPassword === true,
        };
        this._user.set(user);
        localStorage.setItem(USER_KEY, JSON.stringify(user));
      })
    );
  }

  logout() {
    if (this.loggingOut) return;
    this.loggingOut = true;
    const token = this._token();
    if (token) {
      this.http.post(`${this.base}/auth/logout`, {}).subscribe({ error: () => {} });
    }
    this._token.set(null);
    this._user.set(null);
    localStorage.removeItem(TOKEN_KEY);
    localStorage.removeItem(USER_KEY);
    this.router.navigate(["/tenancy-admin/login"]).then(
      () => { this.loggingOut = false; },
      () => { this.loggingOut = false; }
    );
  }

  // ── Tenants ───────────────────────────────────────────────────────────────

  listTenants(): Observable<TenancyTenantSummary[]> {
    return this.http.get<TenancyTenantSummary[]>(`${this.base}/tenants`);
  }

  checkSlug(slug: string): Observable<{ slug: string; available: boolean }> {
    return this.http.get<{ slug: string; available: boolean }>(
      `${this.base}/tenants/check-slug?slug=${encodeURIComponent(slug)}`
    );
  }

  createTenant(payload: any): Observable<{ tenantId: string; orgName: string; slug: string; workspaceUrl: string; username: string; message: string }> {
    return this.http.post<{ tenantId: string; orgName: string; slug: string; workspaceUrl: string; username: string; message: string }>(
      `${this.base}/tenants`,
      payload
    );
  }

  getTenantDetail(tenantId: string): Observable<TenancyTenantDetail> {
    return this.http.get<TenancyTenantDetail>(`${this.base}/tenants/${tenantId}`);
  }

  updateTenantProfile(tenantId: string, payload: any): Observable<TenancyTenantDetail> {
    return this.http.put<TenancyTenantDetail>(`${this.base}/tenants/${tenantId}/profile`, payload);
  }

  updateTenantFeatures(tenantId: string, payload: { featureKey: string; enabled: boolean; tipChargeCodeId?: number | null }): Observable<TenancyTenantDetail> {
    return this.http.put<TenancyTenantDetail>(`${this.base}/tenants/${tenantId}/features`, payload);
  }

  updateTenantSmsSettings(
    tenantId: string,
    payload: { smsEnabled: boolean; senderNumber: string; apiKey?: string; clearApiKey?: boolean; monthlySmsLimit: number }
  ): Observable<TenancyTenantDetail> {
    return this.http.put<TenancyTenantDetail>(`${this.base}/tenants/${tenantId}/sms-settings`, payload);
  }

  updateTenantVisitNoteType(tenantId: string, visitNoteType: string): Observable<TenancyTenantDetail> {
    return this.http.put<TenancyTenantDetail>(`${this.base}/tenants/${tenantId}/visit-note-type`, { visitNoteType });
  }

  createVisitNoteType(payload: { code: string; name: string; description: string }) {
    return this.http.post<any[]>(`${this.base}/visit-note-types`, payload);
  }
}
