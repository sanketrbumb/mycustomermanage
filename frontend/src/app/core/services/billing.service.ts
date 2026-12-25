import { Injectable } from "@angular/core";
import { HttpClient, HttpParams } from "@angular/common/http";
import { Observable, tap } from "rxjs";
import { environment } from "../../../environments/environment";
import { Invoice, ReportSummary } from "../../shared/models/invoice.model";

@Injectable({ providedIn: "root" })
export class BillingService {
  private base = environment.apiUrl;
  constructor(private http: HttpClient) {}

  // ── Invoices ─────────────────────────────────────────────────
  getInvoices(params?: any): Observable<Invoice[]> {
    return this.http.get<Invoice[]>(`${this.base}/invoices`, { params });
  }
  getInvoice(id: number): Observable<Invoice> {
    return this.http.get<Invoice>(`${this.base}/invoices/${id}`);
  }
  createInvoice(req: any): Observable<Invoice> {
    return this.http.post<Invoice>(`${this.base}/invoices`, req);
  }
  updateInvoice(id: number, req: any): Observable<Invoice> {
    return this.http.put<Invoice>(`${this.base}/invoices/${id}`, req);
  }
  voidInvoice(id: number): Observable<void> {
    return this.http.delete<void>(`${this.base}/invoices/${id}`);
  }
  generateFromAppointment(apptId: number): Observable<Invoice> {
    return this.http.post<Invoice>(`${this.base}/invoices/from-appointment/${apptId}`, {});
  }

  // ── Payments ─────────────────────────────────────────────────
  getPayments(params?: any): Observable<any[]> {
    return this.http.get<any[]>(`${this.base}/payments`, { params });
  }
  postPayment(req: any): Observable<any> {
    return this.http.post<any>(`${this.base}/payments`, req);
  }

  // ── Stripe Connect / customer payments ──────────────────────────────
  getStripeConnectStatus(): Observable<any> {
    return this.http.get<any>(`${this.base}/stripe/connect/status`);
  }
  getTenantFeatures(): Observable<{ features: Record<string, boolean>; items: any[]; tipChargeCodeId?: number | null; tipChargeCode?: string | null; tipChargeCodeDescription?: string | null; visitNoteType?: string; visitNoteTypeName?: string }> {
    return this.http.get<{ features: Record<string, boolean>; items: any[]; tipChargeCodeId?: number | null; tipChargeCode?: string | null; tipChargeCodeDescription?: string | null; visitNoteType?: string; visitNoteTypeName?: string }>(`${this.base}/settings/features`);
  }
  updateTenantFeature(featureKey: string, enabled: boolean, tipChargeCodeId?: number | null): Observable<any> {
    const body: any = { enabled };
    if (tipChargeCodeId !== undefined) body.tipChargeCodeId = tipChargeCodeId;
    return this.http.put<any>(`${this.base}/settings/features/${featureKey}`, body);
  }
  updateStripeSettings(enabled: boolean): Observable<any> {
    return this.http.put<any>(`${this.base}/stripe/connect/settings`, { enabled });
  }
  getStripeActivity(): Observable<any[]> {
    return this.http.get<any[]>(`${this.base}/stripe/connect/activity`);
  }
  saveStripeCredentials(credentials: { publishableKey: string; secretKey: string; webhookSecret: string }): Observable<any> {
    return this.http.post<any>(`${this.base}/stripe/connect/credentials`, credentials);
  }
  getStripeTerminalReaders(): Observable<any[]> {
    return this.http.get<any[]>(`${this.base}/stripe/terminal/readers`);
  }
  createStripeOnlineIntent(reqOrInvoiceId: number | any): Observable<any> {
    const body = typeof reqOrInvoiceId === "number" ? { invoiceId: reqOrInvoiceId } : { ...reqOrInvoiceId };
    const attempt = this.withStripeAttemptKey(body, "online");
    return this.http.post<any>(`${this.base}/stripe/payments/online-intent`, attempt.body).pipe(
      tap(res => this.rememberStripeAttempt(res?.paymentIntentId, attempt.storageKey))
    );
  }
  startStripeTerminalPayment(reqOrInvoiceId: number | any, readerId?: string): Observable<any> {
    const body = typeof reqOrInvoiceId === "number" ? { invoiceId: reqOrInvoiceId, readerId } : { ...reqOrInvoiceId };
    const attempt = this.withStripeAttemptKey(body, "terminal");
    return this.http.post<any>(`${this.base}/stripe/payments/terminal`, attempt.body).pipe(
      tap(res => this.rememberStripeAttempt(res?.paymentIntentId, attempt.storageKey))
    );
  }
  verifyStripePayment(paymentIntentId: string): Observable<any> {
    return this.http.post<any>(`${this.base}/stripe/payments/verify`, { paymentIntentId }).pipe(
      tap(res => {
        if (res?.verified === true) {
          const mapKey = `stripe_pi_attempt:${paymentIntentId}`;
          const storageKey = localStorage.getItem(mapKey);
          if (storageKey) localStorage.removeItem(storageKey);
          localStorage.removeItem(mapKey);
        }
      })
    );
  }

  private withStripeAttemptKey(body: any, mode: "online" | "terminal"): { body: any; storageKey: string } {
    const invoiceIds = Array.isArray(body.invoiceIds) ? [...body.invoiceIds].sort((a, b) => a - b) : [];
    let tenantScope = "unknown-tenant";
    try { tenantScope = JSON.parse(localStorage.getItem("current_user") ?? "{}").tenantId ?? tenantScope; } catch { /* keep isolated fallback scope */ }
    const scope = [tenantScope, mode, body.invoiceId ?? "", invoiceIds.join(","), body.appointmentId ?? "",
      body.amount ?? "", body.tipAmount ?? "", body.discountCodeId ?? "", body.discountCode ?? "",
      body.discountType ?? "", body.discountValue ?? ""].join("|");
    const storageKey = `stripe_attempt:${scope}`;
    let attemptId = localStorage.getItem(storageKey);
    if (!attemptId) {
      attemptId = typeof crypto !== "undefined" && "randomUUID" in crypto
        ? crypto.randomUUID()
        : `${Date.now()}-${Math.random().toString(16).slice(2)}-${Math.random().toString(16).slice(2)}`;
      localStorage.setItem(storageKey, attemptId);
    }
    return { body: { ...body, idempotencyKey: attemptId }, storageKey };
  }

  private rememberStripeAttempt(paymentIntentId: string | undefined, storageKey: string): void {
    if (paymentIntentId) localStorage.setItem(`stripe_pi_attempt:${paymentIntentId}`, storageKey);
  }

  // ── Reports ──────────────────────────────────────────────────
  getDailyReport(date: string): Observable<ReportSummary> {
    return this.http.get<ReportSummary>(`${this.base}/reports/daily`,
      { params: new HttpParams().set("date", date) });
  }
  getMonthlyReport(year: number, month: number): Observable<ReportSummary> {
    return this.http.get<ReportSummary>(`${this.base}/reports/monthly`,
      { params: new HttpParams().set("year", String(year)).set("month", String(month)) });
  }
  getYtdReport(year: number): Observable<ReportSummary> {
    return this.http.get<ReportSummary>(`${this.base}/reports/ytd`,
      { params: new HttpParams().set("year", String(year)) });
  }
}
