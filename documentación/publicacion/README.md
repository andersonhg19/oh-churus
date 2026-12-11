# Publicación de Oh Churus en Google Play y App Store

Checklist paso a paso para dejar Oh Churus publicada en las tiendas. **Todavía no se publica**: este documento prepara el camino.

> Los requisitos de las tiendas cambian con frecuencia. Todo lo que dependa de Google o Apple (precios, límites de texto, tamaños de capturas, formularios) hay que **verificarlo en la consola al momento de publicar**.

Reglas que no se negocian:

- La instancia pública **nunca** es la de la familia. Servidor, base de datos y `.env` aparte.
- Ninguna captura, ficha, cuenta demo ni documento usa datos reales. Solo datos inventados.
- El repositorio es público: no subir `.env`, claves, correos reales, IPs ni nombres de máquinas.

Documentos legales (fuente en Markdown, se convierten a HTML y a la pantalla de la app):

- [`documentación/legal/politica-de-privacidad.md`](../legal/politica-de-privacidad.md)
- [`documentación/legal/terminos-y-condiciones.md`](../legal/terminos-y-condiciones.md)

---

## 1. Decisiones pendientes del dueño

- [ ] **Nombre comercial** en las tiendas (Play permite hasta 30 caracteres).
- [ ] **Identificador de la app**: hoy `com.ohchurus.app` (Android `package` e iOS `bundleIdentifier`). Se cambia con la variable `OC_APP_ID` en `frontend/app.config.js`. **Un identificador publicado ya no se puede cambiar.**
- [ ] **Dominio** y URL pública de los legales: `https://<dominio>/privacidad.html` y `https://<dominio>/terminos.html`, servidos por la propia web desde `frontend/public/`.
- [ ] **Correo de contacto** para datos personales y soporte (reemplaza `[CORREO DE CONTACTO]`).
- [ ] **Responsable del tratamiento**: persona natural o empresa; nombre, NIT o cédula, ciudad y dirección para los marcadores de los legales.
- [ ] **Proveedor SMTP** para recuperación de contraseña y verificación de correo.
- [ ] **Proveedor de hosting** (y si queda fuera de Colombia, ver sección 7).
- [ ] **Íconos definitivos**: los actuales son provisionales.
- [ ] **Borrado de cuenta** (`BORRAR_CUENTA_HABILITADO`, apagado por defecto). En la instancia pública debe ir en `true`: Apple y Google lo exigen.
- [ ] **Registro abierto** (`REGISTRO_ABIERTO`, cerrado por defecto). En la instancia pública debe ir en `true`.
- [ ] Llenar los marcadores de los legales: `[NOMBRE DEL RESPONSABLE]`, `[NIT O CÉDULA]`, `[CIUDAD]`, `[DIRECCIÓN]`, `[CORREO DE CONTACTO]`, `[URL DE LA APP]`, `[PROVEEDOR DE HOSTING]`, `[PROVEEDOR DE CORREO]`, `[FECHA DE PUBLICACIÓN]`. **Esos datos reales no se suben al repo público**: se reemplazan solo en la copia que se despliega, o se aceptan como públicos de forma consciente.

## 2. Instancia pública separada

La app de las tiendas apunta a una instancia nueva, **nunca** a la de la familia.

- [ ] Servidor o VPS aparte, con su propio `docker compose`, su propia base PostgreSQL y su propio `.env`.
- [ ] `.env` nuevo con `SECRET` y `POSTGRES_PASSWORD` generados para esta instancia (no reutilizar los de la familia).
- [ ] Dominio con HTTPS mediante un reverse proxy (Caddy o Nginx) delante del gateway (puerto `8820`) y de la web (puerto `3000`). Los puertos del compose escuchan solo en `127.0.0.1`; al exterior solo sale el proxy por 443.
- [ ] Variables de entorno:

