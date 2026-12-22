#!/usr/bin/env bash
# Aplica en una base ya creada los usuarios que agregan historias posteriores (alerts_reader, HU-21) y
# las contrasenas del .env. Idempotente; start.sh lo ejecuta en cada arranque. Requiere la base arriba.
set -euo pipefail
cd "$(dirname "$0")/.."
if ! docker compose exec -T db test -f /docker-entrypoint-initdb.d/02-alerts-reader.sql </dev/null 2>/dev/null; then
    echo "La base no monta 02-alerts-reader.sql: se omite."
    exit 0
fi
# Sin entrada estándar: quien lo llame puede estar leyendo su propio script por ella.
# Git Bash: rutas del contenedor sin convertir a rutas de Windows.
MSYS_NO_PATHCONV=1 docker compose exec -T db sh -c \
    'psql -q -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d postgres -f /docker-entrypoint-initdb.d/02-alerts-reader.sql \
     && sh /docker-entrypoint-initdb.d/10-service-passwords.sh' </dev/null >/dev/null
echo "Usuarios de la base al dia."
