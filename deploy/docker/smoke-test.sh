#!/usr/bin/env bash
# Verifica los criterios de aceptacion de HU-07 (y las carpetas de HU-09) sobre el entorno levantado
# con docker compose, ademas del tablero y, con el perfil demo, un envio AS2 con su MDN (HU-22).
# Uso: ./smoke-test.sh   (desde deploy/docker, con el entorno arriba)
# En un servidor con nombre publico y certificado de una CA: SMOKE_HOST=<nombre> ./smoke-test.sh
# En GitHub Actions cada resultado queda ademas como anotacion del job.
set -uo pipefail
cd "$(dirname "$0")"
set -a; . ./.env; set +a
# Git Bash: no convertir en rutas de Windows las rutas de los contenedores que se pasan a docker.
# (MSYS_NO_PATHCONV no sirve aqui: curl.exe necesita la conversion de la ruta de mktemp.)
export MSYS2_ARG_CONV_EXCL="/bin/;/mnt/;/opt/;/usr/local/"
HTTP_PORT="${HTTP_PORT:-80}"; HTTPS_PORT="${HTTPS_PORT:-443}"
HOST="${SMOKE_HOST:-localhost}"
BASE="https://$HOST:$HTTPS_PORT"
# Origin como lo envia el navegador desde la consola: sin el puerto cuando es el 443.
ORIGIN="https://${SERVER_NAME:-localhost}"; [ "$HTTPS_PORT" = "443" ] || ORIGIN="$ORIGIN:$HTTPS_PORT"
CURL=(curl -sS --max-time 15 -H "Origin: $ORIGIN")
# En local se confia solo en el certificado autofirmado; con SMOKE_HOST, en las CA del sistema.
[ -n "${SMOKE_HOST:-}" ] || CURL+=(--cacert certs/tls.crt)
fallos=0

ok()   { echo "OK    $1"; [ -n "${GITHUB_ACTIONS:-}" ] && echo "::notice title=HU-07 OK::$1"; return 0; }
fail() { echo "FALLA $1"; [ -n "${GITHUB_ACTIONS:-}" ] && echo "::error title=HU-07 FALLA::$1"; fallos=$((fallos + 1)); }

# 1. HTTP redirige a HTTPS
loc="$(curl -sS -o /dev/null -w '%{http_code} %{redirect_url}' "http://$HOST:$HTTP_PORT/partners")"
[[ "$loc" == "301 https://$HOST:$HTTPS_PORT/partners" ]] && ok "HTTP redirige a HTTPS ($loc)" || fail "HTTP no redirige a HTTPS: $loc"

# 2. HTTPS con certificado valido para el nombre (se valida contra certs/tls.crt) y la consola responde
if "${CURL[@]}" "$BASE/" | grep -q 'id="root"'; then ok "HTTPS con certificado valido sirve la consola"; else fail "HTTPS o certificado invalido"; fi
hsts="$("${CURL[@]}" -o /dev/null -D - "$BASE/" | tr -d '\r' | grep -i '^strict-transport-security' || true)"
[ -n "$hsts" ] && ok "Cabecera HSTS presente" || fail "Falta la cabecera HSTS"

# 3. Solo se publican los puertos del proxy
# Publishers incluye tambien los puertos solo expuestos (EXPOSE) con PublishedPort 0: no cuentan.
# Mailpit (solo con el perfil demo) publica su bandeja web en 127.0.0.1: es una herramienta de prueba.
publicados="$(docker compose ps --format '{{.Service}}{{range .Publishers}}{{if gt .PublishedPort 0}} {{.PublishedPort}}{{end}}{{end}}' \
    | awk 'NF > 1 && $1 != "mailpit" {print $1}' | sort -u | tr '\n' ' ')"
[ "$publicados" = "proxy " ] && ok "Solo el proxy publica puertos" || fail "Servicios con puertos publicados: $publicados"
for p in 5432 8083 8765; do
    if timeout 5 bash -c "exec 3<>/dev/tcp/${SMOKE_HOST:-127.0.0.1}/$p" 2>/dev/null; then fail "El puerto $p es alcanzable desde fuera"; else ok "Puerto $p cerrado desde fuera"; fi
done

# 4. API protegida por el gateway a traves del proxy
code="$("${CURL[@]}" -o /dev/null -w '%{http_code}' "$BASE/api/partners")"
[ "$code" = "401" ] && ok "API sin sesion responde 401" || fail "API sin sesion respondio $code"

