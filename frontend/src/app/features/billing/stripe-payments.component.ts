import { Component, OnInit, OnDestroy } from "@angular/core";
import { CommonModule } from "@angular/common";
import { FormsModule } from "@angular/forms";
import { BillingService } from "../../core/services/billing.service";

declare global {
  interface Window { Stripe?: any; }
}

@Component({
  selector: "app-stripe-payments",
  standalone: true,
  imports: [CommonModule, FormsModule],
  template: `
    <div class="page-header">
      <div><div class="page-title">Stripe Payments</div>
      <div class="page-subtitle">Connect your business Stripe account and accept customer card payments</div></div>
      <button class="btn btn-outline" (click)="refreshStatus()" [disabled]="busy">Refresh status</button>
    </div>

    <section class="card stripe-card">
      <h3>Business Stripe account</h3>
      <p>Each business connects its own Stripe account. Customer payments are processed directly on that account; your business pays Stripe's processing fees.</p>
      <div class="status-grid">
        <div><small>Account</small><strong>{{ status?.accountId || "Not connected" }}</strong></div>
        <div><small>Credentials</small><strong>{{ status?.configured ? "Saved" : "Not configured" }}</strong></div>
        <div><small>Authentication</small><strong>{{ status?.authenticated ? "Verified" : "Not verified" }}</strong></div>
        <div><small>Mode</small><strong>{{ status?.keyMode || "—" }}</strong></div>
      </div>
      <p>Manage or replace Stripe credentials under <strong>Settings → Payment Settings</strong>.</p>
    </section>

    <section class="card stripe-card">
      <h3>Online card payment</h3>
      <p>Enter an outstanding invoice ID. The amount is calculated by the server from the invoice balance.</p>
      <div class="inline-fields">
        <label>Invoice ID <input class="form-control" type="number" min="1" [(ngModel)]="invoiceId"></label>
        <button class="btn btn-outline" (click)="prepareOnlinePayment()" [disabled]="busy || !status?.authenticated || !status?.enabled">Continue</button>
      </div>
      @if (paymentAmount !== null) {
        <p class="amount-line">Amount due: <strong>{{ paymentAmount | currency:"USD" }}</strong></p>
        <div id="stripe-payment-element" class="payment-element"></div>
        <button class="btn btn-primary" (click)="submitOnlinePayment()" [disabled]="busy || !stripe || !elements">Pay by card</button>
      }
    </section>

    <section class="card stripe-card">
      <h3>In-person card payment (Stripe Terminal)</h3>
      <p>Use a Stripe smart reader registered to this business Stripe account. Enter the reader ID shown in the Stripe Dashboard. The reader prompts the customer to tap, insert, or swipe as supported by that device.</p>
      <div class="inline-fields">
        <label>Invoice ID <input class="form-control" type="number" min="1" [(ngModel)]="terminalInvoiceId"></label>
        <label>Reader ID <input class="form-control" [(ngModel)]="readerId" placeholder="tmr_..."></label>
        <button class="btn btn-primary" (click)="startTerminal()" [disabled]="busy || !status?.authenticated || !status?.enabled">Start reader payment</button>
      </div>
      @if (terminalResult) {
        <p class="notice">Reader request submitted. PaymentIntent: <code>{{ terminalResult.paymentIntentId }}</code>. Reader action: {{ terminalResult.readerActionStatus }}. The CRM records the payment after Stripe confirms it by webhook.</p>
      }
    </section>

    @if (message) { <div class="notice" role="status">{{ message }}</div> }
    @if (error) { <div class="error" role="alert">{{ error }}</div> }
  `,
  styles: [`
    .stripe-card{padding:22px;margin:18px 0}.stripe-card h3{margin:0 0 8px}
    .stripe-card p{color:var(--ink-light);max-width:850px}
    .status-grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(160px,1fr));gap:14px;margin:18px 0}
    .status-grid div{background:var(--stone);padding:12px;border-radius:8px;display:grid;gap:5px}
    .status-grid small{color:var(--ink-light)}.status-grid strong{overflow-wrap:anywhere}
    .inline-fields{display:flex;gap:12px;align-items:end;flex-wrap:wrap}
    .inline-fields label{display:grid;gap:6px;min-width:180px}
    .amount-line{font-size:18px}.payment-element{max-width:620px;margin:16px 0}
    .notice,.error{padding:12px;border-radius:8px;margin:12px 0}.notice{background:#eef7ee}.error{background:#fff0f0;color:#a12626}
  `]
})
export class StripePaymentsComponent implements OnInit, OnDestroy {
  status:any=null; invoiceId:number|null=null; terminalInvoiceId:number|null=null;
  readerId=""; paymentAmount:number|null=null; message=""; error="";
  terminalResult:any=null; busy=false; stripe:any=null; elements:any=null; paymentElement:any=null;
  paymentIntentId:string|null=null;
  private stripeScript?:HTMLScriptElement;
  private terminalPollTimer?:ReturnType<typeof setInterval>;

  constructor(private billing:BillingService) {}
  ngOnInit():void { this.refreshStatus(); }
  ngOnDestroy():void {
    try { this.paymentElement?.unmount(); } catch {}
    if (this.terminalPollTimer) clearInterval(this.terminalPollTimer);
  }

