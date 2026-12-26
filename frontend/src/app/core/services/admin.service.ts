import { Injectable } from "@angular/core";
import { HttpClient } from "@angular/common/http";
import { Observable } from "rxjs";
import { environment } from "../../../environments/environment";
import { User, Resource, VisitType, VisitStatus, Location, Customer, CustomerInsurance, ExternalProvider, Insurance, ReminderTemplate, SupportedLanguage, ChargeCode, DiscountCode } from "../../shared/models/admin.model";

@Injectable({ providedIn: "root" })
export class AdminService {
  private base = environment.apiUrl;

  constructor(private http: HttpClient) {}

  // ── Users ─────────────────────────────────────────────────
  getUsers():                          Observable<User[]>   { return this.http.get<User[]>(`${this.base}/users`); }
  createUser(u: any):                  Observable<User>     { return this.http.post<User>(`${this.base}/users`, u); }
  updateUser(id: number, u: any):      Observable<User>     { return this.http.put<User>(`${this.base}/users/${id}`, u); }
  deleteUser(id: number):              Observable<void>     { return this.http.delete<void>(`${this.base}/users/${id}`); }
  getRoles():                          Observable<any[]>    { return this.http.get<any[]>(`${this.base}/roles`); }

  // ── Resources ─────────────────────────────────────────────
  getResources():                      Observable<Resource[]>  { return this.http.get<Resource[]>(`${this.base}/resources`); }
  createResource(r: any):              Observable<Resource>    { return this.http.post<Resource>(`${this.base}/resources`, r); }
  updateResource(id: number, r: any):  Observable<Resource>    { return this.http.put<Resource>(`${this.base}/resources/${id}`, r); }

  // ── Visit Types ───────────────────────────────────────────
  getVisitTypes():                     Observable<VisitType[]>  { return this.http.get<VisitType[]>(`${this.base}/visit-types`); }
  createVisitType(v: any):             Observable<VisitType>    { return this.http.post<VisitType>(`${this.base}/visit-types`, v); }
  updateVisitType(id: number, v: any): Observable<VisitType>    { return this.http.put<VisitType>(`${this.base}/visit-types/${id}`, v); }

  // ── Library / Charge Codes ────────────────────────────────
  getChargeCodes(activeOnly = false):  Observable<ChargeCode[]> {
    return this.http.get<ChargeCode[]>(`${this.base}/charge-codes${activeOnly ? '?activeOnly=true' : ''}`);
  }
  createChargeCode(cc: Partial<ChargeCode>): Observable<ChargeCode> {
    return this.http.post<ChargeCode>(`${this.base}/charge-codes`, cc);
  }
  updateChargeCode(id: number, cc: Partial<ChargeCode>): Observable<ChargeCode> {
    return this.http.put<ChargeCode>(`${this.base}/charge-codes/${id}`, cc);
  }
  deleteChargeCode(id: number): Observable<void> {
    return this.http.delete<void>(`${this.base}/charge-codes/${id}`);
  }

  // ── Library / Discount Codes ──────────────────────────────
  getDiscountCodes(activeOnly = false): Observable<DiscountCode[]> {
    return this.http.get<DiscountCode[]>(`${this.base}/discount-codes${activeOnly ? '?activeOnly=true' : ''}`);
  }
  createDiscountCode(dc: Partial<DiscountCode>): Observable<DiscountCode> {
    return this.http.post<DiscountCode>(`${this.base}/discount-codes`, dc);
  }
  updateDiscountCode(id: number, dc: Partial<DiscountCode>): Observable<DiscountCode> {
    return this.http.put<DiscountCode>(`${this.base}/discount-codes/${id}`, dc);
  }
  deleteDiscountCode(id: number): Observable<void> {
    return this.http.delete<void>(`${this.base}/discount-codes/${id}`);
  }

  // ── Library / Insurances ──────────────────────────────────
  getInsurances(activeOnly = false, q = ""): Observable<Insurance[]> {
    const params: Record<string, string> = {};
    if (activeOnly) params["activeOnly"] = "true";
    if (q.trim()) params["q"] = q.trim();
    return this.http.get<Insurance[]>(`${this.base}/insurances`, { params });
  }
  createInsurance(ins: Partial<Insurance>): Observable<Insurance> {
    return this.http.post<Insurance>(`${this.base}/insurances`, ins);
  }
  updateInsurance(id: number, ins: Partial<Insurance>): Observable<Insurance> {
    return this.http.put<Insurance>(`${this.base}/insurances/${id}`, ins);
  }
  deleteInsurance(id: number): Observable<void> {
    return this.http.delete<void>(`${this.base}/insurances/${id}`);
  }

  // ── Visit Statuses ────────────────────────────────────────
  getVisitStatuses():                  Observable<VisitStatus[]> { return this.http.get<VisitStatus[]>(`${this.base}/visit-statuses`); }
  createVisitStatus(s: any):           Observable<VisitStatus>   { return this.http.post<VisitStatus>(`${this.base}/visit-statuses`, s); }
  updateVisitStatus(id: number, s: any): Observable<VisitStatus> { return this.http.put<VisitStatus>(`${this.base}/visit-statuses/${id}`, s); }

