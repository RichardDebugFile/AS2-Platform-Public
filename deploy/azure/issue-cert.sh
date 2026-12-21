#!/usr/bin/env bash
# Emite o renueva el certificado de Let's Encrypt para SERVER_NAME y lo instala en el proxy (HU-22).
# Se ejecuta en el servidor con sudo y con la plataforma levantada. Emitirlo implica aceptar las
# condiciones de Let's Encrypt. Despues, certbot.timer lo renueva solo y repite la instalacion.
#   sudo ./issue-cert.sh             emite (si hace falta) e instala
#   sudo ./issue-cert.sh --install   solo instala el certificado vigente (lo llama certbot al renovar)
set -euo pipefail
[ "$(id -u)" -eq 0 ] || { echo "Ejecute con sudo." >&2; exit 1; }
DEPLOY_DIR="${DEPLOY_DIR:-/opt/as2/repo/deploy/docker}"
ACME_WEBROOT="${ACME_WEBROOT:-/opt/as2/acme}"
cd "$DEPLOY_DIR"
nombre="$(grep '^SERVER_NAME=' .env | cut -d= -f2-)"

instalar() {
    local origen="/etc/letsencrypt/live/$nombre"
    install -m 644 "$origen/fullchain.pem" certs/tls.crt
    install -m 600 "$origen/privkey.pem" certs/tls.key
    docker compose exec -T proxy nginx -s reload
    echo "Certificado instalado: $(openssl x509 -in certs/tls.crt -noout -issuer -enddate | paste -sd ' ' -)"
}

if [ "${1:-}" = "--install" ]; then instalar; exit 0; fi
certbot certonly --webroot -w "$ACME_WEBROOT" -d "$nombre" --non-interactive --agree-tos \
    --register-unsafely-without-email --keep-until-expiring --deploy-hook "$(realpath "$0") --install"
instalar
