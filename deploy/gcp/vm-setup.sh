#!/usr/bin/env bash
# ═══════════════════════════════════════════════════════════════════════════════
# Your Own CRM — Ubuntu VM One-Time Setup Script (GCP Compute Engine)
# Run ON the VM as root:
#   sudo DOMAIN=busaalcsm.com bash vm-setup.sh
# ═══════════════════════════════════════════════════════════════════════════════
set -euo pipefail
export DEBIAN_FRONTEND=noninteractive

DOMAIN="${DOMAIN:-busaalcsm.com}"
SECRET_PREFIX="${SECRET_PREFIX:-yourowncrm}"
APP_DIR="/opt/yourowncrm"
JAR_NAME="yourowncrm-backend.jar"

echo "==> Setting up Your Own CRM on VM for domain: ${DOMAIN}"

# 1. Add 2GB swap so Always-Free e2-micro (1GB RAM) runs Postgres + JVM comfortably
if [ ! -f /swapfile ]; then
  echo "[1/7] Creating 2GB swapfile..."
  fallocate -l 2G /swapfile
  chmod 600 /swapfile
  mkswap /swapfile
  swapon /swapfile
  echo '/swapfile none swap sw 0 0' >> /etc/fstab
fi

echo "[2/7] Installing Java 17, PostgreSQL 16, Nginx, Certbot..."
apt-get update -qq
apt-get install -y -qq curl ca-certificates gnupg lsb-release
install -d /usr/share/postgresql-common/pgdg
curl -fsSL https://www.postgresql.org/media/keys/ACCC4CF8.asc -o /usr/share/postgresql-common/pgdg/apt.postgresql.org.asc
echo "deb [signed-by=/usr/share/postgresql-common/pgdg/apt.postgresql.org.asc] https://apt.postgresql.org/pub/repos/apt $(lsb_release -cs)-pgdg main" > /etc/apt/sources.list.d/pgdg.list
apt-get update -qq
apt-get install -y -qq \
  openjdk-17-jre-headless \
  postgresql-16 postgresql-contrib \
  nginx \
  certbot python3-certbot-nginx \
  python3-certbot-dns-cloudflare \
  unzip gzip

echo "[3/7] Tuning PostgreSQL & creating database/user from Secret Manager..."
systemctl enable postgresql
systemctl start postgresql

# Tune Postgres for 1-2GB RAM starter VM
PG_CONF_DIR="$(find /etc/postgresql -maxdepth 2 -name main -type d | head -n 1)"
if [ -n "${PG_CONF_DIR}" ]; then
  cat > "${PG_CONF_DIR}/conf.d/99-yourowncrm.conf" << 'PGEOF'
shared_buffers = 128MB
work_mem = 4MB
maintenance_work_mem = 64MB
max_connections = 50
PGEOF
  systemctl restart postgresql
fi

sudo -u postgres psql -c "
DO \$\$
BEGIN
  IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'yourowncrm') THEN
    CREATE USER yourowncrm WITH PASSWORD '$(gcloud secrets versions access latest --secret=${SECRET_PREFIX}-db-password)';
  ELSE
    ALTER USER yourowncrm WITH PASSWORD '$(gcloud secrets versions access latest --secret=${SECRET_PREFIX}-db-password)';
  END IF;
END\$\$;
"

sudo -u postgres psql -c "SELECT 1 FROM pg_database WHERE datname = 'yourowncrm'" | grep -q 1 || \
  sudo -u postgres createdb -O yourowncrm yourowncrm
sudo -u postgres psql -d yourowncrm -c "GRANT ALL ON SCHEMA public TO yourowncrm;"

echo "[4/7] Creating application directories & runtime secret loader..."
id -u yourowncrm >/dev/null 2>&1 || useradd --system --home-dir "${APP_DIR}" --shell /usr/sbin/nologin yourowncrm
mkdir -p "${APP_DIR}/frontend" "${APP_DIR}/logs" "${APP_DIR}/backups"
chown -R yourowncrm:yourowncrm "${APP_DIR}"
chmod 755 "${APP_DIR}"
chmod 755 "${APP_DIR}/frontend"
chmod 750 "${APP_DIR}/logs" "${APP_DIR}/backups"

cat > "${APP_DIR}/load-secrets.sh" << LOADEOF
#!/usr/bin/env bash
set -euo pipefail
export DEBIAN_FRONTEND=noninteractive
mkdir -p /run/yourowncrm
OUT_FILE="/run/yourowncrm/app.env"
umask 077

DB_PASS="\$(gcloud secrets versions access latest --secret=${SECRET_PREFIX}-db-password)"
JWT_SECRET="\$(gcloud secrets versions access latest --secret=${SECRET_PREFIX}-jwt-secret)"
DOMAIN_CFG="\$(gcloud secrets versions access latest --secret=${SECRET_PREFIX}-domain-config)"

