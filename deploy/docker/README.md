# Entorno de ejecución contenerizado

La plataforma corre en contenedores con Docker Compose. Se valida primero en local y el mismo
`docker-compose.yml` se usa luego en el servidor.

El tablero (HU-20) usa `GET /api/dashboard`. El gateway agrega documentos y directorio de socios
con un tiempo máximo de ocho segundos por fuente (`gateway.dashboard.timeout-ms`). Si una fuente
falla, la respuesta incluye `unavailable` con su nombre. `GET /api/documents/report.csv` exporta
el rango y socio seleccionados como CSV UTF-8 con BOM.

### Envío automático desde carpetas (HU-19)

El adaptador sondea `Outgoing` cada 10 s y espera 5 s sin cambios antes de reservar un archivo.
En modo dinámico, renueva cada 60 s los socios habilitados y con carpeta disponible. El modo
por filtro usa un patrón de nombre como `*.edi`. Pide un MDN
síncrono firmado con MIC coincidente. Solo archiva envíos con disposición `processed`; los demás
quedan en `Error` junto con un archivo `.error.txt` con fecha y motivo. Si el proceso se interrumpe
durante un envío, el archivo reservado aparece en Outgoing para que el operador compruebe el
resultado en el repositorio antes de reintentar.

La migración V5 identifica las copias gestionadas por el FileWatcher. El recuperador del repositorio
omite esos documentos para que solo se muevan después de evaluar el MDN.

| Variable | Valor predeterminado |
|---|---|
| `AS2_FILEWATCHER_ENABLED` | `true` |
| `AS2_FILEWATCHER_PARTNERS` | Vacío para descubrimiento dinámico. Los laboratorios pueden usar una lista separada por comas. |
| `AS2_FILEWATCHER_POLL_MS` | `10000` |
| `AS2_FILEWATCHER_STABLE_MS` | `5000` |
| `AS2_FILEWATCHER_MAX_BYTES` | `10485760` |
| `AS2_FILEWATCHER_RETRY_LIMIT_MS` | `120000`: tiempo total de un envío automático con reintentos. |
| `AS2_SEND_RETRY_LIMIT_MS` | `90000`: lo mismo para un envío desde la consola. Debe quedar por debajo de los 120 s que espera el proxy. |

Los reintentos y la espera entre ellos se configuran en la ficha del socio. Solo se reintenta cuando el socio no
responde o devuelve HTTP 408, 429 o 5xx, siempre con el mismo mensaje (mismo Message-ID). No se reintenta un
certificado HTTPS no válido, otro error 4xx ni un MDN con error. Cada intento fallido queda en la bitácora. Si un
socio sigue sin responder tras los reintentos, sus demás archivos esperan a la siguiente revisión de carpetas.

En Socios → Carpetas se consultan contadores, archivos y descargas. ADMIN y OPERATOR pueden
subir un X12 válido a un socio vigilado. El adaptador comparte la raíz de socios y el montaje
ERP de los otros servicios.

| Servicio | Qué es | Puertos publicados |
|---|---|---|
| `proxy` | nginx: TLS, redirección HTTP→HTTPS, consola web y proxy hacia el gateway | 80, 443 |
| `gateway` | Punto único de entrada (JWT, rutas, traza de acceso) | ninguno |
| `auth-service` | Identidad y sesiones | ninguno |
| `partners-service` | Socios comerciales y su configuración AS2 | ninguno |
| `documents-service` | Repositorio de documentos EDI y validación X12 | ninguno |
| `alerts-service` | Configuración del servidor de correo (SMTP) y correo de prueba; reglas de alerta con HU-21 | ninguno |
| `as2-adapter` | Motor AS2 (envío y recepción con firma, cifrado y MDN) | ninguno |
| `as2-certs` | Generación de certificados de prueba en el volumen `as2certs` | ninguno |
| `openas2` | Servidor socio AS2 de prueba (solo con perfil `demo`) | ninguno |
| `mailpit` | Servidor de correo de prueba con bandeja web (solo con perfil `demo`) | 8025, solo en `127.0.0.1` |
| `db` | PostgreSQL 16 con una base y un usuario por servicio | ninguno |
| `backup` | `pg_dump` diario de cada base, conserva 7 días | ninguno |

## Instalación en un comando

En una máquina con Docker, desde la raíz del repositorio:

```bash
./install.sh                          # Linux, macOS o Git Bash
COMPOSE_PROFILES=demo ./install.sh    # con el socio OpenAS2 y el correo de prueba Mailpit
```

