# Consola web

Consola de operación de la plataforma: React 19 + TypeScript + Vite, Ant Design 5, Zustand
(un *store* por dominio), React Router 7 e i18next (español e inglés).

## Configuración en tiempo de ejecución

`public/config.js` define a qué servidor llama la consola; se edita en cada entorno sin recompilar:

```js
window.APP_CONFIG = {
  VITE_API_HOST: 'http://localhost:8765/api', // API de negocio (/api/...)
  VITE_API_AUTH: 'http://localhost:8765',     // /auth/* y /users/* (auth-service)
};
```

La cadena vacía significa "mismo origen" (consola y API detrás del mismo proxy, como en Docker).

## Sesión

* La sesión viaja en cookies `HttpOnly`: el token nunca pasa por JavaScript ni se guarda en el
  navegador. Las peticiones que modifican llevan la cabecera CSRF `X-XSRF-TOKEN`.
* **Renovación transparente**: ante un `401`, el cliente renueva la sesión una sola vez (aunque
  fallen varias peticiones a la vez) y reintenta sin que la pantalla lo note.
* **Inactividad**: los límites llegan del servidor en cada login y renovación. Con 15 min de
  inactividad, al minuto 14 aparece un aviso con cuenta regresiva y "Seguir conectado"; si no se
  responde, la sesión se cierra y el login explica el motivo. La duración máxima (60 min) avisa antes
  y no se puede extender.
* **Varias pestañas**: la actividad, los límites y el cierre se comparten por `localStorage`; una
  pestaña olvidada no cierra la sesión de la pestaña en uso, y un cierre se refleja en todas.
* La renovación en segundo plano solo ocurre si el usuario hizo algo desde la última: una sesión
  desatendida no se mantiene viva.

## Navegación

El menú (`src/routes/menu.ts`) se organiza por categorías (Operación, Socios, Documentos, Alertas,
Administración) y se filtra por rol: Administración solo la ve `ADMIN`, y sus rutas están además
protegidas por `RequireRole`. La seguridad real está en el servidor (gateway y auth-service).

## Socios comerciales

`/partners` (`src/pages/partners/`, store `partnersStore`): lista de socios activos o dados de baja
con búsqueda; alta en un paso (`POST /api/partners/complete`, crea también las configuraciones de
salida, entrada y MDN por defecto) y edición en un panel con pestañas Datos, Conexión, Seguridad AS2,
Salida, Entrada, MDN, Carpetas y Certificados (cada configuración se guarda por separado). La pestaña Carpetas
muestra el estado del árbol del socio, verifica y enlaza la carpeta compartida del ERP (el botón
"Enlazar" solo se habilita tras una verificación positiva) y activa o desactiva producción.
Todos los roles consultan; `ADMIN` y `OPERATOR` registran, editan, dan de baja y reactivan; solo `ADMIN` borra definitivamente,
escribiendo el identificador AS2 para confirmar; el enlace con el ERP y la producción también son
solo de `ADMIN`. La pestaña Certificados lista por uso (cifrado, firma, TLS) los certificados X.509
con su huella, su vigencia con semáforo y las etiquetas Preferente y Respaldo; permite cargar (PEM o
DER), marcar preferente, activar, desactivar (avisando si es el único activo) y descargar el PEM;
solo `ADMIN` elimina.

## Bitácora

`/audit` (`src/pages/audit/`, store `auditStore`): eventos con filtros por socio, tipo, estado,
usuario, Message-ID y fechas, detalle de los datos cambiados y exportación CSV. Todos los roles la
consultan; no tiene acciones de modificación.

## Idiomas

Textos por espacios de nombres en `src/i18n/locales/{es,en}/` (`common`, `auth`, `session`,
`admin`, `partners`, `documents`, `alerts`, `audit`). El idioma elegido se recuerda en el navegador. Una
prueba exige que español e inglés tengan exactamente las mismas claves.

## Comandos

```bash
npm ci
npm run dev            # http://localhost:5173
npm run lint
npm test               # Vitest + Testing Library
npm run test:coverage  # cobertura (frontend/coverage/lcov.info, la usa SonarQube)
npm run build
npm run build:demo     # consola de demostración sin backend en dist-demo/
```

## Consola de demostración

`npm run build:demo` compila la consola con datos ficticios (socios, documentos, bitácora, usuarios) que
se responden en el propio navegador: ninguna petición sale a la red y se entra con cualquier usuario y
contraseña. Sirve para presentar la plataforma sin backend ni datos reales; los cambios duran hasta
recargar. Se prueba con `npx vite preview --outDir dist-demo` y se publica como cualquier sitio estático
que devuelva `index.html` en las rutas de la consola. Es distinta del perfil `demo` de Docker, que usa
OpenAS2 y Mailpit reales. Los datos están en `src/demo/` (nombres inventados, `example.com` y
`192.0.2.x`).
