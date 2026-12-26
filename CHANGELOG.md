# Novedades de la plataforma AS2/EDI

Qué cambia en cada versión y para qué sirve. Escrito para quien administra o usa la plataforma.

---

## Sin publicar

## 1.1.0 — 2026-12-26

### Novedades
- Reintentos automáticos del envío AS2 (AS2-168). Los campos Reintentos y Espera entre reintentos de la ficha del
  socio ahora se aplican. Se reintenta cuando el socio no responde o devuelve un error temporal (HTTP 408, 429 o
  5xx), siempre con el mismo mensaje para que el socio pueda descartar un duplicado. Un certificado no válido o un
  acuse con error no se reintentan. El envío desde la consola termina en 90 segundos como máximo y el automático
  en 120, salvo que el primer intento tarde más por los tiempos configurados en el socio. Cada intento fallido
  queda en la bitácora.
- Identidad AS2 de la plataforma (AS2-167). `deploy/docker/init-as2-identity.sh` genera en el servidor la
  clave y el certificado AS2 (RSA 2048, SHA-256, autofirmado) y deja el `.env` listo, sin que la clave ni su
  contraseña salgan de la máquina. El Perfil del servidor muestra la huella SHA-256 y descarga el certificado
  público en `.cer` (DER), `.crt` o `.pem`, según lo que pida el servidor del socio.
- Medición de la disponibilidad (AS2-169). Un workflow programado comprueba cada 5 minutos, desde fuera de
  Azure, la redirección a HTTPS, la consola y la API, y guarda los resultados para calcular el porcentaje.
  `KEEP_ON_UNTIL` mantiene el servidor encendido hasta la fecha indicada y después el apagado diario vuelve solo.

### Seguridad
- Spring Boot 4.1.3 en todos los servicios (AS2-170), que corrige la vulnerabilidad crítica CVE-2026-59414. El
  defecto afecta a los filtros `EndpointRequest` y `PathRequest`, que la plataforma no usa.

### Al actualizar
- Los socios que ya tenían un número de reintentos guardado empezarán a usarlo. Revise ese valor en su ficha.

## 1.0.1 — 2026-12-22

### Correcciones
- El despliegue en Azure aplica la versión. El script viajaba al servidor por la entrada estándar y el
  paso que actualiza los usuarios de la base la leía también, así que el resto del script no se ejecutaba
  y el workflow terminaba en verde con la versión anterior en marcha. Ahora el script se copia a un
  archivo antes de ejecutarse, rechaza ejecutarse por la entrada estándar y el workflow falla si no
  recibe la confirmación final de la versión desplegada.

### Al actualizar
- La identidad federada de Azure debe aceptar el sujeto que GitHub envía ahora, con los identificadores
  numéricos del propietario y del repositorio (ver `deploy/azure/README.md`).

## 1.0.0 — 2026-12-21

### Novedades
- Alertas y avisos por correo (HU-21). Tres tipos de regla: llamadas a la API que responden con ciertos
  códigos o tardan más de lo indicado (el gateway informa cada llamada; las iguales en la misma hora se
  agrupan), consultas SELECT de solo lectura sobre la base de documentos con su horario, y la vigilancia
  diaria de certificados de los socios y del TLS propio con umbrales de días (30, 15 y 7 por defecto; el
  último, urgente). Cada regla tiene destinatarios, severidad y estado activa, pausada o silenciada por
  unas horas. Los avisos se envían por correo con el servidor configurado, registran cada intento, se
  reintentan si fallan y, al reconocerlos con una nota, dejan de repetirse. Solo el administrador cambia
  las reglas; todos los roles consultan y reconocen avisos. Variables nuevas `ALERTS_INGEST_TOKEN` y
  `ALERTS_READER_DB_PASSWORD`, que `init-env.sh` añade a un `.env` existente.
- Consola más clara (HU-25). Inicio abre con "Requiere atención": los documentos con error, cada uno
  enlazado a su detalle, y los certificados por caducar; las cifras se comparan con el periodo anterior.
  Un documento con error dice la causa registrada y qué hacer. La ficha del socio guarda todas sus pestañas
  con un solo botón, marca las que tienen cambios y configura el MDN en un solo lugar; las acciones de
  baja y borrado quedan en "Más acciones".
