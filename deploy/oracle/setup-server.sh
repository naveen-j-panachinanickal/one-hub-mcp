#!/usr/bin/env bash
# One Hub: set up a fresh Ubuntu server (Oracle Cloud Always Free, ARM or AMD).
# Run on the server as the default "ubuntu" user, from the folder holding one-hub.jar:
#   sudo ONEHUB_OWNER_EMAIL='you@gmail.com' ONEHUB_HOST='1-2-3-4.sslip.io' bash setup-server.sh
# What it does:
#   1. Installs Java 21 and Caddy (Caddy gets a free HTTPS certificate automatically).
#   2. Opens ports 80/443 in the server's own firewall (Oracle images block them by default).
#   3. Installs One Hub as a systemd service that restarts on crash and starts at boot.
# Safe to run again: it only updates what changed.
set -euo pipefail

: "${ONEHUB_OWNER_EMAIL:?set ONEHUB_OWNER_EMAIL to your main Gmail (you sign in with Google using it)}"
: "${ONEHUB_HOST:?set ONEHUB_HOST, e.g. 1-2-3-4.sslip.io}"
# Kept from the password version so old data can be found; harmless if unset.
OLD_ENV=$(cat /etc/one-hub.env 2>/dev/null || true)
ONEHUB_ADMIN_USER=$(printf '%s\n' "$OLD_ENV" | sed -n 's/^ONEHUB_ADMIN_USER=//p')
JAR_SRC="${JAR_SRC:-./one-hub.jar}"
APP_DIR=/opt/one-hub
DATA_DIR=/var/lib/one-hub          # ONEHUB_HOME: Google client, Gmail token, OAuth store

echo "== Swap (helps on the 1 GB free AMD server)"
if ! swapon --show | grep -q /swapfile; then
  fallocate -l 2G /swapfile && chmod 600 /swapfile && mkswap /swapfile && swapon /swapfile
  grep -q /swapfile /etc/fstab || echo '/swapfile none swap sw 0 0' >> /etc/fstab
fi

echo "== Packages"
export DEBIAN_FRONTEND=noninteractive
apt-get update -y
apt-get install -y openjdk-21-jre-headless debian-keyring debian-archive-keyring apt-transport-https curl gnupg iptables-persistent
if ! command -v caddy >/dev/null; then
  curl -1sLf 'https://dl.cloudsmith.io/public/caddy/stable/gpg.key' | gpg --dearmor --yes -o /usr/share/keyrings/caddy-stable-archive-keyring.gpg
  curl -1sLf 'https://dl.cloudsmith.io/public/caddy/stable/debian.deb.txt' > /etc/apt/sources.list.d/caddy-stable.list
  apt-get update -y && apt-get install -y caddy
fi

echo "== Firewall: allow 80 and 443"
for p in 80 443; do
  if ! iptables -C INPUT -p tcp --dport $p -m state --state NEW -j ACCEPT 2>/dev/null; then
    # Oracle images end INPUT with a REJECT rule: insert ours just above it.
    n=$(iptables -L INPUT --line-numbers -n | awk '$2=="REJECT"{print $1; exit}')
    if [ -n "$n" ]; then iptables -I INPUT "$n" -p tcp --dport $p -m state --state NEW -j ACCEPT
    else iptables -A INPUT -p tcp --dport $p -m state --state NEW -j ACCEPT; fi
  fi
done
netfilter-persistent save

echo "== App files"
id onehub >/dev/null 2>&1 || useradd --system --home "$DATA_DIR" --shell /usr/sbin/nologin onehub
install -d -o onehub -g onehub -m 700 "$DATA_DIR"
install -d -m 755 "$APP_DIR"
install -m 644 "$JAR_SRC" "$APP_DIR/one-hub.jar"
# Secrets copied up from the PC (see push-secrets.ps1), if present beside this script
if [ -f ./google-credentials.json ]; then install -o onehub -g onehub -m 600 ./google-credentials.json "$DATA_DIR/"; fi
if [ -f ./google-web-credentials.json ]; then install -o onehub -g onehub -m 600 ./google-web-credentials.json "$DATA_DIR/"; fi
if [ -d ./gmail-tokens ]; then rm -rf "$DATA_DIR/gmail-tokens"; cp -r ./gmail-tokens "$DATA_DIR/"; chown -R onehub:onehub "$DATA_DIR/gmail-tokens"; chmod -R go-rwx "$DATA_DIR/gmail-tokens"; fi

umask 077
cat > /etc/one-hub.env <<ENV
ONEHUB_HOME=$DATA_DIR
ONEHUB_OWNER_EMAIL=$ONEHUB_OWNER_EMAIL
ONEHUB_ADMIN_USER=${ONEHUB_ADMIN_USER:-admin}
ONEHUB_PUBLIC_URL=https://$ONEHUB_HOST
ONEHUB_WEB_URL=${ONEHUB_WEB_URL:-}
ENV
umask 022

cat > /etc/systemd/system/one-hub.service <<'UNIT'
[Unit]
Description=One Hub MCP server
After=network-online.target
Wants=network-online.target

[Service]
User=onehub
EnvironmentFile=/etc/one-hub.env
ExecStart=/usr/bin/java -XX:MaxRAMPercentage=40 -XX:+UseSerialGC -jar /opt/one-hub/one-hub.jar
Restart=always
RestartSec=5
NoNewPrivileges=true
ProtectSystem=strict
ReadWritePaths=/var/lib/one-hub
PrivateTmp=true

[Install]
WantedBy=multi-user.target
UNIT

echo "== HTTPS front door (Caddy)"
cat > /etc/caddy/Caddyfile <<CADDY
$ONEHUB_HOST {
    reverse_proxy 127.0.0.1:8787
}
CADDY

systemctl daemon-reload
systemctl enable --now one-hub
systemctl restart one-hub
systemctl reload caddy || systemctl restart caddy

echo "== Done. Waiting for One Hub to answer..."
for i in $(seq 1 60); do
  if curl -fsS -o /dev/null "http://127.0.0.1:8787/.well-known/oauth-authorization-server"; then
    echo "One Hub is up. Connector URL: https://$ONEHUB_HOST/mcp  Dashboard: https://$ONEHUB_HOST/dashboard"; exit 0; fi
  sleep 2
done
echo "One Hub did not start in time. Check: sudo journalctl -u one-hub -n 80"; exit 1
