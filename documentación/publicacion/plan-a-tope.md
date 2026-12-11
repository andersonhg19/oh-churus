# Oh Churus en App Store y Google Play: plan "a tope"

> Fecha: 2026-12-10. Repositorio revisado: el repositorio, rama `main`, HEAD `9e27352`, que trae los commits "tiendas" (back, app y guía).
> Solo se leyó; no se cambió nada en el repo. Los requisitos de las tiendas cambian a menudo: **confírmalos en la consola el día que envíes**. Lo marcado **[sin verificar]** no se pudo confirmar en la fuente oficial.

> Cómo generar las apps en el Mac (gratis y de pago) y cómo operar el servidor: [iphone-android-y-operacion.md](iphone-android-y-operacion.md). La lista de pasos para publicar sigue en [README.md](README.md).

---

## 0. Resumen ejecutivo

1. **El trabajo legal y de cuenta ya está avanzado**: borrar la cuenta, recuperar la clave, verificar el correo, invitaciones con aceptación, consentimiento de la Ley 1581, legales dentro de la app y en la web, y `eas.json` / `app.config.js`. Faltan las decisiones del dueño y la **instancia pública separada**, porque la de casa vía Tailscale no sirve para las tiendas.
2. **El mayor riesgo de rechazo en Apple es la guía 4.2 (funcionalidad mínima).** La app nació como PWA y en nativo aún dice "Descarga disponible solo en version web" (`frontend/src/screens/settings/ExportImportScreen.tsx:101`). Hacen falta 2 o 3 funciones nativas de verdad: recordatorios de vencimientos con notificaciones locales, desbloqueo con Face ID / huella y exportar con la hoja de compartir del sistema.
3. **Riesgo de cuenta personal.**
   - Apple 5.1.1(ix) pide que las apps de "servicios financieros" las envíe una persona jurídica. Una app de presupuesto sin movimiento de dinero suele pasar, pero hay que **decirlo explícitamente en las notas al revisor**, y tener un plan B: cuenta de organización con D-U-N-S.
   - En Google, la cuenta personal nueva obliga a la **prueba cerrada de 12 testers durante 14 días**.
4. **Brechas técnicas P0 antes de publicar:**
   - CORS `*` con credenciales.
   - JWT de 10 días sin refresh ni revocación.
   - Token guardado en AsyncStorage sin cifrar.
   - Registro público sin freno.
   - Swagger abierto.
   - RLS dormida, porque los servicios se conectan como `postgres`.
   - Spring Boot 3.2.5 y PostgreSQL 14 ya sin soporte.
   - Falta el Privacy manifest de iOS.
   - No hay crash reporting.
5. **Orden recomendado**: Fase 0 decisiones y cuentas → Fase 1 endurecer el back y la instancia pública → Fase 2 "nativizar" la app → Fase 3 pruebas cerradas → Fase 4 envío → Fase 5 crecer. Son unas **6 a 9 semanas** para una persona a medio tiempo.

---

## 1. Requisitos de las tiendas (2025-2026) y estado actual

Leyenda: ✅ hecho · 🟡 parcial · ❌ falta · ➖ no aplica