- Carga, menú y movimiento (HU-25). Esqueletos mientras cargan las tablas, estados vacíos con el siguiente
  paso, barra lateral que se pliega a iconos (y se recuerda), menú desde un botón en pantallas angostas,
  el mismo selector de idioma en toda la consola y animaciones breves que se apagan con "reducir
  movimiento" del sistema.
- Indicador de estado único en la consola (HU-25). Documentos, bitácora, socios, carpetas, certificados,
  usuarios y estado del sistema muestran el estado con una forma, un color y un texto; el código técnico
  aparece al pasar el cursor. Los documentos usan la misma clasificación que el tablero de Inicio.
- Modo oscuro de la consola (HU-25). Un botón en la cabecera alterna entre modo claro y oscuro; la
  consola recuerda la elección en el navegador y, la primera vez, sigue la preferencia del sistema.
- En Windows, `start.bat` levanta la plataforma completa en Docker (con OpenAS2 como socio de prueba) y
  abre `https://localhost`; `stop.bat` la detiene sin borrar datos. El modo desarrollo pasa a
  `scripts\win\dev-start.bat`, `dev-stop.bat` y `dev-build.bat`, y se quitan los siete lanzadores por
  servicio que ya no se usaban (AS2-166).
- Despliegue en una máquina virtual de Azure (HU-22). `deploy/azure` crea la infraestructura, prepara el
  servidor, obtiene y renueva un certificado de Let's Encrypt y apaga la máquina cada noche. `smoke-test.sh` también comprueba un
  servidor con nombre público (`SMOKE_HOST`).
- Instalación en un comando (HU-22). `./install.sh` (o `install.ps1` en Windows) prepara el `.env`, construye,
  arranca con todos los servicios sanos y corre la prueba de humo, que ahora también comprueba el tablero y,
  con el perfil demo, un envío AS2 a OpenAS2 con su MDN firmado y procesado. `deploy/docker/.env.example`
  documenta las variables sin secretos.
- Entrega continua a Azure (HU-22). Cada versión que llega a `main` queda lista para desplegar y espera
  la aprobación del administrador en GitHub; al aprobarla se enciende la máquina si estaba apagada, se
  respalda la base, se despliega con reversión automática y se comprueba la plataforma desde internet.

- Consola de demostración sin backend (HU-23). `npm run build:demo` genera la consola con datos ficticios
  que se responden en el navegador, sin peticiones de red, para presentar la plataforma sin servidor.

### Seguridad
- Claves obligatorias en el stack (HU-23). auth-service, partners-service y alerts-service no arrancan sin
  sus claves de cifrado, sin el par RSA de los JWT o con la contraseña de ejemplo del administrador; en
  desarrollo siguen usando claves temporales. `ALERTS_INGEST_TOKEN` y `ALERTS_READER_DB_PASSWORD` dejan de
  tener valor por defecto. El servidor de Azure apaga el envío de prueba a OpenAS2 y cada despliegue lleva
  el clon del servidor al commit de las imágenes y completa el `.env` con las claves nuevas.

### Correcciones
- `init-env.sh` ya no muestra la contraseña del administrador cuando no corre en una terminal, para que no
  quede en los logs del pipeline; sigue disponible en `ADMIN_PASSWORD` del `.env`.
- En el modo desarrollo de Windows, Estado del sistema e Inicio decían "No se pudo conectar con el
  servidor" aunque los servicios respondían: el gateway no daba permiso CORS a la consola en sus propios
  endpoints. Además, `dev-start.bat` compila antes de arrancar si algún servicio quedó con una versión
  vieja (AS2-166).
- Cuando una consulta falla, Inicio y Documentos dicen "No se pudo consultar" con un botón para
  reintentar, en lugar de mostrar ceros o "no hay datos" (HU-25).
