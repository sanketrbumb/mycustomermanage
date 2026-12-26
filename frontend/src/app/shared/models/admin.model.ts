export interface User {
  id: number;
  username: string;
  email: string;
  firstName: string;
  lastName: string;
  role: "SUPER_ADMIN" | "MANAGER" | "STAFF" | "RESOURCE";
  roleName?: string;
  phone?: string;
  locationId?: number;
  canBookAppts: boolean;
  active: boolean;
  locked: boolean;
}

export interface Resource {
  id: number;
  name: string;
  type?: string;
  capacity: number;
  colorHex: string;
  locationId: number;
  locationName?: string;
  active: boolean;
}

export interface ChargeCode {
  id: number;
  code: string;
  description: string;
  category?: string;
  unit?: string;
  unitPrice: number;
  active: boolean;
}

export interface DiscountCode {
  id: number;
  code: string;
  description: string;
  discountType: "FLAT" | "PCT";
  discountValue: number;
  active: boolean;
}

export type InsurancePlanType = "CI" | "MC" | "MB";

export interface Insurance {
  id: number;
  name: string;
  address1?: string;
  address2?: string;
  city?: string;
  state?: string;
  zip?: string;
  payerId?: string;
  planType: InsurancePlanType;
  active: boolean;
}

export interface CustomerInsurance {
  id?: number;
  customerId?: number;
  insuranceId: number;
  insuranceName: string;
  payerId?: string;
  planType?: string;
  subscriberId: string;
  groupId?: string;
  coverageStartDate?: string | null;
  coverageEndDate?: string | null;
  copay: number;
  active: boolean;
}

export interface VisitType {
  id: number;
  name: string;
  defaultPrice: number;
  durationMin: number;
  colorHex: string;
  active: boolean;
  chargeCode?: ChargeCode;
}

export interface VisitStatus {
  id: number;
  name: string;
  sortOrder: number;
  terminal: boolean;
  chargeable: boolean;
  colorHex: string;
}

export interface Location {
  id: number;
  code: string;
  name: string;
  address1?: string;
  city?: string;
  state?: string;
  zip?: string;
  phone?: string;
  email?: string;
  colorHex: string;
  active: boolean;
}

export interface Customer {
  id: number;
  firstName: string;
  middleName?: string;
  lastName: string;
  preferredName?: string;
  email?: string;
  phone?: string;
  dob?: string;
  gender?: string;
  address1?: string;
  address2?: string;
  city?: string;
  state?: string;
  zip?: string;
  membershipType?: string;
  referralSource?: string;
  emergencyContact?: string;
  emergencyPhone?: string;
  allergies?: string;
  consentOnFile: boolean;
  consentSignedDate?: string | null;
  optInEmail?: boolean;
  optInSms?: boolean;
  preferredLanguage?: string;
  active: boolean;
  inactiveDate?: string | null;
}

export interface SupportedLanguage {
  code: string;
  name: string;
}

export interface ExternalProvider {
  id?: number;
  tenantId?: string;
  providerType: "EMAIL" | "SMS";
  providerName: string;
  configJson: string;
  active: boolean;
}

export interface ReminderTemplate {
  id?: number;
  tenantId?: string;
  name: string;
  channel: "EMAIL" | "SMS";
  languageCode: string;
  subject?: string;
  body: string;
  timingValue?: number;
  timingUnit?: "MINUTES" | "HOURS" | "DAYS" | "WEEKS" | string;
  visitStatusId?: number | null;
  active: boolean;
}