| # | Requisito | Qué exige hoy | Estado en Oh Churus (evidencia) | Fuente oficial |
|---|---|---|---|---|
| R1 | **Cuenta demo para revisores** (Apple 2.1 / Play "App access") | Credenciales que funcionen, con datos, backend encendido durante la revisión y sin 2FA/OTP. En Play, nunca credenciales de usuarios reales. | 🟡 La semilla `SEED_DEMO_PASSWORD` crea `demo@ohchurus.com` en una base vacía (`documentación/publicacion/README.md` §3). Falta la instancia pública, cargar datos inventados y una segunda cuenta demo para mostrar el hogar. **Ojo:** si el revisor prueba "Borrar mi cuenta" con la demo, se pierde. Conviene un script o endpoint de admin que la recree. | https://developer.apple.com/app-store/review/guidelines/#2.1 · https://support.google.com/googleplay/android-developer/answer/9815348 |
| R2 | **Borrado de cuenta en la app** (Apple 5.1.1(v)) | Si se pueden crear cuentas, se deben poder borrar desde la app, cuenta y datos (desactivar no basta). Se puede pedir reautenticación. | ✅ Ajustes › Mi cuenta y privacidad, con contraseña y la palabra BORRAR (`BorradoDeCuentaService.java`, decisión 24). Depende de `BORRAR_CUENTA_HABILITADO=true` en la instancia pública. | https://developer.apple.com/support/offering-account-deletion-in-your-app/ |
| R3 | **Borrado de cuenta por web** (Play) | URL pública declarada en Data safety, donde se pueda pedir el borrado sin reinstalar. Debe nombrar la app o al desarrollador. Borrar datos sin borrar la cuenta es opcional. | 🟡 `frontend/public/privacidad.html` habla de borrar, pero no hay una **página dedicada** (`/borrar-cuenta.html`) con los pasos y el correo. Conviene crearla, porque Play revisa ese enlace. | https://support.google.com/googleplay/android-developer/answer/13327111 |
| R4 | **Data safety** (Play) | Obligatorio en pruebas cerradas, abiertas y producción. Lo que se envía al servidor propio cuenta como "recogido". "Cifrado en tránsito" solo si **todo** va por TLS. Política de privacidad pública, en HTTPS y no en PDF. | 🟡 Las respuestas ya están redactadas (README §5). Falta HTTPS en la instancia pública. Si se agrega crash reporting o analítica (ver P1), **hay que actualizar el formulario** con "Crash logs / Diagnostics". | https://support.google.com/googleplay/android-developer/answer/10787469 |
| R5 | **App Privacy, las "etiquetas nutricionales"** (Apple) | Se declaran los tipos de datos, si van ligados a la identidad y si hay tracking. Es obligatoria para apps nuevas y actualizaciones. | 🟡 La tabla está en README §6: correo, nombre, información financiera, ID y contenido, todo ligado a la identidad y sin tracking. Se actualiza si se agrega Sentry u otra herramienta. | https://developer.apple.com/app-store/app-privacy-details/ |
| R6 | **Privacy manifest (`PrivacyInfo.xcprivacy`) y Required Reason APIs** | Exigido desde el 1-may-2024. En Expo se configura con `ios.privacyManifests.NSPrivacyAccessedAPITypes`. Razones típicas de RN/Expo: UserDefaults `CA92.1`, FileTimestamp `C617.1`, SystemBootTime `35F9.1`, DiskSpace `E174.1` [códigos sin verificar en la página de Apple]. Si falta alguno, Apple avisa por correo al subir. | ❌ `frontend/app.config.js` no tiene `privacyManifests`. AsyncStorage usa UserDefaults/archivos y RN usa el tiempo de arranque. Hay que añadirlo y revisar los `PrivacyInfo.xcprivacy` que trae cada paquete en `node_modules` tras el `prebuild`. | https://docs.expo.dev/guides/apple-privacy/ · https://developer.apple.com/documentation/bundleresources/describing-use-of-required-reason-api |
| R7 | **Target API de Play** | Desde el **31-ago-2026**, las apps nuevas y las actualizaciones deben apuntar a **API 36 (Android 16)**. La prórroga terminó el 1-nov-2026. | 🟡 `expo ~55.0.7` (`frontend/package.json`). Expo SDK 56 apunta a 36 de forma confirmada; que SDK 55 también lo haga está [sin verificar] y se comprueba con `npx expo config --type prebuild` o en el AAB. Con API 36, edge-to-edge es obligatorio y el *predictive back* ya no se puede apagar del todo [verificar]. `app.json` tiene `predictiveBackGestureEnabled: false` y los gestos del Inicio (decisión 8) **deben probarse en Android 16 real**. | https://support.google.com/googleplay/android-developer/answer/11926878 · https://docs.expo.dev/versions/latest/ |
| R8 | **Xcode/SDK mínimo de Apple** | Desde el **28-abr-2026**: Xcode 26 / SDK de iOS 26. | ✅ con EAS Build: SDK 55 compila con Xcode 26.x en la nube. | https://developer.apple.com/news/upcoming-requirements/ · https://expo.dev/changelog/sdk-55 |
| R9 | **Prueba cerrada 12 × 14** (Play, cuentas personales creadas después del 13-nov-2023) | Al menos **12 testers inscritos de forma continua durante 14 días** antes de poder pedir producción. Sigue vigente. | ❌ Hay que conseguir 12 o más testers reales (familia, compañeros de la universidad) y planearlo con tiempo. Mientras corre, se sigue iterando. | https://support.google.com/googleplay/android-developer/answer/14151465 |
| R10 | **Verificación del desarrollador** (Play / Android) | Cuenta de Play con identidad verificada: nombre legal, dirección, teléfono y correo. La verificación de desarrolladores de Android llega a Colombia en la ampliación global de **2027**. Una cuenta personal puede mostrar sus datos de contacto en la ficha. | ❌ Pendiente: cuenta de Play (US$25). Hay que decidir persona natural o empresa (README §1). | https://developer.android.com/developer-verification · https://support.google.com/googleplay/android-developer/answer/10788890 |
| R11 | **Declaración de funciones financieras** (Play) | **Obligatoria para todas las apps**. La lista de categorías no incluye "presupuesto personal". | ❌ Pendiente. Declarar "My app doesn't provide any financial features" o "Other" en servicios de apoyo [criterio sin confirmar por Google]. La cuenta de organización con D-U-N-S solo se exige a banca, préstamos, trading, etc. | https://support.google.com/googleplay/android-developer/answer/13849271 · https://support.google.com/googleplay/android-developer/answer/9876821 |
| R12 | **Apps financieras por persona natural** (Apple 5.1.1(ix) y 3.2.1(viii)) | Banca y servicios financieros "should be submitted by a legal entity". Lo de "money management" está pensado para trading e inversión. | ⚠️ Zona gris. Mitigación: en las notas al revisor decir "no conecta bancos, no mueve dinero, no da préstamos ni asesoría; es un cuaderno de gastos del hogar". Plan B: Apple Developer como organización (D-U-N-S, ~2 semanas). | https://developer.apple.com/app-store/review/guidelines/#5.1.1 |
| R13 | **Clasificación de contenido** | Play: cuestionario IARC obligatorio (sin él la app queda "Unrated") y público objetivo; si incluye menores, aplica Families. Apple: escalas nuevas 4+/9+/13+/16+/18+ desde el 24-jul-2025, con preguntas nuevas obligatorias desde el 31-ene-2026. | ❌ Pendiente, es trámite. Público en Play: **18+** (README §5). En Apple saldrá 4+ por contenido; se puede fijar una edad mayor si los términos lo piden. | https://support.google.com/googleplay/android-developer/answer/9859655 · https://support.google.com/googleplay/android-developer/answer/9867159 · https://developer.apple.com/news/?id=ks775ehf |
| R14 | **Sign in with Apple** (4.8) | Solo se exige si se ofrece login social de terceros (Google, Facebook…). Queda exento si se usa **solo** un sistema de cuentas propio. | ➖ No aplica hoy: solo correo y contraseña. **Si algún día se agrega "Entrar con Google", hay que agregar Apple o un equivalente.** | https://developer.apple.com/app-store/review/guidelines/#4.8 |
| R15 | **Funcionalidad mínima / web envuelta** (4.2, 4.2.2) | Debe ir "más allá de una web reempaquetada". | 🟡 **Riesgo alto.** Es RN real (no WebView), pero sin capacidades del dispositivo y con funciones que en nativo dicen "solo en versión web". Ver §3 (notificaciones, biometría, compartir, widget). | https://developer.apple.com/app-store/review/guidelines/#4.2 |
| R16 | **Política de privacidad dentro de la app y URL de soporte** (Apple 5.1.1 y 1.5) | Política accesible en la app y en la ficha. Support URL con un contacto fácil. | 🟡 Ya están `LegalScreen.tsx`, `privacidad.html` y `terminos.html`. Faltan el dominio, los marcadores `[CORREO DE CONTACTO]` y similares, y una página de soporte. | https://developer.apple.com/app-store/review/guidelines/#5.1.1 |
| R17 | **Trader status de la DSA (UE)** (Apple) | Todos lo declaran. Sin declararlo, la app sale de la tienda europea. | ❌ Declarar "non-trader" si no se cobra, o excluir la UE de la distribución. | https://developer.apple.com/help/app-store-connect/manage-compliance-information/manage-european-union-digital-services-act-trader-requirements |
| R18 | **Export compliance** (Apple) | Declarar si usa cifrado no exento. | ✅ `ITSAppUsesNonExemptEncryption: false` (`frontend/app.config.js`). | https://developer.apple.com/documentation/security/complying-with-encryption-export-regulations |
| R19 | **Cuenta inactiva** (Play) | Se cierra con más de 1 año sin publicar, o con menos de 1.000 instalaciones, teléfono y correo sin verificar y 180 días sin entrar. | ❌ Hay que entrar a la consola de forma periódica. | https://support.google.com/googleplay/android-developer/answer/11605267 |
| R20 | **Ley 1581 / SIC** (Colombia) | Autorización expresa, política publicada, canal de consultas (10 días hábiles) y reclamos (15 días hábiles). | ✅ Casilla con fecha y versión. 🟡 Faltan marcadores, el canal activo y confirmar el RNBD con un abogado (README §7). | https://www.sic.gov.co/tema/proteccion-de-datos-personales |