BASE_DOMAIN="\$(printf '%s\n' "\${DOMAIN_CFG}" | awk -F= '\$1=="APP_DOMAIN_BASE_DOMAIN"{print \$2}')"
KMS_KEY="\$(printf '%s\n' "\${DOMAIN_CFG}" | awk -F= '\$1=="APP_KMS_KEY_NAME"{print \$2}')"

cat > "\${OUT_FILE}" << ENVEOF
SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/yourowncrm
SPRING_DATASOURCE_USERNAME=yourowncrm
SPRING_DATASOURCE_PASSWORD=\${DB_PASS}
APP_JWT_SECRET=\${JWT_SECRET}
APP_JWT_EXPIRY_MS=86400000
APP_DOMAIN_BASE_DOMAIN=\${BASE_DOMAIN}
APP_KMS_KEY_NAME=\${KMS_KEY}
APP_FRONTEND_URL=https://\${BASE_DOMAIN}
APP_CORS_ALLOWED_ORIGINS=https://\${BASE_DOMAIN},https://www.\${BASE_DOMAIN}
APP_CORS_ALLOWED_ORIGIN_PATTERNS=https://*.\${BASE_DOMAIN}
ENVEOF

chown yourowncrm:yourowncrm "\${OUT_FILE}"
chmod 600 "\${OUT_FILE}"
LOADEOF
chmod 700 "${APP_DIR}/load-secrets.sh"

echo "[5/7] Creating systemd service (pulls secrets from Secret Manager on every start)..."
cat > /etc/systemd/system/yourowncrm.service << SVCEOF
[Unit]
Description=Your Own CRM Backend
After=network.target postgresql.service
Requires=postgresql.service

[Service]
Type=simple
User=yourowncrm
Group=yourowncrm
WorkingDirectory=${APP_DIR}
PermissionsStartOnly=true
ExecStartPre=${APP_DIR}/load-secrets.sh
ExecStart=/bin/bash -c 'set -a && . /run/yourowncrm/app.env && set +a && exec /usr/bin/java -Xms192m -Xmx384m -Dserver.port=8080 -Dspring.profiles.active=prod -jar ${APP_DIR}/${JAR_NAME}'
Restart=always
RestartSec=10
StandardOutput=append:${APP_DIR}/logs/systemd.log
StandardError=append:${APP_DIR}/logs/systemd-error.log

[Install]
WantedBy=multi-user.target
SVCEOF

systemctl daemon-reload
systemctl enable yourowncrm

echo "[6/7] Configuring Nginx for root domain + wildcard tenant subdomains (*.${DOMAIN})..."
cat > /etc/nginx/sites-available/yourowncrm << NGXEOF
server {
    listen 80;
    server_name ${DOMAIN} *.${DOMAIN};

    root ${APP_DIR}/frontend;
    index index.html;

    location / {
        try_files \$uri \$uri/ /index.html;
        add_header Cache-Control "no-cache";
    }

    location ~* \.(js|css|png|jpg|jpeg|svg|ico|woff2|woff)$ {
        expires 1y;
        add_header Cache-Control "public, immutable";
    }

    location /api/ {
        proxy_pass http://127.0.0.1:8080;
        proxy_http_version 1.1;
        proxy_set_header Host              \$host;
        proxy_set_header X-Forwarded-Host  \$host;
        proxy_set_header X-Real-IP         \$remote_addr;
        proxy_set_header X-Forwarded-For   \$proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto \$scheme;
        proxy_connect_timeout 30s;
        proxy_read_timeout    60s;
        proxy_send_timeout    60s;
        client_max_body_size  10m;
    }

    add_header X-Frame-Options SAMEORIGIN;
    add_header X-Content-Type-Options nosniff;
    add_header Referrer-Policy strict-origin-when-cross-origin;
}
NGXEOF

ln -sf /etc/nginx/sites-available/yourowncrm /etc/nginx/sites-enabled/yourowncrm
rm -f /etc/nginx/sites-enabled/default
nginx -t && systemctl reload nginx

echo "[7/7] Configuring daily Postgres backup..."
cat > /etc/cron.d/yourowncrm-backup << CRONEOF
0 2 * * * postgres pg_dump yourowncrm | gzip > ${APP_DIR}/backups/yourowncrm_\$(date +\%Y\%m\%d_\%H\%M\%S).sql.gz && find ${APP_DIR}/backups -type f -name '*.sql.gz' -mtime +30 -delete
CRONEOF
chmod 644 /etc/cron.d/yourowncrm-backup

echo ""
echo "══════════════════════════════════════════════════════════════════════"
echo "VM setup complete! Next steps:"
echo "1. Deploy the backend JAR to ${APP_DIR}/${JAR_NAME} and Angular dist to ${APP_DIR}/frontend/"
echo "2. Obtain wildcard HTTPS cert for ${DOMAIN} and *.${DOMAIN} (see deploy/gcp/README.md)"
echo "3. Start backend: sudo systemctl start yourowncrm"
echo "══════════════════════════════════════════════════════════════════════"
