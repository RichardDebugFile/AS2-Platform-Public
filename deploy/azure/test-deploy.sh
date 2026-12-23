#!/usr/bin/env bash
# Prueba el despliegue real de Compose con datos y contenedores desechables.
set -euo pipefail
umask 077

source_dir=$(cd -- "$(dirname -- "$0")" && pwd)
fixture=$(mktemp -d)
old=$(openssl rand -hex 20)
good=$(openssl rand -hex 20)
bad=$(openssl rand -hex 20)
export COMPOSE_PROJECT_NAME="as2-deploy-test-${old:0:12}"
export DEPLOY_DIR=$fixture
export DEPLOY_WAIT_SECONDS=45
cd "$fixture"

cleanup() {
    docker compose down >/dev/null 2>&1 || true
    for version in "$old" "$good" "$bad"; do
        docker image rm "as2-platform-services:$version" "as2-platform-console:$version" >/dev/null 2>&1 || true
    done
    rm -f -- .env backups/.deploy.lock compose.yaml deploy.log deploy-good.log stdin.log
    find "$fixture/backups" -type f -name '*.dump' -delete 2>/dev/null || true
    find "$fixture/backups" -depth -type d -empty -delete 2>/dev/null || true
    cd /
    rmdir -- "$fixture"
}
trap cleanup EXIT

printf 'AS2_VERSION=%s\nPOSTGRES_PASSWORD=%s\n' "$old" "$(openssl rand -hex 24)" > .env
cat > compose.yaml <<'YAML'
services:
  app:
    image: as2-platform-services:${AS2_VERSION}
    command: ["sleep", "3600"]
    healthcheck:
      test: ["CMD", "test", "-f", "/ready"]
      interval: 1s
      timeout: 1s
      retries: 2
  db:
    image: postgres:16-alpine
    environment:
      POSTGRES_PASSWORD: ${POSTGRES_PASSWORD}
    tmpfs: [/var/lib/postgresql/data]
    healthcheck:
      test: ["CMD", "pg_isready", "-U", "postgres", "-h", "127.0.0.1"]
      interval: 1s
      timeout: 1s
      retries: 15
  backup:
    image: postgres:16-alpine
    user: ${BACKUP_TEST_USER}
    entrypoint: ["/bin/sh", "/usr/local/bin/backup.sh"]
    environment:
      PGHOST: db
      PGUSER: postgres
      PGPASSWORD: ${POSTGRES_PASSWORD}
    volumes:
      - ./backups:/backups
      - ${BACKUP_TEST_SCRIPT}:/usr/local/bin/backup.sh:ro
    depends_on:
      db: { condition: service_healthy }
YAML
export BACKUP_TEST_SCRIPT="$source_dir/../docker/backup/backup.sh"
BACKUP_TEST_USER="$(id -u):$(id -g)"
export BACKUP_TEST_USER
mkdir backups
docker pull postgres:16-alpine
docker pull alpine:3.22
printf 'FROM alpine:3.22\nRUN touch /ready\n' | docker build -t "as2-platform-services:$old" -
docker tag "as2-platform-services:$old" "as2-platform-services:$good"
docker tag alpine:3.22 "as2-platform-services:$bad"
for version in "$old" "$good" "$bad"; do docker tag alpine:3.22 "as2-platform-console:$version"; done

docker compose up -d --no-build --wait --wait-timeout 45 app db
for database in auth partners documents alerts; do
    docker compose exec -T db createdb -U postgres "$database"
done
docker compose exec -T db psql -v ON_ERROR_STOP=1 -U postgres -d auth \
    -c 'CREATE TABLE deploy_test (id int PRIMARY KEY); INSERT INTO deploy_test VALUES (42);'

if bash -s -- "$good" < "$source_dir/deploy-version.sh" > stdin.log 2>&1; then
    echo "Se esperaba que el script rechazara ejecutarse por la entrada estándar." >&2
    exit 1
fi
grep -Fq "desde un archivo" stdin.log
grep -Fxq "AS2_VERSION=$old" .env

# Con la entrada estándar abierta, como al llegar por SSH: ningún paso debe quedarse esperándola.
bash "$source_dir/deploy-version.sh" "$good" < /dev/zero | tee deploy-good.log
grep -Fq "Versión $good sana." deploy-good.log
grep -Fxq "AS2_VERSION=$good" .env
[[ $(docker inspect --format '{{.Config.Image}}' "$(docker compose ps -q app)") == "as2-platform-services:$good" ]]

if bash "$source_dir/deploy-version.sh" "$bad" > deploy.log 2>&1; then
    echo "Se esperaba que el despliegue defectuoso fallara." >&2
    exit 1
fi
cat deploy.log
grep -Fq "Versión $good restaurada y sana." deploy.log
grep -Fxq "AS2_VERSION=$good" .env
[[ $(docker inspect --format '{{.Config.Image}} {{.State.Health.Status}}' "$(docker compose ps -q app)") \
    == "as2-platform-services:$good healthy" ]]
[[ $(docker compose exec -T db psql -At -U postgres -d auth -c 'SELECT id FROM deploy_test') == 42 ]]
[[ $(find backups -name '*.dump' -size +0c | wc -l) -ge 8 ]]
echo "Despliegue sano, reversión, respaldos y dato persistente verificados."