- La bitácora traduce los 12 eventos de fallo y de acuses que antes aparecían con su código interno, como
  `DOCUMENT_SEND_FAILED` o `MDN_TIMEOUT`; una prueba avisa si un servicio publica un evento sin traducción.
- El reporte de Inicio nombra cada tipo de documento ("850 · Orden de compra") y los certificados por
  caducar muestran su uso traducido. El detalle de un documento muestra su estado junto al título.
- La columna "Carpeta del socio" solo destaca la copia pendiente; el aviso del perfil demo de Mailpit
  solo aparece con la consola abierta en el propio equipo.
- Contraste legible en toda la consola (HU-25). Los textos secundarios, las etiquetas de estado y los
  textos guía de los filtros cumplen el contraste mínimo de WCAG 2.2 AA en los dos modos.
- Los filtros de Documentos y de la Bitácora muestran siempre su nombre ("Estado: Recibido"), también
  después de elegir un valor.
- En los gráficos de Inicio, "Repetidos" usa un gris neutro en lugar del ámbar, que se confundía con el
  rojo de "Con error" para personas con daltonismo.

### Al actualizar
- alerts-service aplica la migración V2 (reglas, suscripciones y avisos).
- Variables nuevas `ALERTS_INGEST_TOKEN` y `ALERTS_READER_DB_PASSWORD`: `init-env.sh` las añade a un `.env`
  existente, y `start.sh` y el despliegue en Azure lo ejecutan. `db/ensure-roles.sh` crea el usuario de solo
  lectura `alerts_reader` en una base ya creada.
- El stack exige sus claves (`APP_REQUIRE_SECRETS=true`): un `.env` hecho a mano con la contraseña de ejemplo
  del administrador ya no arranca.

## 0.9.0 — 2026-12-06

### Novedades
- Diagnóstico de conexión por socio (HU-17). Desde la pestaña Prueba se comprueba si el servidor del
  socio responde, qué certificado TLS presenta y si acepta un 997 de prueba con su MDN. El perfil del
  servidor deja descargar los certificados públicos de la plataforma para enviárselos al socio.
- Gestión y trazabilidad de MDN (HU-18). El detalle del documento muestra el acuse recibido y el
  emitido, con su resultado, firma y MIC, y permite descargarlos. Se registra el acuse asíncrono, se
  marca el MIC distinto y se avisa a los 5, 10 y 15 minutos si un acuse no llega; a los 20 queda vencido.
- Envío automático desde carpetas (HU-19). Basta dejar un archivo X12 en `Outgoing` del socio: con MDN
  procesado pasa a `Archive` y, si falla o no es X12, va a `Error` con un archivo de diagnóstico. La
  consola permite ver las carpetas, descargar y subir archivos para enviar.
- Tablero operativo y reportes (HU-20). Inicio con los últimos 30 días, certificados próximos a vencer,
  aviso de datos parciales si un servicio no responde y reporte CSV por rango y socio. La cabecera
  muestra la salud del flujo AS2.

### Correcciones
- La ficha de un socio sin configuración de salida, entrada o MDN ya no muestra un aviso de error:
  indica qué falta completar y en qué pestaña (AS2-142).
- Arranque local en Windows 11 (AS2-143). `start.bat` comprueba Docker, espera a PostgreSQL, prepara la
  identidad AS2 de desarrollo en `.local-data` y `stop.bat` detiene los procesos que registró.

### Al actualizar
- documents-service aplica al arrancar las migraciones V3 (seguimiento de MDN), V4 (esquemas 856 y 810)
  y V5 (copias a cargo del envío automático).
- Variables nuevas del as2-adapter, todas con valor por defecto: `AS2_MDN_CALLBACK_URL` y
  `AS2_FILEWATCHER_ENABLED`, `AS2_FILEWATCHER_PARTNERS`, `AS2_FILEWATCHER_POLL_MS`,
  `AS2_FILEWATCHER_STABLE_MS` y `AS2_FILEWATCHER_MAX_BYTES`.

## 0.8.0 — 2026-11-21

