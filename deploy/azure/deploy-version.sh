#!/usr/bin/env bash
set -euo pipefail
umask 077

# Se ejecuta desde un archivo. Leído por la entrada estándar (bash -s), cualquier comando que también la
# lea, como docker compose exec o run, consumiría el resto del script y bash terminaría con éxito sin
# desplegar. Con el script en un archivo, la entrada se cierra para que ningún comando la espere.
if [[ ! -f ${BASH_SOURCE[0]:-} ]]; then
    echo "Ejecute deploy-version.sh desde un archivo, no por la entrada estándar." >&2
    exit 2
fi
exec </dev/null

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

# El clon del servidor pasa al mismo commit de las imágenes: así llegan los cambios de docker-compose.yml,
# de los scripts de la base y del override de Azure (HU-23). Fuera de un clon de git (prueba) se omite.
repo=$(git rev-parse --show-toplevel 2>/dev/null || true)
override_dir=${AZURE_DIR:-/opt/as2/azure}
previous_ref=
if [[ -n $repo ]]; then
    previous_ref=$(git -C "$repo" rev-parse HEAD)
    [[ -f $override_dir/docker-compose.azure.yml ]] && cp -p -- "$override_dir/docker-compose.azure.yml" backups/.override.previous
fi

sync_source() {
    [[ -n $repo ]] || return 0
    git -C "$repo" fetch --quiet origin "$1"
    git -C "$repo" checkout --quiet --detach "$1"
    if [[ -d $override_dir && -f $repo/deploy/azure/docker-compose.azure.yml ]]; then
        install -m 0644 -- "$repo/deploy/azure/docker-compose.azure.yml" "$override_dir/docker-compose.azure.yml"
    fi
}

restore_source() {
    [[ -n $previous_ref ]] || return 0
    git -C "$repo" checkout --quiet --detach "$previous_ref"
    if [[ -f backups/.override.previous ]]; then
        install -m 0644 -- backups/.override.previous "$override_dir/docker-compose.azure.yml"
    fi
}

abort_before_start() {
    local result=$?
    restore_source || echo "No se pudo volver al commit $previous_ref del clon." >&2
    rm -f -- "${env_next:-}"
    exit "$result"
}
trap abort_before_start EXIT
sync_source "$version"
# Claves que agregan versiones nuevas (p. ej. ALERTS_INGEST_TOKEN): se añaden al .env sin tocar las demás.
if [[ -x init-env.sh ]]; then
    ./init-env.sh >/dev/null
fi

for image in services console; do
    docker image inspect "as2-platform-$image:$previous" >/dev/null
    docker image inspect "as2-platform-$image:$version" >/dev/null
done
export COMPOSE_PROFILES=
AS2_VERSION=$version docker compose config --quiet

env_next=$(mktemp .env.next.XXXXXXXX)
sed "s/^AS2_VERSION=.*/AS2_VERSION=$version/" .env > "$env_next"

# Tras encender la VM, la base puede estar arrancando todavía: se espera a que esté sana antes del respaldo.
AS2_VERSION=$previous docker compose up -d --no-build --pull never --wait \
    --wait-timeout "${DB_WAIT_SECONDS:-180}" db
# Usuarios de la base que agregan versiones nuevas (alerts_reader, HU-21) en una base ya creada.
if [[ -x db/ensure-roles.sh ]]; then
    AS2_VERSION=$previous ./db/ensure-roles.sh
fi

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
        restore_source || echo "No se pudo volver al commit $previous_ref del clon." >&2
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
rm -f -- backups/.override.previous
trap - EXIT INT HUP TERM
echo "Versión $version sana. Respaldo previo en $backup_dir."