---

## 2. Ideas de apps semejantes, filtradas por "app simple de hogar"

Se revisaron YNAB, Monarch, Goodbudget, Spendee, Wallet (BudgetBakers), Monefy, Fintonic, Actual Budget y Firefly III. Leyenda: **✅ encaja** · **⚠️ encaja con cuidado** · **⛔ choca con una decisión de producto**.

| Idea | De dónde | Encaje | Por qué y cómo en Oh Churus | Prioridad |
|---|---|---|---|---|
| **Recordatorio de vencimientos** ("mañana vence el arriendo") | YNAB, Goodbudget, Spendee, Monefy | ✅ | Los programados y "Por pagar" ya existen. Se programan **notificaciones locales** (`expo-notifications`) al abrir la app, a partir de `/v1/estado/periodo` o del plan. No requiere servidor de push. Además ayuda con la 4.2. | **P0 de tienda** |
| **Recordatorio diario de anotar** (hora elegible, apagado por defecto) | Monefy, Spendee, Wallet | ✅ | Es una notificación local. Refuerza la decisión 2 (la nota es lo importante). | P1 |
| **Bloqueo con Face ID / huella / PIN** | Monefy (PIN), Spendee, Wallet, Fintonic | ✅ | `expo-local-authentication` al volver del segundo plano. Las finanzas son sensibles y esto suma para la 4.2. | **P0 de tienda** |
| **Exportar con la hoja de compartir del sistema** (Excel/CSV) | Monefy, Spendee, Actual, Firefly | ✅ | El Excel ya existe en el back. Falta la parte nativa: `expo-file-system` + `expo-sharing`. Hoy en nativo muestra "solo en versión web". Se puede sumar CSV si se pide. | **P0 de tienda** |
| **Onboarding con datos iniciales** (salario, 3 categorías, primer programado) | YNAB ("give every dollar a job"), Monarch | ✅ | Ya hay `OnboardingScreen.tsx` de 5 pasos, pero solo informa. Un paso opcional "tu primer programado" baja el abandono. No debe ser obligatorio (app simple). | P1 |
| **Estado vacío guiado** en Inicio y Deudas | Monarch, Spendee | ✅ | El usuario nuevo de la tienda llega sin datos. La familia nunca vio la app vacía. | P1 |
| **Modo oscuro que sigue al sistema** | Todas | ✅ | Ya existe el modo oscuro (`ThemeContext.tsx`, oscuro por defecto). Pero `app.json` dice `"userInterfaceStyle": "light"`, y en nativo eso fuerza la barra de estado y los diálogos del sistema a claro. Hay que cambiarlo a `automatic` y ofrecer "Sistema" como opción. | P1 |
| **Widget "libre para gastar"** | Monefy, Spendee, Wallet | ✅ | Muy alineado con el Inicio y fuerte para la 4.2, pero el widget nativo cuesta (`expo-widgets`/WidgetKit con *config plugin*). Mejor en la v1.1. | P2 |
| **Anotar rápido desde el ícono** (*quick actions*: "Gasto" / "Ingreso") | Monefy | ✅ | Barato con *quick actions* y el *deep link* `ohchurus://anotar`. El `scheme` ya está en `app.config.js`. | P2 |
| **Metas de ahorro con fecha y barra** | YNAB targets, Goodbudget, Monarch | ⚠️ | Los ahorros ya tienen saldo calculado (decisión 13). Una meta opcional (monto y fecha) en la misma pantalla de Ahorros, **sin pantalla nueva**, cabe; `puntos-futuros.md` §9 la tiene pendiente. Hay que preguntar al dueño. | P2 |
| **Modo offline: leer sin red y encolar lo anotado** | Monefy (local-first), Actual Budget | ⚠️ | Útil en el celular, pero la cola de escritura choca con "una sola fuente de cifras" (decisión 11) y el cálculo vive en el back. Propuesta mínima: **caché de solo lectura** del último estado y un aviso claro de "sin conexión". No sincronizar escrituras. | P2 (solo lectura: P1) |
| **Notificaciones push del servidor** (la otra persona anotó, invitación al hogar) | Goodbudget (sobres compartidos), Monarch | ⚠️ | Requiere FCM/APNs, tokens y backend nuevo. Valor medio para dos personas. Lo local cubre el 80 %. | P2 |
| **Revisión semanal o resumen del mes** (notificación "cerraste noviembre con X") | YNAB, Monarch | ✅ | El cierre de mes ya existe; basta una notificación local. | P2 |
| **Multi-moneda por movimiento** | Wallet, Spendee | ⛔/⚠️ | Ya hay moneda configurable (`CurrencyConfigScreen.tsx`). Moneda por movimiento con conversión complica todo; un hogar colombiano no la necesita. | No |
| **Conexión bancaria / agregadores** | Monarch, Fintonic, Wallet, YNAB | ⛔ | Choca con "sin cuentas bancarias" y con "importar extractos" (retirados en la ola 7). Además dispara la regla de persona jurídica. | **No** |
| **Importar CSV / OFX** | Actual, Firefly, Spendee | ⛔ | Retirado a propósito (ola 3.4 → ola 7). | **No** |
| **Repartir gastos y saldar deudas entre personas** | Splitwise, Spendee (grupos) | ⛔ | Retirado (decisión: "repartos"). | **No** |
| **Cuentas y transferencias entre cuentas** | Wallet, Firefly, Actual | ⛔ | Retirado. | **No** |
| **Reglas automáticas, etiquetas y presupuesto *zero-based* estricto** | Firefly, YNAB, Actual | ⛔ | Choca con "simple". | No |
| **Suscripción premium** | YNAB, Monarch, Spendee | ⚠️ | Si se cobra algo, Apple obliga a IAP (3.1.1), cambia el estado de trader y Play pide perfil de pagos. **No en la v1.** | Decisión del dueño |