### Novedades
- Envío AS2 a socios configurados (HU-15). El operador puede elegir el socio desde un documento o el
  generador X12. El motor firma el mensaje, lo cifra para los certificados activos del socio y valida
  el MDN síncrono. El repositorio guarda el resultado y el acuse, y la consola muestra el motivo si
  el socio rechaza el envío.
- Recepción AS2 de socios registrados (HU-16). El motor verifica la firma, registra el documento en
  el repositorio y deja una copia en la carpeta de entrada del socio. Devuelve un MDN firmado en la
  conexión o en la URL de acuse del acuerdo. Si llega un 850 válido, envía el acuse funcional 997.

### Mantenimiento

- Se atendieron los avisos de mantenibilidad de SonarQube en los flujos de envío y recepción AS2
  (AS2-121), conservando el comportamiento de los intercambios y sus acuses.

## 0.7.0 — 2026-11-17

### Novedades
- Catálogo de tipos de documento EDI por socio (HU-13). En Documentos EDI → Catálogo de tipos se
  mantienen los tipos que maneja la empresa (estándar, código y versión, sin repetir) y la respuesta que
  se espera de cada uno (el 850 se responde con 855, 856 y 810). En la ficha de cada socio, la pestaña
  Documentos EDI indica cuáles intercambia, en qué dirección y con qué datos adicionales del acuerdo. Un
  tipo que usa algún socio no se puede borrar: el aviso nombra a esos socios. Viene cargado con los
  X12 4010 850, 855, 856, 810, 997 y 889; los cambios quedan en la bitácora.
- Configuración del servidor de correo (AS2-106, adelanto de HU-21). En Alertas → Configuración de
  correo, el administrador guarda el servidor SMTP (servidor, puerto, STARTTLS, SSL o sin cifrado,
  usuario y remitente) y envía un correo de prueba. Si el servidor no lo acepta, la consola dice por
  qué (por ejemplo, conexión rechazada o usuario y contraseña rechazados). La contraseña se guarda
  cifrada con AES-256-GCM (prefijo `gcm:`, clave `ALERTS_SECRET_KEY`, que `init-env.sh` agrega a un
  `.env` existente) y nunca se devuelve. Guardar y cada correo de prueba quedan en la bitácora.
  `alerts-service` pasa a formar parte del stack Docker y de Estado del sistema. El perfil `demo`
  incluye Mailpit, un servidor de correo de prueba con bandeja en `http://localhost:8025`. Las reglas
  de alerta y los avisos de certificados por caducar llegan con HU-21.

### Correcciones
- Con un servicio detenido, el aviso "El servicio … no responde" (503) llega en pocos segundos y no en
  unos 14 (AS2-102). El gateway acota la resolución DNS hacia los servicios: 2 s por consulta y dos
  consultas como máximo (`GATEWAY_DNS_TIMEOUT_MS`).
- `stop.sh` detiene también OpenAS2 y Mailpit del perfil `demo`, aunque `COMPOSE_PROFILES` no esté
  puesto (AS2-103).
