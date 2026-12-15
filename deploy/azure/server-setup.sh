#!/usr/bin/env bash
# Prepara el servidor Ubuntu una sola vez (HU-22): memoria de intercambio, Docker Engine con Compose,
# certbot y las carpetas de /opt/as2. Se ejecuta en el servidor con sudo y se puede repetir.
set -euo pipefail
[ "$(id -u)" -eq 0 ] || { echo "Ejecute con sudo." >&2; exit 1; }
usuario="${SUDO_USER:?Ejecute con sudo desde el usuario de administracion}"
export DEBIAN_FRONTEND=noninteractive

if [ ! -f /swapfile ]; then
    fallocate -l 2G /swapfile && chmod 600 /swapfile && mkswap /swapfile >/dev/null && swapon /swapfile
    echo '/swapfile none swap sw 0 0' >> /etc/fstab
    echo 'vm.swappiness=10' > /etc/sysctl.d/90-as2.conf && sysctl -q -p /etc/sysctl.d/90-as2.conf
fi

apt-get update -q
apt-get install -yq ca-certificates curl git certbot
if ! command -v docker >/dev/null; then
    # Repositorio oficial de Docker para Ubuntu.
    install -m 0755 -d /etc/apt/keyrings
    curl -fsSL https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc
    chmod a+r /etc/apt/keyrings/docker.asc
    . /etc/os-release
    echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.asc] https://download.docker.com/linux/ubuntu $VERSION_CODENAME stable" \
        > /etc/apt/sources.list.d/docker.list
    apt-get update -q
    apt-get install -yq docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
fi
usermod -aG docker "$usuario"
systemctl enable -q --now docker

install -d -o "$usuario" -g "$usuario" /opt/as2 /opt/as2/azure /opt/as2/acme
echo "Servidor listo: $(docker --version); $(docker compose version)"