# 5. Login por HTTPS: cookies de sesion con Secure
jar="$(mktemp)"
"${CURL[@]}" -c "$jar" -o /dev/null "$BASE/.well-known/jwks.json"
xsrf="$(awk '$6 == "XSRF-TOKEN" {print $7}' "$jar")"
headers="$("${CURL[@]}" -b "$jar" -c "$jar" -o /dev/null -D - -H 'Content-Type: application/json' -H "X-XSRF-TOKEN: $xsrf" \
    -d "{\"username\":\"${ADMIN_USER:-admin}\",\"password\":\"$ADMIN_PASSWORD\"}" "$BASE/auth/login" | tr -d '\r')"
status="$(echo "$headers" | awk 'NR==1 {print $2}')"
access="$(echo "$headers" | grep -i '^set-cookie: access_token=' || true)"
if [ "$status" = "200" ] && echo "$access" | grep -qi 'secure' && echo "$access" | grep -qi 'httponly'; then
    ok "Login por HTTPS: cookie access_token con Secure y HttpOnly"
else
    fail "Login por HTTPS (estado $status): $access"
fi
code="$("${CURL[@]}" -b "$jar" -o /dev/null -w '%{http_code}' "$BASE/users/me")"
[ "$code" = "200" ] && ok "Con la cookie de sesion el gateway deja pasar (/users/me 200)" || fail "/users/me con sesion respondio $code"
code="$("${CURL[@]}" -b "$jar" -o /dev/null -w '%{http_code}' "$BASE/api/partners")"
[ "$code" = "200" ] && ok "Servicio de socios alcanzable por el gateway (/api/partners 200)" || fail "/api/partners con sesion respondio $code"
code="$("${CURL[@]}" -b "$jar" -o /dev/null -w '%{http_code}' "$BASE/api/dashboard")"
[ "$code" = "200" ] && ok "Tablero de Inicio con sesion (/api/dashboard 200)" || fail "/api/dashboard con sesion respondio $code"

# 5b. Carpetas del socio (HU-09): arbol estandar al registrar, enlace verificado con el recurso compartido
xsrf="$(awk '$6 == "XSRF-TOKEN" {print $7}' "$jar")"
api() { "${CURL[@]}" -b "$jar" -c "$jar" -H 'Content-Type: application/json' -H "X-XSRF-TOKEN: $xsrf" "$@"; }
socio="SOCIO-SMOKE-$(date +%s)"; compartida="Smoke$(date +%s)"
alta="$(api -d "{\"partner\":{\"as2Name\":\"$socio\",\"serverAddress\":\"as2.socio.example\",\"port\":4443}}" \
    "$BASE/api/partners/complete")"