```powershell
powershell -ExecutionPolicy Bypass -File .\install.ps1    # Windows: ejecuta install.sh con Git Bash
```

Prepara el `.env` y el certificado, construye las imágenes, crea las carpetas de los socios, arranca
esperando a que los seis servicios, la base y el proxy estén sanos y corre `smoke-test.sh`. Al final
informa el tiempo de arranque y el total. `--no-build` usa las imágenes ya construidas. Se puede
repetir: no sobrescribe secretos ni datos. La contraseña del administrador queda en `ADMIN_PASSWORD`
del `.env` y solo se muestra cuando `init-env.sh` corre en una terminal, para que no quede en los logs
de un pipeline. El workflow `Docker` instala así la plataforma en cada cambio, con un límite de 15
minutos para todo el paso.

`smoke-test.sh` comprueba HTTPS y la redirección, los puertos publicados, el login con cookies
`Secure`, la lista de socios, el tablero de Inicio, las carpetas de un socio, el reinicio automático,
el respaldo restaurable y, con el perfil `demo`, un envío AS2 a OpenAS2 cuyo MDN vuelve firmado, con
disposición `processed` y el MIC coincidente.

## Puesta en marcha

Requisito: Docker (Docker Desktop en Windows). En Windows, los scripts se ejecutan con Git Bash.

Todo en orden con un solo comando (secretos, imágenes, almacenamiento y arranque esperando a que
cada servicio esté sano):

```bash
cd deploy/docker
./start.sh              # ./start.sh --no-build si las imágenes ya están construidas
./stop.sh               # detiene conservando los datos (./stop.sh --purge los borra)
```

### Perfil demo (OpenAS2)

Para probar el envío AS2 de punta a punta con un servidor socio real de código abierto (OpenAS2):

```bash
COMPOSE_PROFILES=demo ./start.sh
```

Con este perfil se levanta el servicio `openas2` con certificados de prueba y los documentos recibidos
quedan en `salida/openas2/recibidos/PLATAFORMA/`.

El perfil también levanta `mailpit`, un servidor de correo de prueba que no envía nada a internet. En
la consola, Alertas → Configuración de correo, se configura con servidor `mailpit`, puerto `1025`,
seguridad "Sin cifrado" y cualquier usuario y contraseña; los correos de prueba se ven en
`http://localhost:8025`. `MAILPIT_WEB_PORT` en `.env` cambia ese puerto.

El envío de prueba usa OpenAS2 y requiere el perfil `demo`. El envío a un socio configurado utiliza
la identidad AS2 y los certificados del acuerdo, con independencia de este perfil.

O paso a paso:

```bash
cd deploy/docker
./init-env.sh                  # una vez: .env con secretos aleatorios y certificado TLS (certs/)
docker compose build           # construye las imágenes
./prepare-storage.sh           # una vez: carpetas de los socios y recurso compartido del ERP
docker compose up -d           # arranca
./smoke-test.sh                # comprueba los criterios de aceptación
```

Consola: `https://localhost` (usuario `admin`; la contraseña la muestra `init-env.sh` y queda en
`.env`). En local el certificado es autofirmado: el navegador pide confirmarlo una vez.

`init-env.sh` no sobrescribe nada que exista y `prepare-storage.sh` se puede repetir sin riesgo.
`.env`, `certs/`, `backups/` y `shared/` no se versionan. El `.env` va unido al volumen de la base:
si se pierde, `init-env.sh` se detiene en lugar de generar contraseñas que la base no aceptaría.

En Git Bash, los comandos manuales que pasan rutas del contenedor a `docker` (por ejemplo
`/bin/sh`) llevan delante `MSYS_NO_PATHCONV=1`, para que no se conviertan en rutas de Windows.

## Comportamiento

* **Solo HTTPS**: el puerto 80 redirige al 443. TLS 1.2/1.3 y cabeceras HSTS, `nosniff`,
  `X-Frame-Options` y `Referrer-Policy`.
* **Cookies `Secure`**: nginx informa `X-Forwarded-Proto: https` y el gateway lo hace llegar a
  auth-service, que marca así las cookies de sesión.
* **Reinicio automático**: todos los contenedores tienen `restart: unless-stopped` y comprobación de
  salud; si un servicio termina por un fallo, Docker lo vuelve a levantar.
* **Logs**: rotación por contenedor (10 MB × 14 archivos).
* **Respaldo**: el contenedor `backup` deja `backups/<fecha>/<base>.dump` al arrancar y cada 24 h,
  y borra los de más de 7 días. Respaldo manual y prueba de restauración en una base temporal:

  ```bash
  docker compose exec backup /bin/sh /usr/local/bin/backup.sh --once
  docker compose exec backup /bin/sh /usr/local/bin/restore-check.sh auth
  ```