---

## 3. Vacíos técnicos con evidencia del repo

> **Actualización (rama `solidez`, dic. 2026):** hechos T1 (CORS por `CORS_ORIGENES`, sin credenciales), T3 (`expo-secure-store` en nativo), T4 (freno por IP y por correo en login, registro y "olvidé mi contraseña", en memoria) y T5 (Swagger cerrado salvo `SWAGGER_HABILITADO`). T2 a medias a propósito: los JWT se **revocan** (`token_version`, auth V11) pero siguen durando 10 días sin refresh (decisión 25 de la guía 06). T6 solo tiene plan escrito (guía 03 §6.4). T7: Spring Boot 3.5.16 + Spring Cloud 2025.0.3 (PostgreSQL 14 sin tocar). Además, cabeceras de seguridad (CSP) en la web y en el gateway.

**P0 = bloquea la publicación o es un riesgo serio con desconocidos · P1 = antes de crecer · P2 = mejora.**

### P0: bloquean o arriesgan la publicación

| # | Vacío | Evidencia | Propuesta | Esfuerzo |
|---|---|---|---|---|
| T1 | **CORS abierto con credenciales** | `backend/gateway-service/src/main/resources/application.yml`: `allowedOriginPatterns: "*"` + `allowCredentials: true`. Lo reconoce README §9. | Lista blanca por variable (`CORS_ORIGENES`) con el dominio web. La app nativa no envía `Origin`, así que no le afecta. | 0,5 d |
| T2 | **JWT de 10 días sin refresh ni revocación** | `auth-service/.../application.properties`: `expired-time=${EXP_TIME:864000000}`. No hay `tokenVersion` ni `passwordChangedAt` en el código. README §9: "no se revocan al cambiar la contraseña". | *Access token* corto (15-60 min) + *refresh token* opaco rotativo guardado en BD (tabla nueva por migración Flyway aditiva + RLS), que se revoca al cambiar o recuperar la clave, al borrar la cuenta y al cerrar sesión. Mínimo aceptable: columna `token_version` comprobada en el filtro. | 2-4 d |
| T3 | **Token guardado sin cifrar en el teléfono** | `frontend/src/contexts/AuthContext.tsx:181` y `services/api.ts:20` usan `AsyncStorage`. | `expo-secure-store` en nativo (Keychain/Keystore), con AsyncStorage/localStorage solo en web. Cambio aislado en un *helper*. | 0,5-1 d |
| T4 | **Registro público sin freno ni anti-abuso** | `SecurityConfig.java:44` deja `/v1/auth/register` en `permitAll`. `LimiteDeIntentosDeLogin.java` solo cubre login, por correo y en memoria. `forgot` tiene 2 minutos de espera por correo (`RecuperacionDeCuentaService.java:40`). | Rate limit por IP en el **reverse proxy** (Caddy/Nginx `limit_req`) o en el gateway (`RequestRateLimiter`). Tope de registros por IP y por hora. Verificar el correo antes de permitir invitaciones. El límite de login pasa a tabla si hay réplicas. | 1-2 d |
| T5 | **Swagger UI público** | `SecurityConfig.java:42`: `/swagger-ui.html`, `/swagger-ui/**` en `permitAll`. | Apagarlo por perfil en la instancia pública (`springdoc.swagger-ui.enabled=false`). La spec commiteada sigue sirviendo de documentación. | 0,5 d |
| T6 | **RLS dormida** (conexión como superusuario) | `docker-compose.yml:106,147`: `SPRING_DATASOURCE_USERNAME: ${POSTGRES_USER:-postgres}`. README §9 y guía 03 §9. | En la instancia pública, usar un rol de aplicación sin `BYPASSRLS` ni superusuario, y Flyway con un rol propietario aparte. Antes, revisar los servicios sin `@Transactional` de clase y correr la matriz de aislamiento contra ese rol. Con desconocidos, es la última defensa. | 2-3 d |
| T7 | **Versiones sin soporte** | `backend/pom.xml:16`: Spring Boot **3.2.5** (la versión OSS 3.2 ya no recibe parches). `docker-compose.yml:36`: `postgres:14` (fin de vida en **nov-2026**). | Subir a Spring Boot 3.5.x (o 4.x si se prueba) con su Spring Cloud. PostgreSQL 17 en la instancia **nueva**, que arranca vacía. **No tocar la de la familia** sin respaldo y plan. | 2-4 d |
| T8 | **Falta el Privacy manifest de iOS** | `frontend/app.config.js` no tiene `ios.privacyManifests`. | Añadir `NSPrivacyAccessedAPITypes` (ver R6) y revisar los manifiestos de las dependencias tras `npx expo prebuild`. | 0,5 d |
| T9 | **Funciones que en nativo no funcionan** | `ExportImportScreen.tsx:85-101`: solo web, y en nativo sale "Descarga disponible solo en version web". `utils/confirmar.ts:22` usa `window.confirm` en web (ok) y `Alert` en nativo (revisar). Hay 6 archivos con `window`/`document` (`Teclado.tsx`, `Hoja.tsx`, `InicioScreen.tsx`, `ConfirmarDescarte.tsx`…). | Exportar con `expo-file-system` + `expo-sharing`. Recorrer esos 6 archivos en un build `preview` de Android e iOS. | 1-2 d |
| T10 | **No hay crash reporting** | `frontend/package.json` no tiene `@sentry/react-native` (solo aparece en el `transformIgnorePatterns` de Jest, como restos de la plantilla). El back no tiene trazas centralizadas. | Sentry (o GlitchTip autoalojado, compatible con el SDK de Sentry, que encaja con la privacidad) con `sendDefaultPii: false` y *source maps* subidos por EAS. **Actualizar Data safety y App Privacy** ("Crash data", sin vincular a la identidad). | 1 d |
| T11 | **Instancia pública inexistente** | Hoy corre en un PC casero vía Tailscale (memoria del proyecto). README §2 aún sin marcar. | VPS con Docker Compose, Caddy (HTTPS automático), dominio, SMTP, respaldos diarios con `pg_dump` cifrado fuera del servidor y **una restauración probada**. | 2-3 d |
| T12 | **Placeholders de API en EAS** | `frontend/eas.json`: `EXPO_PUBLIC_API_URL: "https://api.example.com"` en los 3 perfiles. No hay `projectId`. | Hacer `eas init` y poner la URL real (la variable de entorno no es secreta). | 0,2 d |
| T13 | **Iconos provisionales e iPad incoherente** | README §1/§4. `app.json` dice `"supportsTablet": true` y `app.config.js` lo pisa a `false`. | Iconos definitivos de 1024 px sin transparencia, el adaptativo y el *feature graphic*. Dejar una sola fuente de verdad para `supportsTablet`. | 1 d (diseño aparte) |