id="$(echo "$alta" | sed -n 's/.*"partner":{"id":"\([^"]*\)".*/\1/p')"
if [ -n "$id" ] && docker compose exec -T partners-service sh -c "for d in Archive Certs Error Incoming MDN Outgoing; do test -d /opt/as2_data/partners/$socio/\$d || exit 1; done"; then
    ok "Alta de socio crea su arbol de carpetas en el volumen"
else
    fail "Alta de socio o arbol de carpetas: $(echo "$alta" | head -c 200)"
fi
pre="$(api -d "{\"sharedFolderName\":\"$compartida\"}" "$BASE/api/partners/$id/folders/precheck")"
echo "$pre" | grep -q '"ok":false' && ok "Precheck sin la carpeta compartida: negativo" || fail "Precheck esperado negativo: $pre"
docker compose exec -T partners-service mkdir -p "/mnt/erp/$compartida"
enlace="$(api -d "{\"sharedFolderName\":\"$compartida\"}" "$BASE/api/partners/$id/folders/link")"
if echo "$enlace" | grep -q '"folderState":"SAMBA_LINKED"' \
    && docker compose exec -T partners-service test -L "/opt/as2_data/partners/$socio/Incoming"; then
    ok "Enlace con el recurso compartido: subcarpetas como enlaces simbolicos"
else
    fail "Enlace con el recurso compartido: $(echo "$enlace" | head -c 200)"
fi
code="$("${CURL[@]}" -b "$jar" -o /dev/null -w '%{http_code}' "$BASE/api/partners/folder-statuses")"
[ "$code" = "200" ] && ok "Estado de carpetas de todos los socios (folder-statuses 200)" || fail "folder-statuses respondio $code"
# Limpieza del socio de prueba (la bitacora conserva sus eventos).
api -X DELETE -o /dev/null "$BASE/api/partners/$id"
api -X DELETE -o /dev/null "$BASE/api/partners/$id/purge?confirm=$socio"
docker compose exec -T partners-service rm -rf "/opt/as2_data/partners/$socio" "/mnt/erp/$compartida"
# 5c. Envio AS2 de punta a punta (AS2-160): solo con el perfil demo, contra el socio de prueba OpenAS2.
# Firma, cifra y envia un 850; el MDN debe volver firmado, con disposicion processed y el MIC coincidente.
if [ -n "$(docker compose ps -q --status running openas2 2>/dev/null)" ]; then
    envio="$(api -H 'Content-Type: application/edi-x12' --data-binary @- \
        "$BASE/api/as2/test-send?fileName=smoke-850.edi" <<'EDI'
ISA*00*          *00*          *12*ID-SOCIO       *08*ID-EMPRESA     *261101*0930*U*00401*000000123*0*T*>~
GS*PO*ID-SOCIO*ID-EMPRESA*20261101*0930*456*X*004010~
ST*850*0789~
BEG*00*SA*OC-2026-001**20261101~
PO1*1*120*EA*0.85**VP*ROSA-ROJA-60~
CTT*1~
SE*5*0789~
GE*1*456~
IEA*1*000000123~
EDI
)"
    if grep -q '"delivered":true' <<< "$envio" && grep -Eqi '"disposition":"[^"]*processed"' <<< "$envio" \
        && grep -q '"mdnSignatureValid":true' <<< "$envio" && grep -q '"micMatches":true' <<< "$envio"; then
        ok "Envio AS2 a OpenAS2: MDN firmado, processed y con el MIC coincidente"
    else
        fail "Envio AS2 a OpenAS2: $(echo "$envio" | head -c 300)"
    fi
else
    echo "--    Envio AS2 de punta a punta omitido: requiere el perfil demo (COMPOSE_PROFILES=demo)"
fi
rm -f "$jar"

# 6. Reinicio automatico del gateway tras un fallo (el proceso termina)
antes="$(docker inspect -f '{{.RestartCount}}' "$(docker compose ps -q gateway)")"
docker compose exec -T gateway sh -c 'kill 1' >/dev/null 2>&1
inicio=$(date +%s); sano=""
for _ in $(seq 1 60); do
    sleep 2
    estado="$(docker inspect -f '{{.State.Health.Status}} {{.RestartCount}}' "$(docker compose ps -q gateway)" 2>/dev/null)"
    if [ "${estado%% *}" = "healthy" ] && [ "${estado##* }" -gt "$antes" ]; then sano=1; break; fi
done
if [ -n "$sano" ]; then ok "El gateway se reinicio solo y volvio a UP en $(( $(date +%s) - inicio )) s"; else fail "El gateway no volvio a UP tras el fallo"; fi

# 7. Respaldo: hay un dump de las ultimas 24 h y se restaura en una base de prueba. Se mira la antiguedad
# del archivo y no la fecha de la carpeta: el ciclo de 24 h empieza al arrancar el contenedor de respaldo,
# asi que pasada la medianoche (UTC) la carpeta del dia puede no existir aun aunque el respaldo este al dia.
reciente() { find backups -mindepth 2 -maxdepth 2 -name auth.dump -mmin -1500 2>/dev/null | sort | tail -n 1; }
for _ in $(seq 1 15); do [ -n "$(reciente)" ] && break; sleep 2; done
ultimo="$(reciente)"
if [ -n "$ultimo" ]; then ok "Respaldo de las ultimas 24 h presente (${ultimo%/auth.dump})"; else fail "No hay respaldo de las ultimas 24 h"; fi
# Respaldo nuevo antes de restaurar: el del arranque puede ser anterior a las migraciones de los
# servicios (la base aun sin tablas).
if ! salida="$(docker compose exec -T backup /bin/sh /usr/local/bin/backup.sh --once 2>&1)"; then
    fail "Respaldo bajo demanda: $(echo "$salida" | paste -sd '|' -)"
fi
if salida="$(docker compose exec -T backup /bin/sh /usr/local/bin/restore-check.sh auth 2>&1)"; then
    ok "$(echo "$salida" | tail -n 1)"
else
    fail "Restauracion de prueba: $(echo "$salida" | paste -sd '|' -)"
fi

echo
if [ "$fallos" -eq 0 ]; then echo "Todos los criterios de HU-07 se cumplen."; else echo "$fallos comprobaciones fallaron."; fi
exit "$fallos"
