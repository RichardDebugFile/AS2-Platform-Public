#!/usr/bin/env bash
# Crea en Azure la infraestructura de la plataforma (HU-22): grupo de recursos, red, IP publica con
# nombre DNS y una maquina virtual Ubuntu con acceso solo por clave SSH. Requiere "az login" previo.
# Se puede repetir: los recursos que ya existen se conservan. Tiene costo (ver README.md).
#
#   SSH_SOURCE_IP=192.0.2.10 SSH_PUBLIC_KEY=~/.ssh/as2_azure.pub DNS_LABEL=mi-plataforma \
#       VNET_PREFIX=<rango privado CIDR> ./provision.sh
#
# Opcionales: SUBNET_PREFIX, RESOURCE_GROUP, LOCATION, VM_SIZE, VM_NAME, ADMIN_USERNAME, SHUTDOWN_UTC (HHMM) y, para el
# presupuesto con avisos, BUDGET_EMAIL y BUDGET_AMOUNT (USD al mes).
set -euo pipefail

: "${SSH_SOURCE_IP:?Indique la IP publica desde la que se administra el servidor}"
: "${SSH_PUBLIC_KEY:?Indique la ruta de la clave publica SSH}"
: "${DNS_LABEL:?Indique la etiqueta DNS de la IP publica}"
: "${VNET_PREFIX:?Indique el rango privado de la red virtual, en notacion CIDR}"
SUBNET_PREFIX="${SUBNET_PREFIX:-$VNET_PREFIX}"
RESOURCE_GROUP="${RESOURCE_GROUP:-rg-as2-platform}"
LOCATION="${LOCATION:-mexicocentral}"
VM_NAME="${VM_NAME:-vm-as2}"
VM_SIZE="${VM_SIZE:-Standard_B2als_v2}"
ADMIN_USERNAME="${ADMIN_USERNAME:-azureuser}"
SHUTDOWN_UTC="${SHUTDOWN_UTC:-0400}"
BUDGET_AMOUNT="${BUDGET_AMOUNT:-20}"
[ -f "$SSH_PUBLIC_KEY" ] || { echo "No existe la clave publica $SSH_PUBLIC_KEY" >&2; exit 1; }

paso() { printf '\n== %s\n' "$1"; }

paso "Grupo de recursos $RESOURCE_GROUP ($LOCATION)"
az group create -n "$RESOURCE_GROUP" -l "$LOCATION" --tags proyecto=as2-platform historia=HU-22 \
    --query properties.provisioningState -o tsv

paso "Reglas de entrada: 80 y 443 publicos, 22 solo desde la IP de administracion"
az network nsg create -g "$RESOURCE_GROUP" -n nsg-as2 -l "$LOCATION" --query NewNSG.provisioningState -o tsv
regla() { # nombre prioridad puerto origen
    az network nsg rule create -g "$RESOURCE_GROUP" --nsg-name nsg-as2 -n "$1" --priority "$2" \
        --direction Inbound --access Allow --protocol Tcp --destination-port-ranges "$3" \
        --source-address-prefixes "$4" --query provisioningState -o tsv
}
regla https 100 443 Internet
regla http 110 80 Internet
regla ssh-admin 120 22 "$SSH_SOURCE_IP/32"

paso "Red e IP publica"
az network vnet create -g "$RESOURCE_GROUP" -n vnet-as2 -l "$LOCATION" --address-prefixes "$VNET_PREFIX" \
    --subnet-name snet-as2 --subnet-prefixes "$SUBNET_PREFIX" --network-security-group nsg-as2 \
    --query newVNet.provisioningState -o tsv
az network public-ip create -g "$RESOURCE_GROUP" -n pip-as2 -l "$LOCATION" --sku Standard \
    --allocation-method Static --version IPv4 --dns-name "$DNS_LABEL" \
    --query publicIp.provisioningState -o tsv

paso "Maquina virtual $VM_NAME ($VM_SIZE)"
if az vm show -g "$RESOURCE_GROUP" -n "$VM_NAME" --query name -o tsv >/dev/null 2>&1; then
    echo "Ya existe: se conserva."
else
    az vm create -g "$RESOURCE_GROUP" -n "$VM_NAME" -l "$LOCATION" --image Ubuntu2404 --size "$VM_SIZE" \
        --admin-username "$ADMIN_USERNAME" --authentication-type ssh --ssh-key-values "$SSH_PUBLIC_KEY" \
        --vnet-name vnet-as2 --subnet snet-as2 --public-ip-address pip-as2 --nsg "" \
        --os-disk-size-gb 32 --storage-sku StandardSSD_LRS --query powerState -o tsv
fi

paso "Apagado automatico diario a las $SHUTDOWN_UTC UTC"
# El apagado automatico de Azure no existe en todas las regiones (por ejemplo, en mexicocentral).
az vm auto-shutdown -g "$RESOURCE_GROUP" -n "$VM_NAME" --time "$SHUTDOWN_UTC" --query status -o tsv 2>/dev/null \
    || echo "AVISO: no disponible en $LOCATION. La maquina sigue encendida hasta que se desasigne (az vm deallocate)."

if [ -n "${BUDGET_EMAIL:-}" ]; then
    paso "Presupuesto mensual de $BUDGET_AMOUNT USD con avisos (no detiene el gasto)"
    aviso() { printf '"aviso%s":{"enabled":true,"operator":"GreaterThanOrEqualTo","threshold":%s,"thresholdType":"Actual","contactEmails":["%s"]}' "$1" "$1" "$BUDGET_EMAIL"; }
    subscription="$(az account show --query id -o tsv | tr -d '\r')"
    inicio="$(date -u +%Y-%m-01)"
    fin="$(( $(date -u +%Y) + 1 ))-$(date -u +%m)-01"
    az rest --method put \
        --url "https://management.azure.com/subscriptions/$subscription/providers/Microsoft.Consumption/budgets/as2-mensual?api-version=2023-05-01" \
        --body "{\"properties\":{\"category\":\"Cost\",\"amount\":$BUDGET_AMOUNT,\"timeGrain\":\"Monthly\",\"timePeriod\":{\"startDate\":\"${inicio}T00:00:00Z\",\"endDate\":\"${fin}T00:00:00Z\"},\"notifications\":{$(aviso 50),$(aviso 80),$(aviso 100)}}}" \
        --query name -o tsv
fi

paso "Listo"
az network public-ip show -g "$RESOURCE_GROUP" -n pip-as2 --query dnsSettings.fqdn -o tsv