### P1: antes de crecer

| # | Vacío | Evidencia | Propuesta | Esfuerzo |
|---|---|---|---|---|
| T14 | **No hay OTA updates** | `expo-updates` no está en `package.json`. | `expo-updates` + EAS Update con canales `preview` y `production` y `runtimeVersion: { policy: "appVersion" }`. Las correcciones JS llegan sin pasar por revisión (Apple lo permite si no cambia el propósito, guía 2.5.2 / 3.3.1(b) del DPLA). | 1 d |
| T15 | **CI/CD de builds móviles** | `.github/workflows/` solo tiene `pruebas.yml` y `sonarcloud.yml`. | Workflow `eas build --profile preview` en PRs con etiqueta, `production` + `eas submit` al etiquetar `v*`, y `eas update` para OTA. El secreto `EXPO_TOKEN` va en GitHub (repo público: solo como *secret*). | 1-2 d |
| T16 | **Versionado** | `app.json` `version: "1.0.0"`. `eas.json` usa `appVersionSource: remote` + `autoIncrement` (bien). Las imágenes Docker no tienen etiqueta de versión. | SemVer en `app.json`, etiquetas git `vX.Y.Z`, `CHANGELOG` desde los commits y la versión visible en Ajustes y en `/actuator/info`. | 0,5 d |
| T17 | **Observabilidad del back** | `management.endpoints.web.exposure.include=health,info`. No hay métricas, trazas ni alertas. El README §2 pide monitoreo "básico". | Monitor externo de uptime (web, API y certificado), logs JSON con `requestId` propagado desde el gateway y alertas de disco. Prometheus/Grafana solo si crece. | 1-2 d |
| T18 | **No hay e2e de interfaz** | Hay Karate de API por el gateway (`pruebas.yml`, 36 escenarios) y Jest de componentes. No hay Maestro, Detox ni Playwright. | **Maestro** (YAML, funciona con EAS) con 5 flujos: registro con consentimiento, anotar gasto con nota, confirmar pendiente, invitar y aceptar en el hogar, y borrar la cuenta. Correrlo sobre el build `preview`. | 2-3 d |
| T19 | **Analítica respetuosa** | No hay ninguna. | Si se quiere: eventos agregados sin PII (PostHog autoalojado o Aptabase) y apagable en Ajustes. Si no, **no ponerla**: así Data safety queda más corto. Decisión del dueño. | 1 d |
| T20 | **Accesibilidad en nativo** | Hay guardarraíles buenos (`__tests__/NadaInteractivoSinNombre.test.ts`, `ElContrasteSeMide.test.ts`, `NadaSeEscribeMasPequeno.test.ts`, 221 `accessibilityLabel`). Pero nunca se probó con VoiceOver/TalkBack ni con texto grande del sistema. | Una pasada manual con lector de pantalla y *Dynamic Type*, en especial la dona, el teclado propio y los gestos. Los gestos necesitan una alternativa con botón (la decisión 8 se mantiene). | 1-2 d |
| T21 | **Estados sin red y errores** | La app depende del servidor en cada pantalla. | Mensaje claro sin conexión (`@react-native-community/netinfo`) y caché de solo lectura del último estado (ver la idea offline). | 1-2 d |
| T22 | **Recrear la cuenta demo** | La semilla solo corre "si la base está vacía" (README §3). | Comando de admin o script idempotente que reponga la demo y sus datos inventados tras cada revisión. | 0,5 d |
| T23 | **Página web de borrado** | Solo está la sección dentro de `privacidad.html`. | `frontend/public/borrar-cuenta.html` con los pasos en la app, un correo y los plazos. | 0,3 d |

