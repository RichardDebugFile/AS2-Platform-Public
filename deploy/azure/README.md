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

### Identidad AS2 de la plataforma

Para intercambiar con socios reales, la plataforma necesita su propia clave y certificado AS2. Se generan en
el servidor, con el usuario que despliega, y la clave privada no sale de la máquina:

```bash
cd /opt/as2/repo/deploy/docker
./init-as2-identity.sh --as2-id TESIS-AS2-UDLA --org TESIS-AS2-UDLA --country EC --days 730
docker compose up -d as2-adapter
```

El script crea `as2-identity/plataforma.p12` (RSA 2048, SHA-256, autofirmado, válido 730 días), guarda su
contraseña solo en `.env` y configura `AS2_OUR_AS2_ID`, `AS2_KEYSTORE_PATH`, `AS2_KEY_ALIAS` y
`AS2_KEYSTORE_PASSWORD`. Si la identidad ya existe la conserva; `--replace` la renueva y guarda la anterior
con la fecha. Guarde una copia del `.p12` y de su contraseña fuera del servidor: sin ellos no se pueden
descifrar los mensajes que los socios cifren con ese certificado.

En la consola, **Perfil del servidor** muestra el ID AS2, la URL de recepción y la huella SHA-256, y descarga
el certificado público en `.cer` (DER), `.crt` (PEM) o `.pem`.

### Datos para configurar a un socio

| Dato que pide el servidor del socio | Valor |
|---|---|
| AS2 ID de la plataforma (AS2-To de lo que envía el socio) | `AS2_OUR_AS2_ID`, p. ej. `TESIS-AS2-UDLA` |
| URL de recepción | `https://<nombre público>/as2/receive` (`AS2_PUBLIC_URL`) |
| Certificado de firma y de cifrado | El mismo: `as2-public.cer` (o `.crt`) del Perfil del servidor |
| Huella del certificado | La que muestra el Perfil del servidor; confírmela con el socio por otro medio |
| Firma / cifrado que acepta la plataforma | SHA-256 (también SHA-1, SHA-384, SHA-512) / AES-256-CBC (también AES-128, AES-192, 3DES) |
| MDN | Firmado, síncrono o asíncrono; para el asíncrono, `AS2_MDN_CALLBACK_URL` |
| TLS | Certificado de Let's Encrypt del nombre público, emitido por una CA conocida |

En la consola, la ficha del socio recibe su AS2 ID, su URL, sus certificados de firma y cifrado y, si su
servidor HTTPS no usa una CA conocida, su certificado SSL.

## 3. Detener y arrancar

Apagar Ubuntu no detiene el cobro de la máquina: hay que desasignarla. El disco y la IP se siguen cobrando. Al
arrancar, los contenedores vuelven solos.

```bash
az vm deallocate -g rg-as2-platform -n vm-as2
az vm start -g rg-as2-platform -n vm-as2
```

`install-auto-shutdown.sh` la desasigna cada día a las 23:00 de Ecuador. `SHUTDOWN_AT` cambia la hora. Para una
noche concreta, `sudo systemctl stop as2-deallocate.timer` lo suspende hasta el siguiente arranque. Encenderla
después de esa hora no la apaga de nuevo hasta el día siguiente. Para dejarla encendida varios días, por ejemplo
mientras se mide la disponibilidad, `KEEP_ON_UNTIL` indica la noche en que el apagado vuelve solo:

```bash
sudo KEEP_ON_UNTIL=2027-01-08 /opt/as2/repo/deploy/azure/install-auto-shutdown.sh
```

**Disponibilidad** (`.github/workflows/uptime.yml`) comprueba desde GitHub cada 5 minutos la redirección a HTTPS,
la consola y la API. Un fallo se repite a los 20 segundos antes de contarlo, y lo que no se pudo medir se informa
aparte, no como caída. Necesita el secreto del repositorio `UPTIME_URL` con la dirección pública (`https://...`),
fuera del entorno `azure` para que no pida aprobación en cada ejecución. Se lanza una vez a mano (**Run workflow**,
rama `develop` o `main`) y cada ejecución lanza la siguiente hasta la fecha de fin: no elimine esa rama mientras
mide. El propio workflow indica cómo descargar los resultados y calcular el porcentaje.

Los respaldos quedan en el disco del servidor (`deploy/docker/backups`). Copie los importantes a otro equipo.

## 4. Publicar y desplegar desde GitHub Actions

**Imágenes de la plataforma** construye las imágenes de servicios y consola y las escanea con Trivy.
Cualquier CVE crítico bloquea la publicación. Un push a `main` publica ambas imágenes en GHCR con el SHA
completo como etiqueta tras superar los escaneos. En el PR se ejecutan la construcción, el escaneo y la
prueba de despliegue y reversión con una base aislada.

**Despliegue en la VM** funciona como entrega continua. Cuando una versión llega a `main` y
**Imágenes de la plataforma** termina bien, el despliegue arranca solo con el SHA de ese commit y queda
**esperando aprobación** en el entorno protegido `azure`. Hasta que se aprueba no toca Azure ni el
servidor; si no se aprueba en 30 días, GitHub lo descarta. Una versión nueva que llega mientras otra espera
la reemplaza. Para redesplegar una versión publicada concreta queda **Actions → Run workflow** en `main`,
con su SHA.