| Variable | Valor en la instancia pública | Nota |
|---|---|---|
| `REGISTRO_ABIERTO` | `true` | Cerrado por defecto |
| `BORRAR_CUENTA_HABILITADO` | `true` | Apagado por defecto; las tiendas lo exigen |
| `SMTP_HOST`, `SMTP_PORT`, `SMTP_USERNAME`, `SMTP_PASSWORD`, `SMTP_FROM` | Los del proveedor de correo | Sin SMTP, recuperación y verificación quedan apagadas |
| `APP_PUBLIC_URL` | `https://<dominio>` | URL de la web, para los enlaces de los correos |
| `SEED_DEMO_PASSWORD` | Una clave nueva | Crea `demo@ohchurus.com` solo si la base está vacía |
| `SEED_ANDERSON_PASSWORD`, `SEED_SAMY_PASSWORD` | **No definir** | Son cuentas de la familia |
| `SEED_ADMIN_PASSWORD` | No definir, salvo que se quiera un admin | |
| `API_URL` | `https://<dominio-api>` | Para construir la web apuntando a la API pública |
| `CORS_ORIGENES` | `https://<dominio-web>` (solo ese) | Por defecto acepta `localhost` y `*.ts.net`; vacío si web y API comparten origen |
| `FRENO_PROXIES_DE_CONFIANZA` | `2` si Caddy/Nginx van delante del gateway | Para frenar por la IP real del teléfono (guía 03 §2.1) |
| `FRENO_REGISTROS_POR_IP`, `FRENO_LOGINS_FALLIDOS_POR_IP`, `FRENO_OLVIDOS_POR_IP`, `FRENO_POR_CORREO` | Los de por defecto (10, 30, 10, 5) o más bajos | Freno en memoria por ventana deslizante |
| `SWAGGER_HABILITADO` | **No definir** | Cerrado por defecto; la spec está en `documentación/api/` |

- [ ] Respaldos automáticos de la base (y probar una restauración al menos una vez).
- [ ] Plan de actualizaciones del sistema operativo, Docker e imágenes.
- [ ] Monitoreo básico: que la web y la API respondan, espacio en disco, vencimiento del certificado.
- [x] CORS del gateway por lista blanca (`CORS_ORIGENES`) y sin credenciales; falta poner el dominio de la web en el `.env` de la instancia.

## 3. Cuenta demo para revisores

Google y Apple prueban la app con una cuenta que les das. Debe tener datos de ejemplo, **inventados a mano**.

- [ ] Arrancar la instancia pública con `SEED_DEMO_PASSWORD` definido sobre una base vacía: se crea `demo@ohchurus.com`.
- [ ] Entrar con la cuenta demo y cargar a mano datos inventados: unos gastos en varias categorías, un programado (por ejemplo, un salario), un ahorro y una tarjeta.
- [ ] Crear una segunda cuenta demo (registro abierto, con un correo de pruebas del dueño) para mostrar el hogar compartido: desde la primera cuenta generar el código de invitación y aceptarlo desde la segunda. Anotar algo en una categoría del hogar.
- [ ] Poner usuario y clave en **Play Console › Contenido de la app › Acceso a la app (App access)**.
- [ ] Poner usuario y clave en **App Store Connect › la versión › App Review Information** (Sign-in required).
- [ ] Explicar en las notas para revisores cómo ver el hogar compartido y dónde está "Borrar mi cuenta" (Ajustes › Mi cuenta y privacidad). Pedir que no borren la cuenta demo, o tener cómo recrearla.
- [ ] **Cambiar la clave de la cuenta demo cuando termine la revisión.**

## 4. Configuración de compilación (Expo / EAS)

- [ ] Instalar y entrar: `npm i -g eas-cli` y `eas login`.
- [ ] Dentro de `frontend/`: `eas init` (escribe el `projectId` en la configuración).
- [ ] Revisar los perfiles de `frontend/eas.json`:

| Perfil | Para qué |
|---|---|
| `development` | Desarrollo con cliente de desarrollo (antes: `npx expo install expo-dev-client`; hoy no está instalado) |
| `preview` | APK interno para probar en teléfonos reales |
| `production` | Builds de tienda (`.aab` / `.ipa`), con `autoIncrement` de versión |

- [ ] Cambiar el marcador `https://api.example.com` de `EXPO_PUBLIC_API_URL` en cada perfil de `eas.json` por la URL de la API pública.
- [ ] Versión visible en `app.json` (`version`). `android.versionCode` e `ios.buildNumber` los maneja EAS con `appVersionSource: remote`.
- [ ] Confirmar que no hay permisos especiales de Android: los que no se usan están bloqueados en la configuración.
- [ ] **Íconos (provisionales)**: los de `frontend/assets/` son los actuales de la PWA, no un diseño para tiendas. Reemplazar `icon.png` (1024 x 1024, sin transparencia: Apple la rechaza), los tres `android-icon-*.png` del ícono adaptable y `splash-icon.png`. Google Play pide además un ícono de 512 x 512 y un gráfico de funciones de 1024 x 500 en la ficha.
- [ ] Builds:
  - `eas build --platform android --profile production` (genera el `.aab`)
  - `eas build --platform ios --profile production`
  - `eas submit --platform android` y `eas submit --platform ios`

## 5. Google Play

