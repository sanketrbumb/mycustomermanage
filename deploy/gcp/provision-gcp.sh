#!/usr/bin/env bash
# ═══════════════════════════════════════════════════════════════════════════════
# Your Own CRM — Low-Cost Google Cloud Provisioning Script
# Run inside Google Cloud Shell (https://shell.cloud.google.com)
#
# Creates:
#   - Secret Manager secrets (DB password, JWT secret, KMS/fallback key)
#   - Least-privilege VM Service Account (Secret Manager + Cloud KMS access)
#   - Cloud KMS keyring + key for encrypting tenant Stripe / Resend keys
#   - Firewall rules for HTTP (80) & HTTPS (443)
#   - Static IP + Always-Free e2-micro Ubuntu VM in us-central1
# ═══════════════════════════════════════════════════════════════════════════════
set -euo pipefail

PROJECT_ID="${PROJECT_ID:-$(gcloud config get-value project 2>/dev/null || true)}"
REGION="${REGION:-us-central1}"
ZONE="${ZONE:-us-central1-a}"
DOMAIN="${DOMAIN:-busaalcsm.com}"
VM_NAME="${VM_NAME:-yourowncrm-vm}"
MACHINE_TYPE="${MACHINE_TYPE:-e2-micro}"   # e2-micro in us-central1/us-west1/us-east1 is Always Free tier eligible
SA_NAME="yourowncrm-vm-sa"
SA_EMAIL="${SA_NAME}@${PROJECT_ID}.iam.gserviceaccount.com"

if [ -z "${PROJECT_ID}" ]; then
  echo "ERROR: No active GCP project. Run: gcloud config set project YOUR_PROJECT_ID"
  exit 1
fi

echo "==> Using GCP project: ${PROJECT_ID} (${REGION}/${ZONE}, VM=${MACHINE_TYPE}, Domain=${DOMAIN})"

echo "[1/6] Enabling required Google Cloud APIs..."
gcloud services enable \
  compute.googleapis.com \
  secretmanager.googleapis.com \
  cloudkms.googleapis.com \
  --project="${PROJECT_ID}"

echo "[2/6] Creating dedicated VM Service Account..."
if ! gcloud iam service-accounts describe "${SA_EMAIL}" --project="${PROJECT_ID}" >/dev/null 2>&1; then
  gcloud iam service-accounts create "${SA_NAME}" \
    --display-name="Your Own CRM VM Runtime SA" \
    --project="${PROJECT_ID}"
fi

gcloud projects add-iam-policy-binding "${PROJECT_ID}" \
  --member="serviceAccount:${SA_EMAIL}" \
  --role="roles/secretmanager.secretAccessor" >/dev/null

gcloud projects add-iam-policy-binding "${PROJECT_ID}" \
  --member="serviceAccount:${SA_EMAIL}" \
  --role="roles/cloudkms.cryptoKeyEncrypterDecrypter" >/dev/null

echo "[3/6] Creating Cloud KMS key ring & encryption key..."
gcloud kms keyrings create yourowncrm-ring --location="${REGION}" --project="${PROJECT_ID}" 2>/dev/null || true
gcloud kms keys create credentials-key \
  --keyring=yourowncrm-ring \
  --location="${REGION}" \
  --purpose=encryption \
  --project="${PROJECT_ID}" 2>/dev/null || true

KMS_KEY_RESOURCE="projects/${PROJECT_ID}/locations/${REGION}/keyRings/yourowncrm-ring/cryptoKeys/credentials-key"

echo "[4/6] Creating secrets in Google Secret Manager (generated securely in-memory)..."
create_secret_if_missing() {
  local secret_name="$1"
  local secret_value="$2"
  if ! gcloud secrets describe "${secret_name}" --project="${PROJECT_ID}" >/dev/null 2>&1; then
    printf "%s" "${secret_value}" | gcloud secrets create "${secret_name}" \
      --data-file=- \
      --replication-policy=automatic \
      --project="${PROJECT_ID}"
    echo "  Created secret: ${secret_name}"
  else
    echo "  Secret already exists: ${secret_name} (kept existing value)"
  fi
}

create_secret_if_missing "yourowncrm-db-password" "$(openssl rand -base64 24 | tr -dc 'A-Za-z0-9' | head -c 24)"
create_secret_if_missing "yourowncrm-jwt-secret" "$(openssl rand -base64 48 | tr -d '\n')"
create_secret_if_missing "yourowncrm-domain-config" "APP_DOMAIN_BASE_DOMAIN=${DOMAIN}
APP_KMS_KEY_NAME=${KMS_KEY_RESOURCE}"

echo "[5/6] Creating HTTP/HTTPS firewall rules & static IP..."
gcloud compute firewall-rules create yourowncrm-allow-http \
  --project="${PROJECT_ID}" \
  --allow=tcp:80 \
  --target-tags=yourowncrm-web \
  --description="Allow HTTP for ACME / HTTPS redirect" 2>/dev/null || true

gcloud compute firewall-rules create yourowncrm-allow-https \
  --project="${PROJECT_ID}" \
  --allow=tcp:443 \
  --target-tags=yourowncrm-web \
  --description="Allow HTTPS traffic" 2>/dev/null || true

if ! gcloud compute addresses describe yourowncrm-ip --region="${REGION}" --project="${PROJECT_ID}" >/dev/null 2>&1; then
  gcloud compute addresses create yourowncrm-ip --region="${REGION}" --project="${PROJECT_ID}"
fi
STATIC_IP="$(gcloud compute addresses describe yourowncrm-ip --region="${REGION}" --project="${PROJECT_ID}" --format='value(address)')"

echo "[6/6] Launching Compute Engine VM (${VM_NAME})..."
if ! gcloud compute instances describe "${VM_NAME}" --zone="${ZONE}" --project="${PROJECT_ID}" >/dev/null 2>&1; then
  gcloud compute instances create "${VM_NAME}" \
    --project="${PROJECT_ID}" \
    --zone="${ZONE}" \
    --machine-type="${MACHINE_TYPE}" \
    --image-family=ubuntu-2204-lts \
    --image-project=ubuntu-os-cloud \
    --boot-disk-size=30GB \
    --boot-disk-type=pd-standard \
    --address="${STATIC_IP}" \
    --tags=yourowncrm-web \
    --service-account="${SA_EMAIL}" \
    --scopes=cloud-platform
else
  echo "  VM ${VM_NAME} already exists."
fi

echo ""
echo "══════════════════════════════════════════════════════════════════════"
echo "Provisioning complete!"
echo "Static Public IP: ${STATIC_IP}"
echo ""
echo "DNS RECORDS TO ADD AT YOUR DNS PROVIDER (e.g. Cloudflare):"
echo "  Type: A   Name: @   Value: ${STATIC_IP}"
echo "  Type: A   Name: *   Value: ${STATIC_IP}   (enables *.${DOMAIN} for every tenant)"
echo ""
echo "NEXT STEP: SSH into the VM:"
echo "  gcloud compute ssh ${VM_NAME} --zone=${ZONE}"
echo "Then copy deploy/gcp/vm-setup.sh and run: sudo DOMAIN=${DOMAIN} bash vm-setup.sh"
echo "══════════════════════════════════════════════════════════════════════"
