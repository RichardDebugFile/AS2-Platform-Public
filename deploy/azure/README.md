# Despliegue en una máquina virtual de Azure

Ejecuta en un servidor Linux el mismo `deploy/docker/docker-compose.yml` que se usa en local, con nombre
público y certificado de Let's Encrypt. Pensado para una máquina de 2 vCPU y 4 GB.

| Archivo | Para qué sirve | Dónde se ejecuta |
|---|---|---|
| `provision.sh` | Crea grupo de recursos, red, IP con nombre DNS, máquina virtual y presupuesto | Equipo del administrador |
| `server-setup.sh` | Instala Docker, certbot y 2 GB de memoria de intercambio | Servidor, con `sudo` |
| `docker-compose.azure.yml` | Límites de memoria, versión de las imágenes y validación del certificado | Servidor |
| `install-auto-shutdown.sh` | Programa el apagado diario que detiene el cobro de la máquina | Servidor, con `sudo` |
| `issue-cert.sh` | Emite e instala el certificado; certbot lo llama de nuevo al renovar | Servidor, con `sudo` |

## 1. Crear la infraestructura

Los recursos tienen costo. Requiere la CLI de Azure con la sesión iniciada (`az login`).

```bash
ssh-keygen -t ed25519 -f ~/.ssh/as2_azure
SSH_SOURCE_IP=192.0.2.10 SSH_PUBLIC_KEY=~/.ssh/as2_azure.pub DNS_LABEL=mi-plataforma \
    VNET_PREFIX=<rango privado CIDR> BUDGET_EMAIL=admin@example.com ./provision.sh
```

Quedan abiertos los puertos 80 y 443, y el 22 solo para `SSH_SOURCE_IP`. Algunos proveedores de internet
usan una IP distinta según el destino. Si SSH no responde, compruebe con qué IP llega la conexión a la
máquina y corrija la regla:

```bash
az network nsg rule update -g rg-as2-platform --nsg-name nsg-as2 -n ssh-admin \
    --source-address-prefixes 192.0.2.10/32
```

El presupuesto avisa por correo, pero no detiene el gasto. La máquina recibe una identidad administrada con un
rol propio que solo permite desasignarla; la usa el apagado diario de la sección 3.

## 2. Preparar el servidor e instalar la plataforma

Copie los archivos de esta carpeta a `/opt/as2/azure` después de ejecutar `server-setup.sh`. Las imágenes se
construyen fuera del servidor y se cargan con `docker load`, con las etiquetas
`as2-platform-services:<versión>` y `as2-platform-console:<versión>`.

```bash
git clone --branch v<versión> https://github.com/RichardDebugFile/AS2-Platform-Public.git /opt/as2/repo
cd /opt/as2/repo/deploy/docker
SERVER_NAME=as2.example.com ./init-env.sh > /dev/null   # la contraseña inicial queda en .env
```

Añada al `.env` del servidor:

```bash
COMPOSE_FILE=docker-compose.yml:/opt/as2/azure/docker-compose.azure.yml
AS2_VERSION=<versión>
AS2_PUBLIC_URL=https://as2.example.com/as2/receive
AS2_MDN_CALLBACK_URL=https://as2.example.com/internal/as2/mdn-callback
```

Con `COMPOSE_FILE` en el `.env`, los scripts de `deploy/docker` funcionan sin cambios:

```bash
./start.sh --no-build
sudo /opt/as2/azure/issue-cert.sh
SMOKE_HOST=as2.example.com ./smoke-test.sh
```

La imagen de la versión 0.9.0 no incluye la ruta de validación de Let's Encrypt. Para esa versión hay que
montar `deploy/docker/nginx/default.conf.template` sobre `/etc/nginx/templates/default.conf.template` en el
servicio `proxy`, con un archivo compose adicional.

## 3. Detener y arrancar

Apagar Ubuntu no detiene el cobro de la máquina: hay que desasignarla. El disco y la IP se siguen cobrando. Al
arrancar, los contenedores vuelven solos.

```bash
az vm deallocate -g rg-as2-platform -n vm-as2
az vm start -g rg-as2-platform -n vm-as2
```

`install-auto-shutdown.sh` la desasigna cada día a las 23:00 de Ecuador. `SHUTDOWN_AT` cambia la hora. Para una
noche concreta, `sudo systemctl stop as2-deallocate.timer` lo suspende hasta el siguiente arranque. Encenderla
después de esa hora no la apaga de nuevo hasta el día siguiente.

Los respaldos quedan en el disco del servidor (`deploy/docker/backups`). Copie los importantes a otro equipo.
