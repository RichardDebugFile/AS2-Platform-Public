#!/bin/sh
# Se ejecuta al crear el volumen de la base (docker-entrypoint-initdb.d), despues de
# db/init/01-create-databases.sql y 02-alerts-reader.sql: cambia la contrasena de cada usuario de servicio
# (y del lector de las reglas DATA, HU-21) por la del .env; los scripts SQL los crean con contrasenas de
# desarrollo. start.sh y deploy-version.sh lo repiten para las instalaciones existentes.
set -eu
for svc in auth partners documents alerts alerts_reader; do
    var="$(echo "$svc" | tr '[:lower:]' '[:upper:]')_DB_PASSWORD"
    pass="$(printenv "$var" || true)"
    if [ -n "$pass" ]; then
        psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d postgres \
             -v svc="$svc" -v pass="$pass" <<'SQL'
ALTER ROLE :"svc" PASSWORD :'pass';
SQL
        echo "contrasena de $svc actualizada"
    fi
done