  refreshStatus():void {
    this.busy=true; this.error="";
    this.billing.getStripeConnectStatus().subscribe({
      next:r=>{this.status=r;this.busy=false;},
      error:e=>{this.error=e?.error?.message||"Unable to load Stripe account status.";this.busy=false;}
    });
  }
  async prepareOnlinePayment():Promise<void> {
    if(!this.invoiceId || this.invoiceId<1){this.error="Enter a valid invoice ID.";return;}
    this.busy=true;this.error="";this.message="";
    this.billing.createStripeOnlineIntent(this.invoiceId).subscribe({
      next:async r=>{
        this.paymentAmount=Number(r.amount);
        try {
          try { this.paymentElement?.unmount(); } catch {}
          await this.loadStripeScript();
          if(!window.Stripe) throw new Error("Stripe.js did not load.");
          this.paymentIntentId=r.paymentIntentId;
          this.stripe=window.Stripe(r.publishableKey);
          this.elements=this.stripe.elements({clientSecret:r.clientSecret});
          this.paymentElement=this.elements.create("payment");
          setTimeout(()=>this.paymentElement.mount("#stripe-payment-element"),0);
        } catch(e:any){this.error=e?.message||"Unable to initialize card entry.";}
        this.busy=false;
      },
      error:e=>{this.busy=false;this.error=e?.error?.message||"Unable to create payment.";}
    });
  }
  async submitOnlinePayment():Promise<void> {
    if(!this.stripe||!this.elements)return;
    this.busy=true;this.error="";this.message="";
    try {
      const result=await this.stripe.confirmPayment({elements:this.elements,redirect:"if_required"});
      if(result.error) this.error=result.error.message||"Card payment failed.";
      else if (this.paymentIntentId) {
        this.billing.verifyStripePayment(this.paymentIntentId).subscribe({
          next: verification => {
            this.message = verification?.verified
              ? "Payment verified and recorded in the CRM."
              : "Stripe accepted the payment. The CRM will update when payment confirmation is complete.";
          },
          error: () => { this.message = "Stripe accepted the payment. The CRM will update after webhook confirmation."; }
        });
      }
    } catch(e:any){this.error=e?.message||"Unable to confirm payment.";}
    this.busy=false;
  }
  startTerminal():void {
    if(!this.terminalInvoiceId || !this.readerId.trim()){this.error="Enter an invoice ID and Stripe Terminal reader ID.";return;}
    this.busy=true;this.error="";this.message="";this.terminalResult=null;
    this.billing.startStripeTerminalPayment(this.terminalInvoiceId,this.readerId.trim()).subscribe({
      next:r=>{
        this.terminalResult=r;
        this.paymentIntentId=r.paymentIntentId;
        this.message="Reader action started. Ask the customer to present their card to the reader.";
        this.busy=false;
        this.pollTerminalPayment(r.paymentIntentId);
      },
      error:e=>{this.error=e?.error?.message||"Unable to start Terminal payment.";this.busy=false;}
    });
  }
  private pollTerminalPayment(paymentIntentId:string):void {
    if (this.terminalPollTimer) clearInterval(this.terminalPollTimer);
    let attempts=0;
    this.terminalPollTimer=setInterval(()=>{
      attempts++;
      this.billing.verifyStripePayment(paymentIntentId).subscribe({
        next:verification=>{
          if (verification?.verified) {
            if (this.terminalPollTimer) clearInterval(this.terminalPollTimer);
            this.terminalPollTimer=undefined;
            this.message="Terminal payment verified and recorded in the CRM.";
          } else if (String(verification?.status||"") === "canceled") {
            if (this.terminalPollTimer) clearInterval(this.terminalPollTimer);
            this.terminalPollTimer=undefined;
            this.error=`Terminal payment was not completed (${verification.status}).`;
          }
        },
        error:()=>{
          if (attempts>=60 && this.terminalPollTimer) {
            clearInterval(this.terminalPollTimer);
            this.terminalPollTimer=undefined;
            this.error="Unable to verify Terminal payment yet. Check the Stripe Dashboard before retrying.";
          }
        }
      });
      if (attempts>=60 && this.terminalPollTimer) {
        clearInterval(this.terminalPollTimer);
        this.terminalPollTimer=undefined;
      }
    },3000);
  }

  private loadStripeScript():Promise<void>{
    if(window.Stripe)return Promise.resolve();
    return new Promise((resolve,reject)=>{
      const existing=document.querySelector('script[data-stripe-js="true"]') as HTMLScriptElement|null;
      if(existing){existing.addEventListener("load",()=>resolve(),{once:true});existing.addEventListener("error",()=>reject(new Error("Stripe.js failed to load.")),{once:true});return;}
      this.stripeScript=document.createElement("script");this.stripeScript.src="https://js.stripe.com/v3/";this.stripeScript.async=true;
      this.stripeScript.dataset["stripeJs"]="true";this.stripeScript.onload=()=>resolve();this.stripeScript.onerror=()=>reject(new Error("Stripe.js failed to load."));
      document.head.appendChild(this.stripeScript);
    });
  }
}
