#!/usr/bin/env bash
# Programa el apagado diario del servidor (HU-22). A la hora indicada, la maquina pide a Azure que la
# desasigne, para que deje de cobrarse. Usa la identidad administrada y el permiso que crea provision.sh.
# Se ejecuta en el servidor con sudo y se puede repetir para cambiar la hora.
#   sudo ./install-auto-shutdown.sh                                      23:00 de Ecuador
#   sudo SHUTDOWN_AT="20:00:00 America/Guayaquil" ./install-auto-shutdown.sh
#   sudo KEEP_ON_UNTIL=2027-01-08 ./install-auto-shutdown.sh             encendida sin parar hasta la noche de ese dia
#   sudo systemctl disable --now as2-deallocate.timer                    desactiva el apagado
set -euo pipefail
[ "$(id -u)" -eq 0 ] || { echo "Ejecute con sudo." >&2; exit 1; }
SHUTDOWN_AT="${SHUTDOWN_AT:-23:00:00 America/Guayaquil}"
systemd-analyze calendar "*-*-* $SHUTDOWN_AT" >/dev/null
KEEP_ON_UNTIL="${KEEP_ON_UNTIL:-}"
if [ -n "$KEEP_ON_UNTIL" ]; then
    [ "$(date -d "$KEEP_ON_UNTIL" +%F 2>/dev/null)" = "$KEEP_ON_UNTIL" ] \
        || { echo "KEEP_ON_UNTIL debe ser una fecha AAAA-MM-DD." >&2; exit 1; }
    echo "$KEEP_ON_UNTIL" > /etc/as2-keep-on-until
else
    rm -f /etc/as2-keep-on-until
fi

cat > /usr/local/sbin/as2-deallocate <<'SH'
#!/usr/bin/env bash
# Desasigna esta maquina con su identidad administrada. Lo instala install-auto-shutdown.sh.
set -euo pipefail
# Pausa con fecha de fin (KEEP_ON_UNTIL): al llegar ese dia, el apagado vuelve solo.
until="$(cat /etc/as2-keep-on-until 2>/dev/null || true)"
if [[ "$(TZ=America/Guayaquil date +%F)" < "$until" ]]; then
    echo "El servidor permanece encendido hasta la noche del $until."
    exit 0
fi
metadata="http://169.254.169.254/metadata"
id="$(curl -fsS --noproxy '*' -H Metadata:true "$metadata/instance/compute/resourceId?api-version=2021-02-01&format=text")"
token="$(curl -fsS --noproxy '*' -H Metadata:true \
    "$metadata/identity/oauth2/token?api-version=2018-02-01&resource=https%3A%2F%2Fmanagement.azure.com%2F" \
    | python3 -c 'import json, sys; print(json.load(sys.stdin)["access_token"])')"
# El token va por la entrada estandar para que no aparezca en la lista de procesos.
printf 'header = "Authorization: Bearer %s"\n' "$token" | curl -fsS --retry 5 --retry-all-errors -K - \
    -X POST -H 'Content-Length: 0' -o /dev/null -w 'Azure acepto la desasignacion (HTTP %{http_code})\n' \
    "https://management.azure.com$id/deallocate?api-version=2024-07-01"
SH
chmod 755 /usr/local/sbin/as2-deallocate

cat > /etc/systemd/system/as2-deallocate.service <<'UNIT'
[Unit]
Description=Desasigna la maquina virtual de la plataforma AS2
Wants=network-online.target
After=network-online.target

[Service]
Type=oneshot
ExecStart=/usr/local/sbin/as2-deallocate
UNIT

# Sin Persistent: si la maquina estaba apagada a esa hora, no debe apagarse al volver a encenderla.
cat > /etc/systemd/system/as2-deallocate.timer <<UNIT
[Unit]
Description=Apagado diario de la plataforma AS2

[Timer]
OnCalendar=*-*-* $SHUTDOWN_AT
AccuracySec=1min
Persistent=false

[Install]
WantedBy=timers.target
UNIT

systemctl daemon-reload
systemctl enable -q as2-deallocate.timer
systemctl restart as2-deallocate.timer
systemctl list-timers as2-deallocate.timer --no-pager | sed -n 1,2p
if [ -n "$KEEP_ON_UNTIL" ]; then echo "El apagado diario empieza de nuevo la noche del $KEEP_ON_UNTIL."; fi
