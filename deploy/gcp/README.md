# Low-Cost Google Cloud Deployment & Tenant Subdomains Guide (`busaalcsm.com`)

This setup is designed to keep your monthly Google Cloud cost as low as possible while keeping passwords/keys completely out of source code and enabling automatic `<tenant>.busaalcsm.com` subdomains for every clinic.

---

## 1. Cost Summary (Starter Setup)

- **Compute Engine VM (`e2-micro` in `us-central1`):** Included in Google Cloud's **Always Free Tier** (`us-central1`, `us-west1`, `us-east1`, 30 GB `pd-standard` disk). Note: small outbound internet egress / external IPv4 fees can be ~$0–$4/mo; if traffic grows later, upgrading `e2-micro` → `e2-small` takes 1 click in GCP Console.
- **PostgreSQL Database:** Runs on the VM with tuned memory + automated daily compressed backups to `/opt/yourowncrm/backups` (avoids Cloud SQL's ~$8–$15/mo minimum charge).
- **Google Secret Manager & Cloud KMS:** Free tier covers low secret-access volumes used at boot.
- **DNS & Wildcard HTTPS:** Free with Cloudflare DNS + Let's Encrypt (`certbot`).

> New GCP accounts also receive **$300 in free trial credits for 90 days**.

---

## 2. How Secrets Stay Safe

Never paste database passwords, JWT keys, or API keys into code or Git.
- [provision-gcp.sh](provision-gcp.sh) generates your PostgreSQL password and JWT signing key automatically inside Google **Secret Manager** (`yourowncrm-db-password`, `yourowncrm-jwt-secret`, `yourowncrm-domain-config`).
- Your VM runs with a dedicated Service Account (`yourowncrm-vm-sa`). When the backend starts, `/opt/yourowncrm/load-secrets.sh` pulls those secrets into memory-backed `/run/yourowncrm/app.env` (`chmod 600`) — no passwords are stored in Git.
- Tenant Stripe keys and Resend email keys are encrypted using your **Cloud KMS** key (`credentials-key`).

---

## 3. Step-by-Step: Go Live Using Google Cloud Shell (No Local Setup Required)

1. **Create a GCP Project & Enable Billing:**
   - Sign in at [console.cloud.google.com](https://console.cloud.google.com).
   - Create a project (e.g. `yourowncrm-prod`) and attach a billing account.
2. **Open Cloud Shell** (the `>_` terminal icon in the top-right bar of GCP Console) and run:
   ```bash
   gcloud config set project YOUR_PROJECT_ID
   git clone https://github.com/sanketrbumb/mycustomermanage.git
   cd mycustomermanage
   bash deploy/gcp/provision-gcp.sh
   ```
   At the end, it prints your VM's **Static Public IP**.
3. **Point Your Domain (`busaalcsm.com`) & Subdomains (`*.busaalcsm.com`):**
   - At your domain registrar or **Cloudflare DNS** (recommended, free):
     - Add `A` record `@` → `<STATIC_IP>`
     - Add `A` record `*` → `<STATIC_IP>` *(this single wildcard record makes `demo.busaalcsm.com`, `acme.busaalcsm.com`, etc. work automatically for every future signup!)*
     - *(If using Cloudflare proxy orange cloud, set SSL/TLS mode to **Full (strict)** once step 5 finishes.)*
4. **Initialize the VM (run once):**
   ```bash
   gcloud compute scp deploy/gcp/vm-setup.sh yourowncrm-vm:/tmp/vm-setup.sh --zone=us-central1-a
   gcloud compute ssh yourowncrm-vm --zone=us-central1-a --command="sudo DOMAIN=busaalcsm.com bash /tmp/vm-setup.sh"
   ```
5. **Install Wildcard HTTPS Certificate (`busaalcsm.com` + `*.busaalcsm.com`):**
   Wildcard certificates require a DNS verification check (`DNS-01`). With Cloudflare DNS:
   - In Cloudflare → **My Profile → API Tokens → Create Token** using the **Edit zone DNS** template for `busaalcsm.com`.
   - On the VM (`gcloud compute ssh yourowncrm-vm --zone=us-central1-a`):
     ```bash
     sudo mkdir -p /root/.secrets
     echo "dns_cloudflare_api_token = YOUR_CLOUDFLARE_DNS_TOKEN" | sudo tee /root/.secrets/cloudflare.ini >/dev/null
     sudo chmod 600 /root/.secrets/cloudflare.ini

     sudo certbot certonly --dns-cloudflare \
       --dns-cloudflare-credentials /root/.secrets/cloudflare.ini \
       --agree-tos --non-interactive --email admin@busaalcsm.com \
       --deploy-hook "systemctl reload nginx" \
       -d "busaalcsm.com" -d "*.busaalcsm.com"
     ```
   Then add the `listen 443 ssl http2;` block in `/etc/nginx/sites-available/yourowncrm` pointing to `/etc/letsencrypt/live/busaalcsm.com/fullchain.pem` and `privkey.pem` and run `sudo nginx -t && sudo systemctl reload nginx`. Certbot will auto-renew every 60 days.
6. **Build & Deploy the CRM:**
   From Cloud Shell inside the repo folder:
   ```bash
   bash deploy/gcp/deploy-release.sh
   ```
   Wait ~30 seconds for Flyway migrations (`V1`–`V38`) and visit **`https://demo.busaalcsm.com`**!

---

## 4. How Tenant Subdomains Work

- **Signing up:** On `https://busaalcsm.com/signup`, a tenant chooses a slug (e.g. `serenity`), sees `https://serenity.busaalcsm.com`, and after signup goes straight to `https://serenity.busaalcsm.com/login`.
- **Logging in on a subdomain:** Visiting `https://demo.busaalcsm.com/login` automatically locks the workspace to `demo`, displays the practice name, and blocks logging into another tenant from that subdomain.
- **Session isolation:** Each `<slug>.busaalcsm.com` has its own browser origin, keeping tokens and sessions separated per clinic.
- **Stripe webhooks:** In Stripe settings for a tenant, point the webhook URL to `https://<slug>.busaalcsm.com/api/stripe/webhook/<tenantId>` (or `https://busaalcsm.com/api/stripe/webhook/<tenantId>`).
