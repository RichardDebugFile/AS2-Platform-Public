#!/usr/bin/env bash
# Crea la identidad AS2 de la plataforma en el propio servidor (Linux o Git Bash en Windows):
#   - as2-identity/plataforma.p12: clave RSA 2048 y certificado autofirmado SHA-256, protegidos con
#     una contrasena aleatoria que solo queda en .env;
#   - as2-identity/as2-public.cer (DER) y as2-public.crt (PEM): el certificado publico para el socio;
#   - en .env: AS2_OUR_AS2_ID, AS2_KEYSTORE_PATH, AS2_KEY_ALIAS y AS2_KEYSTORE_PASSWORD.
# La clave privada no sale del servidor. Si la identidad ya existe se conserva, salvo con --replace,
# que guarda la anterior con la fecha antes de crear la nueva.
#
#   ./init-as2-identity.sh --as2-id TESIS-AS2-UDLA --org "TESIS-AS2-UDLA" [--country EC] [--days 730]
#   docker compose up -d as2-adapter     # para que el motor AS2 cargue la identidad
set -euo pipefail
cd "$(dirname "$0")"

as2_id="" org="" country="EC" days=730 replace=false
while [ $# -gt 0 ]; do
    case "$1" in
        --as2-id) as2_id="${2:-}"; shift 2 ;;
        --org) org="${2:-}"; shift 2 ;;
        --country) country="${2:-}"; shift 2 ;;
        --days) days="${2:-}"; shift 2 ;;
        --replace) replace=true; shift ;;
        *) echo "Opcion desconocida: $1" >&2; exit 2 ;;
    esac
done

# El ID AS2 viaja en las cabeceras AS2-From/AS2-To: sin espacios ni comillas (RFC 4130, 6.2).
if [[ ! $as2_id =~ ^[A-Za-z0-9._-]{1,128}$ ]]; then
    echo "Indique --as2-id con letras, numeros, punto, guion o guion bajo (sin espacios)." >&2
    exit 2
fi
[[ $country =~ ^[A-Z]{2}$ ]] || { echo "--country debe ser un codigo ISO de dos letras, p. ej. EC." >&2; exit 2; }
[[ $days =~ ^[0-9]+$ ]] && [ "$days" -ge 30 ] || { echo "--days debe ser un numero de dias (minimo 30)." >&2; exit 2; }
[[ $org != */* ]] || { echo "--org no puede contener '/'." >&2; exit 2; }
[ -f .env ] || { echo "Falta .env: ejecute primero ./init-env.sh." >&2; exit 1; }

env_value() { grep -E "^$1=" .env | tail -1 | cut -d= -f2- || true; }
# Reescribe .env en su sitio para conservar su dueno y sus permisos.
set_env() {
    local tmp
    tmp="$(mktemp)"
    grep -vE "^$1=" .env > "$tmp" || true
    printf '%s=%s\n' "$1" "$2" >> "$tmp"
    cat "$tmp" > .env
    rm -f "$tmp"
}

dir="$(env_value AS2_IDENTITY_DIR)"
dir="${dir:-./as2-identity}"
p12="$dir/plataforma.p12"
mkdir -p "$dir"
# Docker crea como root la carpeta montada si no existía al arrancar el stack.
if [ ! -w "$dir" ]; then
    echo "No se puede escribir en $dir (dueño: $(stat -c %U "$dir" 2>/dev/null || echo desconocido))." >&2
    echo "Ejecute: sudo chown $(id -un) $dir" >&2
    exit 1
fi

if [ -f "$p12" ] && [ "$replace" != true ]; then
    echo "La identidad AS2 ya existe ($p12): se conserva. Use --replace para crear otra."
    openssl x509 -in "$dir/as2-public.crt" -noout -subject -enddate -fingerprint -sha256 2>/dev/null || true
    exit 0
fi
if [ -f "$p12" ]; then
    stamp="$(date -u +%Y%m%dT%H%M%SZ)"
    for f in plataforma.p12 as2-public.cer as2-public.crt; do
        [ -f "$dir/$f" ] && mv "$dir/$f" "$dir/$f.$stamp"
    done
    echo "Identidad anterior guardada con el sufijo .$stamp; los socios deben cargar el certificado nuevo."
fi

subject="/CN=$as2_id"
[ -n "$org" ] && subject="$subject/O=$org"
subject="$subject/C=$country"

tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
password="$(openssl rand -base64 48 | tr -d '/+=\n' | cut -c1-32)"
# AS2 usa el mismo certificado para firmar y para que el socio cifre: firma digital y cifrado de clave.
MSYS_NO_PATHCONV=1 openssl req -x509 -newkey rsa:2048 -sha256 -nodes -days "$days" \
    -keyout "$tmp/key.pem" -out "$tmp/cert.pem" -subj "$subject" \
    -addext "keyUsage=critical,digitalSignature,keyEncipherment" \
    -addext "basicConstraints=critical,CA:FALSE" 2>/dev/null
( umask 077
  openssl pkcs12 -export -name plataforma -inkey "$tmp/key.pem" -in "$tmp/cert.pem" \
      -out "$p12" -passout fd:3 3<<<"$password" )
openssl x509 -in "$tmp/cert.pem" -out "$dir/as2-public.crt"
openssl x509 -in "$tmp/cert.pem" -outform DER -out "$dir/as2-public.cer"
chmod 644 "$dir/as2-public.crt" "$dir/as2-public.cer"

# El motor AS2 corre como un usuario sin privilegios: el almacen debe ser legible por su grupo.
gid="$(docker compose run --rm --no-deps -T --entrypoint id as2-adapter -g 2>/dev/null | tr -d '\r' || true)"
if [[ $gid =~ ^[0-9]+$ ]] && chgrp "$gid" "$p12" 2>/dev/null; then
    chmod 640 "$p12"
else
    chmod 644 "$p12"
    echo "Aviso: no se pudo asignar el grupo del contenedor; $p12 queda legible (protegido por su contrasena)." >&2
fi

set_env AS2_OUR_AS2_ID "$as2_id"
set_env AS2_KEYSTORE_PATH /run/as2-identity/plataforma.p12
set_env AS2_KEY_ALIAS plataforma
set_env AS2_KEYSTORE_PASSWORD "$password"
set_env AS2_DEMO_IDENTITY false

echo "Identidad AS2 creada para $as2_id."
openssl x509 -in "$dir/as2-public.crt" -noout -subject -startdate -enddate -fingerprint -sha256
echo "Certificado para el socio: $dir/as2-public.cer (DER) y $dir/as2-public.crt (PEM)."
echo "Guarde una copia de $p12 y de AS2_KEYSTORE_PASSWORD fuera del servidor: sin ellos no se puede"
echo "descifrar lo que los socios envien con este certificado."
echo "Siguiente paso: docker compose up -d as2-adapter"
