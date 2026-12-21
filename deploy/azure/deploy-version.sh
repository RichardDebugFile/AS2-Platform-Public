#!/usr/bin/env bash
set -euo pipefail
umask 077

version=${1:-}
if [[ ! $version =~ ^[0-9a-f]{40}$ ]]; then
    echo "Indique el SHA de 40 caracteres de las imágenes a desplegar." >&2
    exit 2
fi

cd "${DEPLOY_DIR:-/opt/as2/repo/deploy/docker}"
mkdir -p backups
exec 9>backups/.deploy.lock
flock -n 9 || { echo "Ya hay un despliegue en curso." >&2; exit 1; }

# La variable se lee sin ejecutar .env ni escribir su contenido en la salida.
previous=$(sed -n 's/^AS2_VERSION=//p' .env)
if [[ ! $previous =~ ^[[:alnum:]][[:alnum:]_.-]{0,127}$ ]]; then
    echo "Falta una única versión anterior válida en .env." >&2
    exit 1
fi

for image in services console; do
    docker image inspect "as2-platform-$image:$previous" >/dev/null
    docker image inspect "as2-platform-$image:$version" >/dev/null
done
export COMPOSE_PROFILES=
AS2_VERSION=$version docker compose config --quiet

env_next=$(mktemp .env.next.XXXXXXXX)
trap 'rm -f -- "$env_next"' EXIT
sed "s/^AS2_VERSION=.*/AS2_VERSION=$version/" .env > "$env_next"

# Tras encender la VM, la base puede estar arrancando todavía: se espera a que esté sana antes del respaldo.
AS2_VERSION=$previous docker compose up -d --no-build --pull never --wait \
    --wait-timeout "${DB_WAIT_SECONDS:-180}" db

# Usa el respaldo existente con un destino propio para conservar el punto anterior al despliegue.
backup_dir=$(mktemp -d "$PWD/backups/predeploy.XXXXXXXX")
AS2_VERSION=$previous timeout 180 docker compose run --rm -T --no-deps \
    --volume "$backup_dir:/backups" backup --once
for database in auth partners documents alerts; do
    if ! find "$backup_dir" -mindepth 2 -maxdepth 2 -name "$database.dump" -size +0c | grep . >/dev/null; then
        echo "Falta el respaldo de $database. Se cancela el despliegue." >&2
        exit 1
    fi
done

start_stack() {
    AS2_VERSION=$1 docker compose up -d --no-build --pull never --wait \
        --wait-timeout "$2"
}

rollback_on_error() {
    local result=$?
    trap - EXIT
    if [[ -f $env_next ]]; then
        echo "Health DOWN. Restaurando la versión $previous." >&2
        if start_stack "$previous" "${ROLLBACK_WAIT_SECONDS:-300}"; then
            echo "Versión $previous restaurada y sana." >&2
        else
            echo "Falló la recuperación. Respaldo disponible en $backup_dir." >&2
        fi
    fi
    rm -f -- "$env_next"
    exit "$result"
}

trap rollback_on_error EXIT
trap 'exit 130' INT
trap 'exit 143' HUP TERM
start_stack "$version" "${DEPLOY_WAIT_SECONDS:-300}"
mv -f -- "$env_next" .env
trap - EXIT INT HUP TERM
echo "Versión $version sana. Respaldo previo en $backup_dir."