### P2: mejoras

- **T24 i18n**: todo está en español a mano. Para Colombia y LatAm basta; preparar `i18n-js` solo si se apunta a otros mercados. La moneda ya es configurable (`CurrencyConfigScreen.tsx`).
- **T25 Push del servidor**: FCM/APNs vía `expo-notifications` + Expo Push Service, solo si se decide (ver §2).
- **T26 Widget y *quick actions***: ver §2.
- **T27 Bloqueo de login distribuido**: pasar `LimiteDeIntentosDeLogin` a tabla o Redis si hay más de una réplica (lo dice su propio comentario).
- **T28 Retirar del todo el código y las tablas viejas** (V6-V8, `fasting-service` en `backend/`): **solo con permiso del dueño**, según la guía 06 §2.
- **T29 *Hardening* de imágenes**: escaneo con Trivy en CI y Dependabot/Renovate para Maven y npm.

---

## 4. Orden de trabajo por fases

Estimación para una persona a medio tiempo. Las semanas se solapan con la espera de las tiendas.

| Fase | Contenido | Sale cuando | Esfuerzo |
|---|---|---|---|
| **0. Decisiones y cuentas** (semana 1) | Nombre, `OC_APP_ID` definitivo, dominio, correo de contacto, responsable (persona o empresa), SMTP, hosting. Abrir Play Console (US$25) y Apple Developer (US$99). Si hay dudas con la 5.1.1(ix), pedir D-U-N-S ya. Reclutar 12-15 testers. | README §1 marcado y cuentas activas | 2-3 d (más espera de verificación) |
| **1. Back endurecido e instancia pública** (semanas 1-3) | T11 instancia, T1 CORS, T5 Swagger, T4 rate limit, T2 refresh/revocación, T6 RLS con rol de aplicación, T7 versiones (solo en la instancia nueva), T23 página de borrado, T22 demo recreable, legales con marcadores en la copia desplegada. | Web pública con HTTPS: registro → verificar → recuperar → invitar → exportar → borrar, probado con una cuenta de prueba | 10-15 d |
| **2. App nativa "de verdad"** (semanas 3-5) | `eas init`, T12, T8 privacy manifest, T3 SecureStore, T9 exportar con compartir, **notificaciones locales de vencimientos**, **bloqueo biométrico**, T13 iconos, `userInterfaceStyle: automatic`, T10 Sentry, T14 expo-updates, pasada a T20 y T21, prueba en Android 16 (gestos y *predictive back*) e iOS 26. | Build `preview` probado en teléfonos reales sin pantallas "solo en web" | 8-12 d |
| **3. Pruebas cerradas** (semanas 5-7) | Play: prueba cerrada **12 testers × 14 días** con Data safety, IARC, declaración financiera y App access llenos. Apple: TestFlight interno y luego externo (revisión beta). T18 Maestro y T15 CI de builds en paralelo. Corregir lo que reporten los testers con OTA. | 14 días continuos cumplidos y sin *crashes* graves en Sentry | 3-5 d de trabajo + 14 d de calendario |
| **4. Envío a revisión** (semanas 7-8) | Capturas con la demo (README §8), fichas, App Privacy, edad, trader status, notas al revisor (qué hace, que no mueve dinero, credenciales, cómo ver el hogar, dónde está "Borrar mi cuenta", que es RN nativo con notificaciones y biometría). Pedir producción en Play. | Ambas aprobadas. Cambiar la clave de la demo. | 2-3 d (+ días de revisión) |
| **5. Crecer** (después) | T16 versionado, T17 observabilidad, T19 analítica (si se decide), onboarding con primer programado, estados vacíos, recordatorio diario, metas de ahorro (si el dueño aprueba), widget y *quick actions*, push del servidor. | Según métricas y reseñas | Continuo |

**Total hasta publicar: unos 25-38 días de trabajo, es decir 6 a 9 semanas de calendario** (la prueba cerrada de Play marca el ritmo).

### Reglas que siguen mandando durante todo el plan

- La instancia de la familia **no se toca**: todo lo nuevo (Postgres 17, rol RLS, Spring Boot nuevo) se prueba primero en la instancia pública vacía.
- Migraciones Flyway solo aditivas, con su política RLS en `postgresql/`.
- Cada regla nueva lleva su prueba en español. La guía se actualiza en el mismo PR. Se trabaja en una rama + PR.
- Nada de datos reales en capturas, demo ni repo.
- No se reintroduce nada retirado: cuentas, repartos, transferencias, importación, ayuno.