  // ── Locations ─────────────────────────────────────────────
  getLocations():                      Observable<Location[]>  { return this.http.get<Location[]>(`${this.base}/locations`); }
  createLocation(l: any):              Observable<Location>    { return this.http.post<Location>(`${this.base}/locations`, l); }
  updateLocation(id: number, l: any):  Observable<Location>    { return this.http.put<Location>(`${this.base}/locations/${id}`, l); }

  // ── Customers ─────────────────────────────────────────────
  searchCustomers(q: string):          Observable<Customer[]>  {
    return this.http.get<Customer[]>(`${this.base}/customers`, { params: { q } });
  }
  getCustomer(id: number):             Observable<Customer>    { return this.http.get<Customer>(`${this.base}/customers/${id}`); }
  createCustomer(c: any):              Observable<Customer>    { return this.http.post<Customer>(`${this.base}/customers`, c); }
  updateCustomer(id: number, c: any):  Observable<Customer>    { return this.http.put<Customer>(`${this.base}/customers/${id}`, c); }
  getCustomerPicture(id: number):      Observable<{ pictureData: string | null }> {
    return this.http.get<{ pictureData: string | null }>(`${this.base}/customers/${id}/picture`);
  }
  updateCustomerPicture(id: number, pictureData: string | null): Observable<void> {
    return this.http.put<void>(`${this.base}/customers/${id}/picture`, { pictureData });
  }
  getCustomerInsurances(customerId: number): Observable<CustomerInsurance[]> {
    return this.http.get<CustomerInsurance[]>(`${this.base}/customers/${customerId}/insurances`);
  }
  createCustomerInsurance(customerId: number, payload: Partial<CustomerInsurance>): Observable<CustomerInsurance> {
    return this.http.post<CustomerInsurance>(`${this.base}/customers/${customerId}/insurances`, payload);
  }
  updateCustomerInsurance(customerId: number, policyId: number, payload: Partial<CustomerInsurance>): Observable<CustomerInsurance> {
    return this.http.put<CustomerInsurance>(`${this.base}/customers/${customerId}/insurances/${policyId}`, payload);
  }
  deleteCustomerInsurance(customerId: number, policyId: number): Observable<void> {
    return this.http.delete<void>(`${this.base}/customers/${customerId}/insurances/${policyId}`);
  }

  // ── Reminder System & Providers ───────────────────────────
  getSupportedLanguages():             Observable<SupportedLanguage[]> {
    return this.http.get<SupportedLanguage[]>(`${this.base}/reminders/languages`);
  }
  getTenantEmailSettings(): Observable<{ emailEnabled: boolean }> {
    return this.http.get<{ emailEnabled: boolean }>(`${this.base}/reminders/email-settings`);
  }
  updateTenantEmailSettings(emailEnabled: boolean): Observable<{ emailEnabled: boolean }> {
    return this.http.put<{ emailEnabled: boolean }>(`${this.base}/reminders/email-settings`, { emailEnabled });
  }
  getTenantSmsSettings(): Observable<{ smsEnabled: boolean; senderNumber: string; monthlySmsLimit: number }> {
    return this.http.get<{ smsEnabled: boolean; senderNumber: string; monthlySmsLimit: number }>(`${this.base}/reminders/sms-settings`);
  }
  updateTenantSmsSettings(smsEnabled: boolean): Observable<{ smsEnabled: boolean; senderNumber: string; monthlySmsLimit: number }> {
    return this.http.put<{ smsEnabled: boolean; senderNumber: string; monthlySmsLimit: number }>(`${this.base}/reminders/sms-settings`, { smsEnabled });
  }
  getProviders():                      Observable<ExternalProvider[]> {
    return this.http.get<ExternalProvider[]>(`${this.base}/reminders/providers`);
  }
  saveProvider(p: ExternalProvider):   Observable<ExternalProvider> {
    return this.http.post<ExternalProvider>(`${this.base}/reminders/providers`, p);
  }
  testEmailProvider(req: { toEmail: string }): Observable<any> {
    return this.http.post<any>(`${this.base}/reminders/providers/test-email`, req);
  }
  getReminderTemplates():              Observable<ReminderTemplate[]> {
    return this.http.get<ReminderTemplate[]>(`${this.base}/reminders/templates`);
  }
  saveReminderTemplate(t: ReminderTemplate): Observable<ReminderTemplate> {
    return this.http.post<ReminderTemplate>(`${this.base}/reminders/templates`, t);
  }
  deleteReminderTemplate(id: number):  Observable<void> {
    return this.http.delete<void>(`${this.base}/reminders/templates/${id}`);
  }
  triggerRemindersNow(): Observable<{ success: boolean; sentCount: number; message: string }> {
    return this.http.post<{ success: boolean; sentCount: number; message: string }>(`${this.base}/reminders/trigger-now`, {});
  }
}