- Envío AS2: si el socio no responde, el motivo dice la causa ("conexión rechazada", "tiempo de
  conexión agotado") en lugar de terminar en ": null", y el mensaje lleva la cabecera `Date` que pide
  RFC 4130, que OpenAS2 cita en el texto de su MDN (AS2-104).
- La búsqueda de la Bitácora y del Repositorio encuentra por parte del texto (AS2-105). Antes los
  filtros de texto exigían el valor completo: "beta" no encontraba `BETA-DEMO` y la tabla quedaba vacía.
  Ahora Socio, Usuario, Message-ID y número ISA encuentran lo que contiene lo escrito, sin distinguir
  mayúsculas, y la tabla se actualiza mientras se escribe, sin pulsar Buscar. El filtro de socio de
  Inicio se elige de una lista y sigue comparando el nombre completo.

## 0.6.0 — 2026-11-12

### Novedades
- La primera línea de cada commit lleva la clave de la tarea de Jira (`tipo(ámbito): AS2-NN resumen`)
  y el cuerpo termina con su historia (`Refs: HU-XX (AS2-NN)`), de modo que cada cambio se identifica
  también en el historial resumido y en la lista de commits de GitHub; el equipo del desarrollador y la
  verificación de cada pull request rechazan los que no cumplen el formato (AS2-92).
- Prueba de concepto del motor AS2 (AS2-94). El as2-adapter arma un mensaje AS2 1.2: firma el documento
  con SHA-256, lo cifra con AES-256 para el socio y pide un MDN firmado síncrono. Al recibir el MDN,
  verifica su firma y comprueba que el MIC coincide con el enviado. En `deploy/interop` hay un entorno
  con OpenAS2, un servidor AS2 de código abierto, que hace de socio, con certificados de prueba
  generados al arrancar. Sirve para comprobar la interoperabilidad antes de HU-15; la consola lo
  usa desde AS2-100.
- Inicio muestra el tablero de la operación (AS2-99). Muestra las cifras del rango elegido (por defecto
  los últimos 7 días): documentos, correctos, con error y tasa de éxito. Incluye un gráfico de tráfico
  por día, el reparto de resultados, el tráfico por socio y el estado de cada servicio con su latencia.
  Se filtra por fechas, dirección y socio. Lo sirven `GET /api/documents/dashboard` y
  `GET /api/system/status` (el gateway consulta la salud de cada servicio).
- Pantalla "Estado del sistema" en Auditoría, para todos los roles (AS2-99). Muestra cada
  microservicio con su estado, su latencia y sus verificaciones internas (base de datos, espacio en
  disco, proceso activo…), y se revisa sola cada 30 segundos. Incluye el flujo de documentos: los de
  hoy por dirección y con error, el último entrante y el último saliente, y los 10 más recientes. Los
  servicios publican el estado de esas verificaciones sin sus detalles (`show-components: always`).
- Envío AS2 de prueba desde la consola (AS2-100). Está en el generador X12 y en el detalle de cada
  documento, para ADMIN y OPERATOR. Manda el documento al socio de prueba firmado y cifrado, y muestra
  el MDN: disposición, validez de la firma, coincidencia del MIC, Message-ID y tiempo de ida y vuelta.
  Si el motor AS2 o el socio no responden, lo indica con el motivo. El envío se publica en
  `POST /api/as2/test-send` por el gateway (sesión con ADMIN u OPERATOR). El as2-adapter entra al
  stack de `deploy/docker` con certificados de prueba; con `COMPOSE_PROFILES=demo` arranca además
  OpenAS2 como socio y el envío funciona de punta a punta. Sin el perfil, el envío responde 502.
- Si un servicio está detenido o caído, el gateway responde 503 con su nombre ("El servicio
  as2-adapter no responde") en lugar de un 500 genérico, y la consola lo muestra así.
- Colecciones de Postman de documents-service (X12, repositorio, tablero y consistencia) y del gateway
  (401 sin sesión, salud, CSRF, permisos por rol y rutas no publicadas). La de auth-service pasa a ir
  por el gateway y prueba el segundo factor completo calculando el código TOTP (AS2-101). Ninguna
  escribe credenciales: los usuarios y socios de prueba son aleatorios y se desactivan o borran al
  final. El workflow `Docker` las corre todas con Newman contra el stack con el perfil `demo`.

### Correcciones
- Avisos de SonarQube acumulados en la 0.5.0: complejidad del retiro de certificados, palabra clave
  CSS obsoleta, ternarios anidados y encadenamiento opcional, con pruebas de las fechas por defecto
  (AS2-90).
- Las pruebas pasan también en Windows: rutas esperadas normalizadas y, sin el Modo de desarrollador,
  se omiten las que crean enlaces simbólicos. La prueba de humo busca un respaldo de las últimas 24 h
  en vez de la carpeta del día, que puede no existir pasada la medianoche UTC (AS2-91).
- Perfil `demo` en Linux: OpenAS2 no podía escribir en `salida/openas2` (Docker crea la carpeta
  como root y OpenAS2 corre con el uid 1000), así que respondía el MDN con `processed/Error` y la
  plataforma marcaba el envío como no entregado. `prepare-storage.sh` le da la carpeta a OpenAS2. En
  Windows y macOS (Docker Desktop) no pasaba. Lo detectó la colección de Postman del as2-adapter al
  correr en el CI (AS2-101).
- `build.bat` y `start.bat` buscan un Java 25 o superior en vez de usar el primero que encuentran: con
  Java 17 en el PATH, los servicios se detenían con `UnsupportedClassVersionError` (AS2-96).
- La base de datos de `start.bat` es un proyecto de Docker propio (`as2-platform-dev`). Compartía
  nombre de proyecto y volumen con la plataforma de `deploy/docker`: tomaba su base, con otras claves,
  y la dejaba sin base de datos (AS2-97).
- `start.bat` abre también la consola web cuando el gateway ya responde, con el navegador en
  `http://localhost:5173`, y `stop.bat` la detiene junto con los servicios (AS2-98).
- "Abrir en el visor", desde el generador o desde el detalle de un documento, interpreta el documento
  recibido; antes seguía mostrando el resultado del documento interpretado anteriormente. Si se cambia
  el texto del visor, el resultado anterior se oculta hasta volver a pulsar "Interpretar". Desde el
  detalle, el panel se cierra para dejar a la vista el visor (AS2-93).
- La paginación, los calendarios y los diálogos de confirmación salen en el idioma de la consola; en el
  navegador quedaban en inglés (AS2-93).
- Un administrador ya no puede desactivar su propia cuenta: el servidor lo rechaza y la consola no
  ofrece la acción en su fila (AS2-93).
- En la bitácora, el detalle, el tipo de evento, el socio y el usuario largos se parten en varias
  líneas en vez de ensanchar la tabla más allá de la pantalla (AS2-93).
- Las fechas tienen el mismo formato en la lista y en el detalle del repositorio y en la bitácora,
  tanto con el idioma detectado del navegador como con el elegido en el selector (AS2-93).
- Quien abre por la URL una pantalla que su rol no permite vuelve al inicio con un aviso que lo explica
  (AS2-93).

## 0.5.0 — 2026-11-01

### Novedades
- Certificados X.509 de cada socio con doble compuerta: desde la pestaña Certificados se carga el
  certificado (PEM o DER) de cifrado, firma o TLS y se ven su huella y su vigencia, con aviso de
  vencimiento. Al cargar el reemplazo, el nuevo queda como preferente y el anterior sigue activo como
  respaldo, de modo que el intercambio no se corta si el socio cambia su clave antes o después de lo
  anunciado. Cada día se retiran los caducados que ya tienen reemplazo; el único activo nunca se retira.
  Se rechazan los certificados caducados, los de una autoridad de certificación para cifrar y cualquier
  archivo con una clave privada. Solo un administrador elimina certificados, y cada operación queda en
  la bitácora (HU-11).
- Documentos X12 en la consola (Documentos EDI): el visor interpreta un documento tal como llega del
  socio (separadores, tipo, versión, emisor y receptor con sus calificadores, números de control) y lo
  valida contra el esquema de su tipo, indicando qué segmentos faltan o qué sobres no cierran; el
  generador crea órdenes de compra 850, acuses 997 (con emisor y receptor invertidos) y anuncios de
  promoción 889 con el ISA de ancho fijo y los conteos calculados. Un auditor puede usar el visor; solo
  administradores y operadores generan (HU-12).
- Repositorio de documentos (Documentos EDI → Repositorio): cada documento enviado o recibido queda
  registrado en la base de datos y guardado como archivo, ordenado por dirección, resultado, fecha,
  tipo y socio, con un nombre que incluye sus números de control. Una copia va a la carpeta del socio
  (Incoming los recibidos, Archive los enviados, Error los no válidos) para el ERP; si esa carpeta no
  está disponible, el documento no se pierde y la copia se reintenta cada hora. Si el socio reenvía un
  documento con el mismo Message-ID no se crea otro registro. La consola busca por socio, dirección,
  tipo, estado, fechas, Message-ID o control ISA, muestra el contenido segmento a segmento y dónde está
  guardado, y permite registrar documentos o guardar los generados; solo un administrador los elimina.
  Un control de consistencia avisa de archivos borrados a mano o sin registro (HU-14).
- Consola rediseñada con un sistema de diseño propio, documentado en Figma: barra lateral oscura con el
  menú por rol, cabecera con la sección y el título de la pantalla, colores de estado consistentes,
  tipografía Inter incluida en la consola (sin depender de internet) y pantallas de inicio de sesión,
  segundo factor, socios, certificados, bitácora y usuarios con la misma estructura (HU-24).
- Cada cambio del código queda vinculado con su historia: un commit sin la clave de su historia o
  tarea (`HU-XX` o `AS2-NN`) se rechaza en el equipo del desarrollador y en la verificación de cada
  pull request (AS2-75).

### Correcciones
- La bitácora muestra con su nombre los eventos de certificados (cargado, preferente, desactivado,
  retirado y los demás) en lugar del código interno (HU-11), y los del repositorio de documentos
  (creado, repetido, eliminado, copia pendiente y copia restaurada) (HU-14).
- Dependencias de desarrollo de la consola actualizadas por alertas de seguridad (vite, vitest,
  undici y zod); no forman parte de la consola publicada (AS2-76).
- La plataforma vuelve a levantarse en Windows con `start.sh`: la preparación de secretos terminaba
  sin mensaje en Git Bash, y la comprobación automática fallaba en el enlace con la carpeta
  compartida y en el respaldo. Si falta el archivo de secretos pero quedan datos de una instalación
  anterior, el arranque se detiene y explica cómo seguir, en lugar de dejar los servicios sin poder
  conectarse a la base (HU-07).
- El inicio de sesión en la consola desplegada con Docker en el puerto 443 respondía "Invalid CORS
  request": el navegador omite ese puerto al indicar el origen y solo se admitía con él. Ahora se
  admiten ambas formas, y la comprobación automática envía el origen como lo hace el navegador
  (HU-07).

---

## 0.4.0 — 2026-10-25

### Novedades
- Registro de socios comerciales desde la consola: en un solo paso se da de alta el socio con su
  identificador AS2, la dirección de su servidor, los algoritmos de firma y cifrado, cómo recibe los
  acuses (MDN) y sus configuraciones de salida, entrada y MDN, sin tocar archivos ni reiniciar
  servicios. Si algo falla, no queda nada a medias. La consola sugiere los algoritmos recomendados
  (SHA-256 y AES-256) y ofrece los antiguos solo por compatibilidad. Un identificador repetido o que
  no sirve como nombre de carpeta se rechaza con un mensaje claro; dar de baja un socio libera su
  identificador, y solo un administrador puede borrarlo definitivamente. El Auditor consulta sin
  modificar, y cada cambio queda con el usuario que lo hizo (HU-08).
- Carpetas por socio e integración con la carpeta compartida del ERP: al registrar un socio se crea
  su árbol estándar de carpetas (y no queda nada si el alta falla). Desde la consola se verifica la
  carpeta de red del ERP antes de enlazarla —el botón "Enlazar" solo se habilita si todo está bien— y
  al enlazar, los archivos que hubiera se trasladan sin perder ninguno. Pasar un socio a producción
  (el ERP empieza a recibir sus documentos) es un paso que autoriza un administrador escribiendo el
  identificador del socio, y se puede revertir. Si el recurso compartido se desconecta, el socio se
  muestra en error con la explicación y la plataforma sigue funcionando (HU-09).
- Bitácora de auditoría consultable desde la consola: cada alta, cambio, baja o borrado de un socio
  y de su configuración queda registrado con quién lo hizo, cuándo y qué datos cambiaron (antes y
  después, sin mostrar nunca claves). Se filtra por socio, tipo de evento, estado, usuario, Message-ID
  y fechas, y se exporta a CSV. Buscar un Message-ID muestra la historia de ese intercambio en orden.
  Los registros no se pueden modificar ni borrar, y se conservan aunque el socio se elimine. El motor
  AS2 registra sus eventos sin detener nunca un envío si la bitácora no responde (HU-10).

### Correcciones
- El comentario de SonarQube Cloud en la historia de Jira muestra ahora las métricas del código
  nuevo de cada pull request (cobertura, incidencias, hotspots y duplicación), que antes salían
  vacías, y el número de pruebas de los servicios en el análisis de `main` (AS2-32).

## 0.3.0 — 2026-10-17

### Novedades
- Calidad y cobertura verificadas en SonarQube Cloud en cada pull request y en `develop`/`main`:
  el análisis incluye los seis servicios (cobertura JaCoCo) y la consola web (cobertura Vitest) y
  espera el Quality Gate. El resultado se publica como comentario en la historia de Jira
  referenciada, con enlace al análisis (AS2-32).
- Un único punto de entrada protege toda la plataforma: sin una sesión válida no se puede consultar
  ni modificar nada, salvo iniciar sesión y la recepción AS2 de los socios. El rol Auditor solo
  puede consultar. Cada petición queda registrada (método, ruta, resultado, tiempo e identificador
  de traza) sin guardar tokens ni contenido de los mensajes (HU-05).
- Consola web en español e inglés: inicio de sesión (con segundo factor si está activo), menú por
  categorías que muestra solo lo que permite cada rol y administración de usuarios. Un minuto antes
  de cerrarse por inactividad la sesión avisa con una cuenta regresiva y la opción "Seguir
  conectado"; trabajar en una pestaña mantiene viva la sesión en las demás y la sesión se renueva
  sola sin interrumpir lo que se está haciendo (HU-06).
- La plataforma se instala y ejecuta en contenedores Docker: un único punto de entrada por HTTPS
  (HTTP redirige), la consola y el API en el mismo sitio, servicios internos sin puertos
  expuestos, reinicio automático si un servicio falla y respaldo diario de las bases que se puede
  restaurar. Se prueba primero en local y se lleva igual al servidor (HU-07).

## 0.2.0 — 2026-10-04

### Plataforma
- Base tecnológica en Java 25 (LTS) y Spring Boot 4.1: versiones con soporte vigente para toda la vida
  del proyecto. Para compilar basta tener un JDK 25 instalado, aunque no sea el predeterminado del equipo.

### Sprint 1 — Identidad y acceso (HU-02, HU-03, HU-04)
- Inicio de sesión con usuario y contraseña. La sesión viaja en cookies que el navegador no deja leer
  a JavaScript y se renueva sola mientras se trabaja.
- La sesión se cierra tras 15 minutos sin actividad y, en cualquier caso, 60 minutos después del
  inicio. Al cerrarse, la consola puede explicar el motivo.
- Segundo factor opcional con una app autenticadora (Google o Microsoft Authenticator): con él
  activo, la contraseña sola no basta para entrar.
- Administración de usuarios con tres roles (Administrador, Operador, Auditor). Desactivar a alguien
  o cambiarle los roles le corta la sesión.

## 0.1.2 — 2026-09-27

### Cambios
- Actualizaciones automáticas de dependencias (Dependabot) en pausa: las versiones se actualizan de
  forma planificada, en una rama propia y con todas las pruebas. Las alertas de vulnerabilidades
  siguen activas.

## 0.1.1 — 2026-09-27

### Arreglos
- Documentación y entorno local con nombres neutros: la descripción del proyecto se centra en el
  producto y el `docker-compose` usa un nombre de proyecto fijo (`as2-platform`) con contenedores
  `as2platform-db` y `as2platform-pgadmin`. Para aplicarlo en un entorno ya levantado:
  `docker compose -p <nombre-anterior> down` y luego `docker compose up -d db`.

## 0.1.0 — 2026-09-27

### Sprint 0 — Fundaciones (HU-01)
- Repositorio único con los seis servicios (gateway, autenticación, socios, documentos, alertas y
  motor AS2) y la consola web; cada uno arranca y responde a la comprobación de salud.
- Base de datos local con una base por servicio, lista con un solo comando.
- Integración continua: cada cambio se compila, se prueba y se revisa en busca de secretos y
  dependencias vulnerables antes de integrarse.
