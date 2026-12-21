#!/usr/bin/env bash
# Instalación en un comando (HU-22): en una máquina con Docker deja la plataforma completa en marcha
# y comprueba que funciona. No hace falta Java, Maven ni Node en el equipo.
#   1. secretos y certificado (.env y certs/) si aún no existen;
#   2. construcción de las imágenes;
#   3. carpetas de los socios y del recurso compartido;
#   4. arranque, esperando a que los seis servicios, la base y el proxy estén sanos;
#   5. prueba de humo: HTTPS, puertos, login, socios, tablero, carpetas, reinicio, respaldo y, con el
#      perfil demo, un envío AS2 a OpenAS2 con su MDN.
# Se puede repetir: no sobrescribe secretos ni datos.
#   ./install.sh                         instalación
#   ./install.sh --no-build              con las imágenes ya construidas
#   COMPOSE_PROFILES=demo ./install.sh   con el socio OpenAS2 y el correo de prueba Mailpit
# En Windows: install.ps1, que ejecuta este mismo script con Git Bash.
set -euo pipefail
cd "$(dirname "$0")/deploy/docker"

inicio=$(date +%s)
duracion() { local s=$(( $(date +%s) - inicio )); printf '%d min %02d s' $((s / 60)) $((s % 60)); }

if ! docker info >/dev/null 2>&1; then
    echo "Docker no responde. Inicie Docker (Docker Desktop en Windows y macOS) y repita." >&2
    exit 1
fi
if ! docker compose version >/dev/null 2>&1; then
    echo "Falta Docker Compose v2 (docker compose)." >&2
    exit 1
fi

if ! ./start.sh "$@"; then
    echo "La instalación falló al arrancar ($(duracion)). Estado: docker compose ps -a (desde deploy/docker)." >&2
    exit 1
fi
arranque=$(duracion)

printf '\n[Prueba de humo]\n'
if ./smoke-test.sh; then
    printf '\nInstalación completa y verificada. Arranque en %s; total con la prueba %s.\n' "$arranque" "$(duracion)"
else
    printf '\nLa plataforma arrancó en %s, pero la prueba de humo falló (ver las líneas FALLA).\n' "$arranque" >&2
    exit 1
fi