Al aprobarlo:

1. Descarga las dos imágenes de GHCR con el token del job.
2. Si la VM está desasignada, la enciende y espera a que acepte SSH.
3. Abre el puerto 22 solo para la IPv4 del runner, transfiere las imágenes y ejecuta `deploy-version.sh`:
   lleva el clon `/opt/as2/repo` al commit de las imágenes (así llegan los cambios de `docker-compose.yml`,
   de los scripts de la base y de `docker-compose.azure.yml`, que copia a `/opt/as2/azure`), espera la base,
   crea los usuarios nuevos de la base (`db/ensure-roles.sh`), respalda las cuatro bases, despliega y, si un
   servicio no queda sano, vuelve a la versión y al commit anteriores. El clon debe pertenecer al usuario de
   despliegue para que git lo acepte.
4. Comprueba desde internet que HTTP redirige a HTTPS, que la consola responde con un certificado válido y
   que la API exige sesión.
5. Quita la regla de SSH y, si la VM estaba apagada, la vuelve a desasignar. En la ejecución manual,
   **Dejar la VM encendida** la mantiene encendida hasta el apagado diario.

El resumen del run muestra la versión, el estado inicial de la VM y las comprobaciones.

### Configuración en GitHub

En **Settings → Environments → azure**:

- **Required reviewers**: el administrador. Es la aprobación que detiene cada despliegue. Sin
  **Prevent self-review**, para que quien fusiona la release pueda aprobarla.
- **Deployment branches and tags**: solo `main`.
- Variable `AZURE_VM_NAME` si la máquina no se llama `vm-as2`.

Configure estos secretos en el entorno `azure`:

| Secrets | Contenido |
|---|---|
| `AZURE_CLIENT_ID`, `AZURE_TENANT_ID`, `AZURE_SUBSCRIPTION_ID` | Identificadores para el inicio de sesión federado |
| `AZURE_RESOURCE_GROUP`, `AZURE_NSG` | Grupo y NSG donde se permite el SSH temporal |
| `DEPLOY_HOST`, `DEPLOY_USER` | Nombre DNS y cuenta técnica de SSH con acceso a Docker |
| `DEPLOY_SSH_KEY` | Clave privada dedicada al entorno |
| `DEPLOY_KNOWN_HOSTS` | Clave pública del host SSH, verificada por administración |

La identidad administrada `id-as2-github-deploy` inicia sesión con una credencial federada cuyo sujeto
debe coincidir exactamente con el que envía GitHub. GitHub incluye los identificadores numéricos del
propietario y del repositorio:

```bash
az identity federated-credential create --name github-entorno-azure \
    --identity-name id-as2-github-deploy --resource-group rg-as2-platform \
    --issuer https://token.actions.githubusercontent.com \
    --subject "repo:RichardDebugFile@123910016/AS2-Platform-Public@1391424326:environment:azure" \
    --audiences api://AzureADTokenExchange
```

Si el inicio de sesión falla con `AADSTS700213`, compare el sujeto que muestra el log del paso con el
de la credencial.

La identidad federada tiene permisos sobre las reglas del NSG del servidor y un rol propio que solo
permite consultar, encender y desasignar la máquina. Se crea una vez desde el equipo del administrador (en
Git Bash, con `MSYS_NO_PATHCONV=1`), con el identificador de la aplicación de `AZURE_CLIENT_ID`:

```bash
grupo=$(az group show -n rg-as2-platform --query id -o tsv)
az role definition create --role-definition "{
  \"Name\": \"AS2 despliegue - encender VM\",
  \"Description\": \"Consultar, encender y desasignar la VM de la plataforma AS2 desde GitHub Actions\",
  \"Actions\": [\"Microsoft.Compute/virtualMachines/read\",
              \"Microsoft.Compute/virtualMachines/instanceView/read\",
              \"Microsoft.Compute/virtualMachines/start/action\",
              \"Microsoft.Compute/virtualMachines/deallocate/action\"],
  \"AssignableScopes\": [\"$grupo\"]}"
az role assignment create --assignee <AZURE_CLIENT_ID> --role "AS2 despliegue - encender VM" \
    --scope "$grupo/providers/Microsoft.Compute/virtualMachines/vm-as2"
```

Para el SSH temporal, el job usa la prioridad 130 para una regla `gh-deploy-…` que permite únicamente la
IPv4 del runner. El paso final la quita incluso si falla el despliegue. Si GitHub interrumpe el runner y el paso final queda sin ejecutar, quite la regla del
run desde Azure antes de reintentar.

El servidor guarda los cuatro respaldos del despliegue en `backups/predeploy.*` antes de sustituir
contenedores. Si Compose detecta un problema de salud, el script intenta levantar las imágenes anteriores
y devuelve error al workflow. La reversión automática requiere migraciones compatibles con la versión
anterior. Si una versión trae una migración incompatible, no apruebe su despliegue automático: planifique la ventana y la restauración de datos a partir del
respaldo previo, que puede descartar escrituras posteriores.