- [ ] Cuenta de desarrollador de Google Play: US$25, pago único. Completar la verificación de identidad.
- [ ] Si es una **cuenta personal nueva**: hacer una prueba cerrada con al menos **12 testers durante 14 días seguidos** antes de poder pedir acceso a producción (verificar en la consola al momento de publicar).
- [ ] Crear la app en Play Console y la ficha:
  - Nombre: máximo 30 caracteres.
  - Descripción corta: máximo 80 caracteres.
  - Descripción larga: máximo 4000 caracteres.
  - Ícono: 512 x 512 PNG.
  - Gráfico de funciones: 1024 x 500.
  - Capturas de teléfono: mínimo 2, recomendado 4 a 8, relación 16:9 o 9:16, cada lado entre 320 y 3840 px.
- [ ] Categoría sugerida: **Finanzas**.
- [ ] Clasificación de contenido: cuestionario IARC.
- [ ] Público objetivo: **18+**.
- [ ] Anuncios: **No contiene anuncios**.
- [ ] Acceso a la app: credenciales demo (sección 3).
- [ ] URL de la política de privacidad: `https://<dominio>/privacidad.html`.
- [ ] Borrado de cuenta: además de la opción dentro de la app, Play exige una **URL web** donde se explique cómo pedir el borrado (puede ser la sección "Qué pasa cuando borras tu cuenta" de la política, o una página propia que indique el correo de contacto).
- [ ] Declaración de funciones financieras: indicar que la app **no ofrece préstamos personales** ni ningún servicio financiero; es solo para anotar finanzas propias. (Play tiene requisitos extra para apps de préstamos que no aplican aquí.)
- [ ] Formulario de **Seguridad de los datos**, respuestas sugeridas:

| Pregunta | Respuesta sugerida |
|---|---|
| ¿Recopila o comparte datos? | Sí, recopila |
| Información personal | Nombre, Dirección de correo electrónico |
| Información financiera | Otra información financiera (lo que la persona anota: montos, categorías, tarjetas sin número, deudas) |
| ID de la app, del usuario u otros | ID de usuario |
| Propósito | Funcionalidad de la app; Administración de la cuenta |
| ¿Se comparten con terceros? | No |
| ¿El tratamiento es efímero? | No |
| ¿Es obligatoria la recopilación? | Nombre, correo e ID: obligatorios. Información financiera: la ingresa la persona a voluntad |
| ¿Los datos están cifrados en tránsito? | Sí (exige HTTPS en la instancia pública) |
| ¿La persona puede pedir el borrado? | Sí (dentro de la app y por correo) |
| Ubicación, contactos, fotos, salud, mensajes, actividad en apps, identificadores del dispositivo | No se recopilan |

## 6. App Store

- [ ] Apple Developer Program: US$99 al año.
- [ ] Sin Mac: EAS Build compila en la nube y `eas submit` sube el build a App Store Connect.
- [ ] TestFlight: pruebas internas hasta 100 personas sin revisión; las pruebas externas requieren revisión beta.
- [ ] Etiquetas de privacidad (**App Privacy**):

| Tipo de dato | Dato | ¿Vinculado a la identidad? | ¿Rastreo? | Propósito |
|---|---|---|---|---|
| Datos de contacto | Nombre, Correo electrónico | Sí | No | Funcionalidad de la app |
| Información financiera | Otra información financiera | Sí | No | Funcionalidad de la app |
| Identificadores | ID de usuario | Sí | No | Funcionalidad de la app |
| Contenido del usuario | Otro contenido del usuario (notas) | Sí | No | Funcionalidad de la app |

- [ ] Capturas: iPhone 6.9" (1320 x 2868) o 6.5" (1284 x 2778 o 1242 x 2688), obligatorias. iPad solo si `supportsTablet` está en `true`; en esta rama está en `false` porque no se va a soportar iPad.
- [ ] URL de la política de privacidad en la ficha y política accesible **dentro de la app** (guía 5.1.1).
- [ ] Guías de revisión a tener presentes (verificar en la consola al momento de publicar):
  - **5.1.1(v)**: el borrado de cuenta debe poder iniciarse dentro de la app.
  - **4.2 Funcionalidad mínima**: una app que es "solo una web envuelta" puede ser rechazada. Destacar en las notas que es una app nativa construida con Expo / React Native.
  - **2.1**: credenciales demo funcionando y con datos.
  - **5.1.1**: política de privacidad accesible en la app y en la ficha.
- [ ] Export compliance: usa solo HTTPS estándar, por eso `ITSAppUsesNonExemptEncryption = false` (ya puesto en `app.config.js`).

## 7. Ley 1581 de 2012 y Superintendencia de Industria y Comercio

