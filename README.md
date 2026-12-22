# Plataforma AS2/EDI

[![Quality Gate](https://sonarcloud.io/api/project_badges/measure?project=RichardDebugFile_TESIS-as2-platform&metric=alert_status)](https://sonarcloud.io/summary/overall?id=RichardDebugFile_TESIS-as2-platform)
[![Cobertura](https://sonarcloud.io/api/project_badges/measure?project=RichardDebugFile_TESIS-as2-platform&metric=coverage)](https://sonarcloud.io/component_measures?id=RichardDebugFile_TESIS-as2-platform&metric=coverage)

Plataforma de mensajería B2B para intercambiar documentos EDI **ANSI X12** (órdenes de compra 850,
acuses 997, avisos de despacho 856, facturas 810…) con socios comerciales mediante el protocolo
**AS2** (RFC 4130): mensajes firmados y cifrados con S/MIME y acuse de recibo firmado (MDN).

Arquitectura de microservicios Spring Boot con una consola web React.

**Versión 1.0.1.** Además del intercambio AS2 con MDN, el diagnóstico por socio, el envío automático
desde carpetas y el tablero (0.9.0), la plataforma avisa por correo según reglas sobre la API, los datos y
la caducidad de certificados, se instala con un comando, se despliega en Azure con aprobación y tiene una
consola más clara, con modo oscuro y una versión de demostración sin backend.

## Módulos

| Carpeta | Responsabilidad | Puerto |
|---|---|---|
| `gateway/` | Punto único de entrada: enrutamiento, seguridad en el borde ([rutas y configuración](gateway/README.md)) | 8765 |
| `auth-service/` | Usuarios, roles, JWT, sesiones y MFA ([API y configuración](auth-service/README.md)) | 8083 |
| `partners-service/` | Socios comerciales, configuración AS2, certificados, carpetas, catálogo de tipos de documento EDI y auditoría | 8081 |
| `documents-service/` | Documentos X12 (interpretación, validación y generación) y repositorio de documentos y MDN | 8084 |
| `alerts-service/` | Servidor de correo (SMTP) y correo de prueba; reglas de alerta y notificaciones con HU-21 | 8082 |
| `as2-adapter/` | Envío y recepción AS2 con firma, cifrado, MDN y acuse funcional X12 997 | 8085 |
| `frontend/` | Consola web (React + TypeScript + Vite) | 5173 (dev) |
| `db/init/` | Creación de las bases de datos (una por servicio) | — |

## Tecnología

Java 25 · Spring Boot 4.1 · Spring Cloud Gateway · PostgreSQL 16 + Flyway · React 19 · TypeScript ·
Vite · Vitest · GitHub Actions (CI, gitleaks, Trivy, CodeQL) · SonarQube Cloud.

## Puesta en marcha (desarrollo)

Requisitos: JDK 25, Maven 3.9, Node 22, Docker. Maven selecciona el JDK 25 instalado aunque
`JAVA_HOME` apunte a otra versión (*toolchains*); los scripts `.bat` buscan un Java 25 (ver abajo).

```bash
git config core.hooksPath .githooks   # hooks de calidad (una vez por clon)
docker compose up -d db               # PostgreSQL con las bases auth, partners, documents, alerts
mvn -B verify                         # compila, prueba y genera cobertura (target/site/jacoco)
cd frontend && npm ci && npm run lint && npm test && npm run build
```

Instalación completa en un comando, solo con Docker: `./install.sh` (en Windows, `install.ps1`), que arranca la
plataforma y corre la prueba de humo.

Entorno completo en Docker (servicios, consola y proxy TLS): `deploy/docker/start.sh` (también en Git Bash)
y `deploy/docker/smoke-test.sh` para verificarlo; `deploy/docker/stop.sh` lo detiene. Con
`COMPOSE_PROFILES=demo` arranca además OpenAS2 como socio de prueba para el envío y la recepción AS2 y Mailpit como
servidor de correo de prueba (bandeja en `http://localhost:8025`); las colecciones
de Postman de cada servicio se corren con Newman (ver `deploy/docker/README.md`).

### Windows 11

**Plataforma completa** (la de la demostración): con Docker Desktop y Git for Windows instalados,
ejecuta `start.bat` en la raíz. Llama a `deploy/docker/start.sh` desde Git Bash con el perfil demo
(OpenAS2 y Mailpit), espera a que todo esté sano y abre `https://localhost`; usuario `admin` y la
contraseña `ADMIN_PASSWORD` de `deploy/docker/.env`. `stop.bat` la detiene conservando los datos.

**Modo desarrollo** (servicios como JAR y consola en Vite, sin Docker salvo la base):

1. Inicia Docker Desktop y verifica que el JDK 25, Maven y Node.js 22 estén disponibles.
2. Ejecuta `scripts\win\dev-start.bat`. Compila si falta un JAR o el código es más nuevo
   (`scripts\win\dev-build.bat` fuerza la compilación), comprueba Docker, espera a PostgreSQL y
   verifica los seis servicios antes de abrir la consola en `http://localhost:5173` (usuario inicial
   `admin` / `admin123`). Si falla un servicio, consulta su registro y su `.error.log` en `.local-data/logs/`.
3. Ejecuta `scripts\win\dev-stop.bat` desde el mismo checkout. Detiene los procesos registrados y la
   base local. Los datos de PostgreSQL se conservan en el volumen de desarrollo.

Las carpetas `.local-data/partners/`, `.local-data/erp/` y `.local-data/documents/` son de este
checkout. La primera ejecución genera una identidad AS2 de desarrollo y conserva en `.local-data/`
las claves locales entre reinicios. Usa el certificado público de esa identidad al configurar un
socio de prueba y carga los certificados de firma y cifrado del socio.

El modo Windows usa HTTP local. Las URLs entre los servicios y el callback AS2 usan los puertos
locales por defecto. Para una base de pruebas aislada define `COMPOSE_PROJECT_NAME`,
`AS2_DEV_DB_NAME` y `DB_PORT` antes de ejecutar `dev-start.bat`.
Los scripts buscan un Java 25 o superior (`AS2_JAVA_HOME`, `JAVA_HOME`, carpetas de instalación
habituales y PATH) y se detienen con un aviso si no lo encuentran; si tienes varios JDK, indica el 25
con `set AS2_JAVA_HOME=C:\ruta\al\jdk-25`.
Salud de cada servicio: `http://localhost:<puerto>/actuator/health`.

## Calidad y trazabilidad

* **SonarQube Cloud** (`.github/workflows/sonar.yml`, `sonar-project.properties`): cada PR y cada push a
  `develop`/`main` construye y prueba todo, sube la cobertura (JaCoCo y Vitest) y espera el Quality Gate.
  Cobertura local del frontend: `cd frontend && npm run test:coverage`.
* **Jira** (proyecto `AS2`, HU-n = AS2-n): el mismo workflow comenta el resultado en la historia cuya clave
  (`AS2-XX`) o identificador (`HU-XX`) aparece en la rama, el título del PR o los commits.
  Con el app *GitHub for Jira*, las ramas, commits, PR y ejecuciones aparecen en cada historia.

## Contribuir

Flujo GitFlow, convenciones de commits, hooks y revisión de secretos: [CONTRIBUTING.md](CONTRIBUTING.md).
Las historias de usuario se siguen como *issues* (`HU-XX`) y cada PR enlaza la suya.
Cambios por versión: [CHANGELOG.md](CHANGELOG.md).