## Carpetas de los socios y recurso compartido del ERP

* **Volumen `as2data`** → `/opt/as2_data/partners` en partners-service: el árbol
  `<socio>/{Archive,Certs,Error,Incoming,MDN,Outgoing}` de cada socio. Sobrevive a recrear los
  contenedores (`docker compose down -v` lo borra).
* **Recurso compartido** → `/mnt/erp`: la carpeta de red donde el ERP deja y recoge archivos. En
  local es `./shared`; en el servidor se monta el recurso Samba/CIFS en el host y se indica su ruta en
  `ERP_SHARED_PATH`. El montaje debe permitir escritura al usuario de los contenedores.
* `prepare-storage.sh` crea lo que falte y deja ambos con dueño ese usuario; avisa si el montaje no
  permite escribir. Desde la consola se verifica y se enlaza cada socio con su carpeta del recurso.

## Variables (`.env`)

`.env.example` lista todas las variables, con las de secreto vacías. `init-env.sh` genera el `.env` real.
El stack arranca auth-service, partners-service y alerts-service con `APP_REQUIRE_SECRETS=true`: sin sus
claves (incluido `ALERTS_INGEST_TOKEN`), o con la contraseña de ejemplo del administrador, el servicio no
arranca en lugar de usar claves temporales como en desarrollo. `ALERTS_INGEST_TOKEN` y
`ALERTS_READER_DB_PASSWORD` ya no tienen valor por defecto en `docker-compose.yml`: `init-env.sh` los
añade a un `.env` existente y `start.sh` lo ejecuta en cada arranque.

| Variable | Uso |
|---|---|
| `SERVER_NAME`, `HTTP_PORT`, `HTTPS_PORT` | Nombre público y puertos del proxy |
| `POSTGRES_PASSWORD`, `*_DB_PASSWORD` | Superusuario y usuario de cada base |
| `AUTH_JWT_PRIVATE_KEY_PEM`, `AUTH_JWT_PUBLIC_KEY_PEM` | Par RSA de los JWT (fijo: reiniciar no cierra sesiones) |
| `AUTH_MFA_SECRET_KEY` | Clave AES de los secretos MFA |
| `PARTNERS_SECRET_KEY` | Clave AES de las claves de autenticación básica de los socios (se añade a un `.env` existente) |
| `ALERTS_SECRET_KEY` | Clave AES de la contraseña del servidor de correo |
| `ALERTS_INGEST_TOKEN` | Token compartido entre el gateway y alerts-service para informar cada llamada a la API (reglas de alerta por API; se añade a un `.env` existente) |
| `ALERTS_READER_DB_PASSWORD` | Contraseña de `alerts_reader`, usuario de solo lectura de la base de documentos con el que corren las reglas de datos (se añade a un `.env` existente; `start.sh` crea el usuario si la base ya existía) |
| `ADMIN_USER`, `ADMIN_PASSWORD`, `ADMIN_EMAIL` | Administrador inicial |
| `AS2_SPIKE_ENABLED` | Envío de prueba a OpenAS2 desde la consola (por defecto `true`; el servidor de Azure lo apaga) |
| `BACKUP_INTERVAL_SECONDS`, `BACKUP_RETENTION_DAYS` | Frecuencia y retención del respaldo (opcionales) |
| `ERP_SHARED_PATH` | Ruta del host donde está montado el recurso compartido del ERP (opcional; por defecto `./shared`) |
| `AS2_OUR_AS2_ID`, `AS2_MDN_ADDRESS` | Identificador AS2 de la plataforma y dirección para solicitar acuses |
| `AS2_IDENTITY_DIR`, `AS2_KEYSTORE_PATH` | Directorio local de identidad y ruta del PKCS#12 dentro de `/run/as2-identity` |
| `AS2_KEY_ALIAS`, `AS2_KEYSTORE_PASSWORD` | Alias y contraseña del PKCS#12 de la plataforma |