- [ ] Política de tratamiento de datos publicada y accesible (web y app), con los marcadores llenos.
- [ ] Autorización expresa al registrarse: casilla obligatoria (ya implementada), que guarda fecha y versión de la política aceptada.
- [ ] Canal de consultas y reclamos activo en `[CORREO DE CONTACTO]`, con los plazos: consultas 10 días hábiles (prorrogables 5); reclamos 15 días hábiles (prorrogables 8).
- [ ] Registro Nacional de Bases de Datos (RNBD) de la SIC: solo es obligatorio para sociedades y entidades sin ánimo de lucro con activos totales superiores a 100.000 UVT, y para entidades públicas. Una persona natural no está obligada. **Confirmarlo con un abogado.**
- [ ] Si el servidor o los proveedores (hosting, correo) quedan fuera de Colombia, revisar las reglas de transmisión y transferencia internacional de datos.

## 8. Capturas necesarias

Solo con la cuenta demo y datos inventados. **Nunca** datos de la familia: el repo y las tiendas son públicos.

- [ ] Inicio con la dona.
- [ ] Anotar un movimiento.
- [ ] Movimientos.
- [ ] Presupuesto.
- [ ] Deudas (tarjetas y cuotas).
- [ ] Hogar (con la segunda cuenta demo unida).

Revisar cada captura antes de subirla: nada de nombres, correos o montos reales, ni barras de estado con datos personales.

## 9. Qué quedó hecho en el código en esta rama

- Borrado de cuenta en Ajustes › Mi cuenta y privacidad (contraseña + escribir BORRAR), detrás de `BORRAR_CUENTA_HABILITADO`.
- Recuperación de contraseña y verificación de correo por SMTP configurable (apagadas si no hay SMTP).
- Invitación al hogar con código o por correo, siempre con aceptación explícita.
- Consentimiento al registrarse (casilla obligatoria; guarda fecha y versión).
- Política de privacidad y términos dentro de la app y en la web (`privacidad.html`, `terminos.html`).
- Registro abierto por bandera (`REGISTRO_ABIERTO`).
- `frontend/eas.json` y `frontend/app.config.js` (identificador por `OC_APP_ID`, `supportsTablet: false`, `ITSAppUsesNonExemptEncryption: false`, permisos bloqueados).

### Riesgos conocidos

- La app se ha usado casi solo como web. **Probar a fondo en Android e iOS nativos** con un build `preview` antes de enviar a revisión.
- Los JWT duran 10 días y no se revocan al cambiar la contraseña.
- La RLS de PostgreSQL está "dormida" porque los servicios se conectan como superusuario. En la instancia pública conviene conectar con un rol sin `BYPASSRLS`, pero antes hay que revisar los servicios sin `@Transactional` de clase (ver `documentación/guia/03-backend-mapa.md` §9).
- CORS del gateway abierto (`*`).
- El límite de intentos de inicio de sesión vive en memoria (se reinicia con el servicio y no se comparte entre réplicas).

## 10. Orden sugerido

- [ ] 1. Tomar las decisiones de la sección 1.
- [ ] 2. Comprar el dominio y contratar hosting y SMTP.
- [ ] 3. Llenar los marcadores de los legales en la copia que se despliega.
- [ ] 4. Montar la instancia pública (sección 2) con HTTPS y verificar que `privacidad.html` y `terminos.html` cargan.
- [ ] 5. Probar en la web pública: registro con consentimiento, verificación de correo, recuperación de contraseña, invitación al hogar, exportar a Excel y borrar cuenta (con una cuenta de prueba).
- [ ] 6. Crear y cargar las cuentas demo (sección 3).
- [ ] 7. `eas init`, cambiar `EXPO_PUBLIC_API_URL` en `eas.json`, íconos definitivos.
- [ ] 8. Build `preview` de Android y prueba completa en teléfonos reales.
- [ ] 9. Inscribirse en Google Play Console y en Apple Developer Program.
- [ ] 10. Build `production` de iOS y prueba interna en TestFlight.
- [ ] 11. Tomar las capturas con la cuenta demo (sección 8).
- [ ] 12. Llenar fichas, Seguridad de los datos (Play) y App Privacy (Apple).
- [ ] 13. Google Play: prueba cerrada con 12 testers durante 14 días (si aplica) y luego pedir producción.
- [ ] 14. App Store: enviar a revisión con credenciales demo y notas para el revisor.
- [ ] 15. Responder observaciones de revisión, corregir y reenviar.
- [ ] 16. Tras la aprobación: cambiar la clave de la cuenta demo, revisar respaldos y monitoreo.
- [ ] 17. Revisar el tema del RNBD con un abogado y dejar documentado el canal de consultas y reclamos.

## Plan completo

- [plan-a-tope.md](plan-a-tope.md): requisitos de las tiendas con fuente, vacíos técnicos P0/P1/P2, ideas de apps semejantes y fases.
- [iphone-android-y-operacion.md](iphone-android-y-operacion.md): generar la app en el Mac (gratis con Personal Team o con la cuenta de pago), Android y operación del servidor (respaldos fuera de casa, monitoreo, servidor público, correo).
