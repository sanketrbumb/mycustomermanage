#!/usr/bin/env bash
# ═══════════════════════════════════════════════════════════════════════════════
# Build locally (or in Cloud Shell) and deploy to your GCP Compute Engine VM.
# Run from the repository root:
#   VM_NAME=yourowncrm-vm ZONE=us-central1-a bash deploy/gcp/deploy-release.sh
# ═══════════════════════════════════════════════════════════════════════════════
set -euo pipefail

VM_NAME="${VM_NAME:-yourowncrm-vm}"
ZONE="${ZONE:-us-central1-a}"

echo "[1/4] Building Spring Boot backend..."
mvn -f backend/pom.xml -DskipTests clean package

JAR_PATH="$(ls backend/target/yourowncrm-backend-*.jar | grep -v '\.original$' | head -n 1)"
echo "  Built JAR: ${JAR_PATH}"

echo "[2/4] Building Angular production bundle..."
npm --prefix frontend ci
npm --prefix frontend run build -- --configuration=production

DIST_DIR="frontend/dist/yourowncrm/browser"
if [ ! -d "${DIST_DIR}" ]; then
  DIST_DIR="frontend/dist/yourowncrm"
fi

echo "[3/4] Uploading artifacts to ${VM_NAME}..."
gcloud compute scp "${JAR_PATH}" "${VM_NAME}:/tmp/yourowncrm-backend.jar" --zone="${ZONE}"
tar -czf /tmp/yourowncrm-frontend.tar.gz -C "${DIST_DIR}" .
gcloud compute scp /tmp/yourowncrm-frontend.tar.gz "${VM_NAME}:/tmp/yourowncrm-frontend.tar.gz" --zone="${ZONE}"
rm -f /tmp/yourowncrm-frontend.tar.gz

echo "[4/4] Installing and restarting service on ${VM_NAME}..."
gcloud compute ssh "${VM_NAME}" --zone="${ZONE}" --command="
  set -e
  sudo mv /tmp/yourowncrm-backend.jar /opt/yourowncrm/yourowncrm-backend.jar
  sudo chown yourowncrm:yourowncrm /opt/yourowncrm/yourowncrm-backend.jar
  sudo rm -rf /opt/yourowncrm/frontend/*
  sudo tar -xzf /tmp/yourowncrm-frontend.tar.gz -C /opt/yourowncrm/frontend
  sudo chown -R www-data:www-data /opt/yourowncrm/frontend
  rm -f /tmp/yourowncrm-frontend.tar.gz
  sudo systemctl restart yourowncrm
  sudo systemctl reload nginx
  sudo systemctl --no-pager status yourowncrm | head -n 15
"

echo "Deploy complete!"