Para enviar a socios configurados, la plataforma necesita su PKCS#12. `./init-as2-identity.sh --as2-id <ID>
--org <organización>` lo crea en `AS2_IDENTITY_DIR` (por defecto `./as2-identity`), con una contraseña que
solo queda en `.env`, y configura `AS2_OUR_AS2_ID`, `AS2_KEYSTORE_PATH`, `AS2_KEY_ALIAS` y
`AS2_KEYSTORE_PASSWORD`; después, `docker compose up -d as2-adapter`. Un PKCS#12 propio también sirve: se
coloca en `AS2_IDENTITY_DIR` y se configura su ruta dentro del contenedor, por ejemplo
`AS2_KEYSTORE_PATH=/run/as2-identity/plataforma.p12`. Carga los certificados de cifrado y firma
desde la ficha del socio. Si el servidor HTTPS no usa una CA conocida, carga también su certificado
SSL. Los documentos enviados y sus MDN se consultan en el repositorio de la consola.

Para recibir, el socio utiliza `https://<servidor>/as2/receive`, registra el certificado público de
la plataforma y carga su certificado de firma en la consola de socios. El modo de MDN del acuerdo
determina si se entrega en la respuesta o por POST a la URL registrada. Los documentos recibidos
aparecen en el repositorio y se copian a `Incoming`. Los 850, 856 y 810 válidos generan un 997.

Para la recepción de prueba, arranca con `COMPOSE_PROFILES=demo AS2_DEMO_IDENTITY=true ./start.sh`.
Registra en la consola el socio activo `OPENAS2`, con destino `http://openas2:10080` y MDN síncrono
firmado. Carga su certificado público de demo en los usos Cifrado y Firma. Este certificado está en
`/certs/plataforma/openas2.cer` del contenedor `as2-adapter`. Coloca un X12 válido en
`salida/openas2/enviar/`. OpenAS2 lo envía a la plataforma. La bitácora y la copia en `Incoming`
permiten verificar la recepción. El 997 de vuelta se guarda en `salida/openas2/recibidos/PLATAFORMA/`.

## En un servidor

Mismo procedimiento con `SERVER_NAME` = dominio público. Se reemplazan `certs/tls.crt` y
`certs/tls.key` por los de una CA pública (por ejemplo, Let's Encrypt) y se reinicia `proxy`. El
cortafuegos solo debe abrir 22 (SSH por clave), 80 y 443.

Para una máquina virtual de Azure, con certificado de Let's Encrypt que se renueva solo, siga
[`deploy/azure`](../azure/README.md). `SMOKE_HOST=<dominio> ./smoke-test.sh` comprueba el servidor por su
nombre público.

## Verificación automática

El workflow `Docker` de GitHub Actions instala el stack completo con `./install.sh` y el perfil `demo`,
lo que incluye `smoke-test.sh`, y después corre las colecciones de Postman de todos los servicios con
Newman, en cada cambio de `deploy/docker/`, de `install.sh` o de una colección.

## Prueba AS2 de punta a punta sin socio real

Se prueba contra OpenAS2, el socio de prueba del perfil `demo`, y no con una segunda instancia de la
plataforma (`docker-compose.b.yml`):

- OpenAS2 es un software AS2 independiente. Una segunda instancia comparte el mismo código: un error
  de interpretación del estándar se repetiría en los dos extremos y la prueba pasaría igual. Los
  problemas de interoperabilidad de los sprints 6 y 7 (el asunto y el identificador `aes256` que exige
  OpenAS2, los bytes nulos del MDN y el MDN asíncrono) solo aparecieron contra OpenAS2.
- Ya forma parte del stack: el perfil `demo` lo levanta con certificados de prueba y el pipeline lo
  usa en cada cambio. Una segunda instancia duplicaría los seis servicios y la base, con el doble de
  memoria, y exigiría su propio `.env`, certificados y acuerdo cruzado.
- `deploy/interop` queda como el entorno aislado del spike AS2-94 para pruebas manuales con
  `enviar.sh`; no usa la base ni los volúmenes de esta carpeta.

Con `COMPOSE_PROFILES=demo`, la prueba de humo envía un 850 firmado y cifrado a OpenAS2 y exige que el
MDN vuelva firmado, con disposición `processed` y el MIC coincidente; la colección Postman del
`as2-adapter` repite el envío con más comprobaciones. La recepción desde OpenAS2, con su MDN y el 997
de vuelta, se prueba como se describe en la sección de variables.

## Revisión del stack contenerizado (AS2-158)

| Criterio | Estado |
|---|---|
| Dockerfile multi-etapa | Cumple: servicios Java (Maven → JRE Alpine) y consola (Node → nginx) |
| Usuario sin privilegios | Cumple en los servicios Java (`app`), OpenAS2 (UID 1000) y PostgreSQL, que cede los privilegios al arrancar. Excepciones aceptadas, sin puertos publicados: el proceso maestro de nginx abre los puertos 80 y 443 como root y sus trabajadores corren sin privilegios; `backup` corre como root para escribir los volcados en la carpeta del equipo `backups/`, cuyo dueño cambia según la máquina; `as2-certs` genera los certificados de prueba y termina; Mailpit es una imagen de terceros solo del perfil `demo`, publicada en `127.0.0.1` |
| Comprobación de salud | Cumple en la base, los seis servicios, el proxy, OpenAS2 y Mailpit. `backup` es un bucle sin puerto y `as2-certs` termina al generar los certificados |
| Reinicio y logs | `restart: unless-stopped` y rotación de 10 MB × 14 archivos en todos los contenedores |
| Puertos | Solo el proxy publica 80 y 443; la prueba de humo lo verifica |
| Volúmenes | `as2-platform_dbdata`, `as2-platform_as2data` y `as2-platform_as2certs`: Compose antepone el nombre del proyecto. No se renombran a `as2platform-*`, porque un nombre nuevo dejaría huérfanos los datos de las instalaciones existentes, incluido el servidor de Azure |
| `.env.example` sin secretos | Agregado; antes solo existía el `.env` generado |
| Secretos fuera de los logs | `init-env.sh` ya no imprime la contraseña del administrador cuando no corre en una terminal: el pipeline la mostraba en el log de cada ejecución |
| Prueba de humo | Ampliada con el tablero y el envío AS2 con su MDN |

## API con Newman

El envío con MDN asíncrono usa el callback público `/internal/as2/mdn-callback`. El adaptador comprueba
la firma con el certificado del socio antes de registrar el resultado. Si la dirección pública del
callback difiere de `AS2_PUBLIC_URL`, configúrela con `AS2_MDN_CALLBACK_URL`.

La consola ofrece el perfil público del servidor AS2. `AS2_PUBLIC_URL` permite indicar la URL que
se entrega a los socios y `AS2_PUBLIC_TLS_URL` la dirección HTTPS que consulta el adaptador para
mostrar el certificado público. En Compose se consulta el proxy interno por defecto.

Con la plataforma levantada (`COMPOSE_PROFILES=demo ./start.sh`), desde la raíz del repositorio y
con la contraseña del administrador de `.env`:

```bash
pw="$(grep '^ADMIN_PASSWORD=' deploy/docker/.env | cut -d= -f2-)"
for c in gateway auth-service documents-service as2-adapter alerts-service; do
  npx -y newman@6.2.1 run "$c/postman/$c.postman_collection.json" --insecure \
    --env-var host=https://localhost --env-var adminUser=admin --env-var "adminPassword=$pw"
done
npx -y newman@6.2.1 run partners-service/postman/partners-service.postman_collection.json --insecure \
  --env-var host=https://localhost --env-var adminUser=admin --env-var "adminPassword=$pw" \
  --folder "Sesión (vía gateway)" --folder Socios --folder Bitácora --folder Certificados --folder "Catálogo EDI"
```

| Colección | Qué comprueba |
|---|---|
| `gateway` | 401 sin sesión, salud de cada servicio con sus verificaciones internas, protección CSRF, permisos de AUDITOR y rutas que el proxy no publica |
| `auth-service` | Login, renovación y cierre de sesión, administración de usuarios y el segundo factor completo (la colección calcula el código TOTP como la app autenticadora) |
| `documents-service` | Interpretar, validar y generar X12; registro en el repositorio, reenvío con el mismo Message-ID, detalle, contenido, tablero y consistencia; permisos de AUDITOR |
| `as2-adapter` | Envío AS2 de prueba a OpenAS2 con MDN firmado (necesita el perfil `demo`), 403 con AUDITOR y 401 sin sesión |
| `partners-service` | Socios, bitácora, certificados con doble compuerta y catálogo de tipos de documento ("Carpetas" necesita además la carpeta compartida del ERP) |
| `alerts-service` | Configuración SMTP sin devolver la contraseña, correo de prueba que llega a Mailpit, 502 con la causa si el servidor no responde y la bitácora de esos cambios; reglas de alerta: consulta que modifica datos rechazada, regla de datos cuyo aviso llega a Mailpit, reconocimiento que evita repetirlo, silencio, regla de API alimentada por el gateway y vigilancia de certificados que no se elimina (necesita el perfil `demo`; deja guardada la configuración de Mailpit y elimina las reglas que crea) |

Los usuarios, socios y documentos que crean llevan nombres aleatorios y se desactivan o se borran al
final de cada colección; ninguna escribe credenciales en el repositorio.
