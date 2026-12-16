# 06 — Historia y decisiones de producto

> Escrito el 2026-11-17 a partir del `git log` completo (hasta "ola 7.5"),
> `seguimiento/`, `documentación/` y los comentarios del código.
>
> **Para quién:** el próximo desarrollador (persona o Claude) que toque la app.
> La app está **en producción** y la usa a diario un hogar de dos personas.
> Lo que sigue en la sección 3 son decisiones que el dueño del producto ya tomó,
> muchas veces tras probar la alternativa. **No se deshacen sin preguntarle.**

---

## 1. Línea de tiempo por olas

**Antes de las olas (marzo–junio 2026).** Plan maestro de 12 fases (0–11):
microservicios Spring Boot (auth, budget, fasting, gateway, discovery),
frontend React Native/Expo, PostgreSQL, Docker. En junio, taller de calidad con
SonarCloud: cobertura medida, bugs y vulnerabilidades corregidos.

**Ola 1 (2026-08-11) — la identidad sale del token.** Auditoría multiagente con
144 hallazgos; casi todos venían de que el `userId` viajaba en el cuerpo. Se
lee del JWT, cada lectura/escritura comprueba propiedad (se responde "no
existe", no "no puedes"), el registro deja de poder sobrescribir cuentas ajenas,
los servicios internos escuchan solo en local. Nace la matriz de aislamiento.

**Ola 2 (2026-08-11) — las cifras cuadran.** Una sola regla de "qué suma"
(`Computables`: el sub-gasto es detalle del padre). Fechas locales (antes lo
anotado de noche caía en el día siguiente por UTC). El signo del dinero lo pone
el formateador. Sesión caducada ya no se disfraza de "sin datos". Flyway con
`ddl-auto=validate`. Guardarraíles de arquitectura que rompen el build
(`NingunEndpointSinDueno`, `LaIdentidadNoVuelveAlCuerpo`, etc.) y CI como puerta.

**Ola 3 (2026-08-12 a 08-18) — funciones "de libro".** Entraron: cuentas con
saldo calculado (3.1), reparto de gastos entre personas (3.2), sobres con
arrastre asimétrico (3.3), importación de extracto CSV (3.4), recurrencias
reales desde el ancla con "el tercer viernes" y tope de materialización (3.5),
consultas probadas contra PostgreSQL con Testcontainers y spec OpenAPI
commiteada (3.6). Después: accesibilidad (157 etiquetas) y techos de memoria en
Docker. *Casi todo lo funcional de esta ola se retiró en la ola 7.*

**Ola 4 (2026-09-04) — de aplicación a plataforma.** Roles y `/v1/admin`;
módulos → páginas → permisos por rol (el menú lo decide el servidor); pantallas
de administración; auditoría después del commit y en otro hilo; moneda y
decimales configurables (global + preferencia del usuario); Row Level Security
en PostgreSQL (puesta pero dormida mientras se conecte con superusuario);
contraste WCAG y escala tipográfica mínima con guardarraíles.

**Ola 5 (2026-10-31) — el plan de la quincena.** Quién paga cada programado,
clase del programado (pago, descuento de nómina, ahorro, provisión) y notas;
pantalla "Mi quincena" (`/v1/plan`); presupuesto = asignaciones, con copiar del
periodo anterior; cada persona ve lo que le toca pagar; reasignar quién paga un
pendiente común. Excel alineado con las cifras del panel.

**Ola 6 (2026-11-01 a 11-09) — estilo Monefy y lógica financiera validada.**
Fuente única de cifras `/v1/estado/periodo` (6.0) y cierre de mes. Inicio con
dona, menú lateral en vez de 6 pestañas, teclado propio que opera (6.1), suite
adversarial de 72 escenarios. Categorías con un solo dibujo en toda la app
(6.3). Al entrar se ve lo propio, no el hogar (6.4). Liberar plata del plan y
deshacerlo (6.5–6.6). Gastos pagados con un ahorro, y facturas movidas de fecha
que ya no salen vencidas (6.7).

**Ola 7 (2026-11-10) — simplificar.** Ahorros con saldo acumulado; "Pagado con"
(fondos del mes, un ahorro o una tarjeta); tarjetas de crédito con compras a 1 o
N cuotas; Deudas (tarjetas + programados en cuotas, con adelantar cuota).
**Se retiraron** cuentas, importación, repartos, sobres, consolidado,
transferencias entre categorías, ayuno y código muerto (ver sección 2).
Exportar a Excel se queda.

- **7.1** — arreglos de QA (finanzas, UX, TI, datos): día de corte de la
  tarjeta, crear deudas en cuotas, límite de intentos de login, cambiar clave
  pide la actual, botón Atrás del navegador, categorías duplicadas por tildes.
- **7.2** — pagar la tarjeta con el monto y la fecha que se quiera; abono
  parcial; historial de pagos (`oc_budget_card_payment`).
- **7.3** — Inicio como Monefy con todas las categorías alrededor de la dona y
  gestos; Movimientos por categoría o por fecha con la nota adelante; orden por
  más gastado y luego alfabético; la quincena resta lo realmente gastado.
- **7.4** — deslizar hacia arriba abre Movimientos; la dona gana espacio (se
  quitó el texto de ayuda).
- **7.5** — lo pagado con el ahorro no cuenta como gasto del sueldo en el
  centro de la dona ni en el total de Movimientos.
- **Auditoría 2026-12-05** (backend, sin cambio de producto) — se cerraron
  costuras entre el plan y los movimientos: un pendiente borrado ya no se sigue
  pidiendo (borrar = omitir), editar un programado con error no guarda nada,
  confirmar un pago "con el ahorro" valida el saldo, la quincena le cobra el
  pendiente a quien lo paga esta vez y ve los "por pagar" a mano, una deuda
  vencida con cuota sin pagar sigue siendo deuda, y el historial con corte
  29–31 no se salta periodos. Pruebas: `LaAuditoriaFinancieraTest`.
- **Auditoría 2026-12-05, segundo lote** (backend, sin cambio de producto) —
  seguridad y limpieza: la semilla de budget ya no lleva datos de la familia
  (solo el usuario demo); no hay clave de base ni secreto JWT por defecto
  (`SECRET` obligatorio y de 32 bytes o más); las cuentas semilla solo se crean
  con su `SEED_*_PASSWORD`; todos los puertos del compose en `127.0.0.1`; se
  retiró `/household/add-member` (meter a alguien por su id, sin pantalla: se
  invita por correo); el plan lee movimientos y categorías en lote; índices
  nuevos (V24); `open-in-view` apagado en budget; contenedores de auth y budget
  sin root.
- **7.13** — la plata por separar (mercado, carro) se ve en "Por pagar" con
  "quedan X de Y" y se cambia solo un mes: otro valor, "no aplica" o deshacer.
  Antes solo se podía editar el programado, y eso cambiaba todos los meses.
- **7.12** — abajo en el Inicio se ve "En tu cuenta" (lo que debería haber en
  el banco hoy) y, chico, "Después de pagar todo" (lo libre). Motivo: lo libre
  resta lo pendiente y la plata por separar, y se confundía con el saldo real.
- **7.11** — el centro de la dona muestra lo ahorrado del mes: no es gasto,
  pero tampoco estaba disponible y el margen se veía inflado.
- **7.10** — el presupuesto del mes sigue a los programados que se crean,
  cambian o borran a mitad de mes (antes había que corregirlo a mano y el mes
  siguiente se copiaba descuadrado).
- **7.9** — un programado se puede pagar con un ahorro (fondo de pago): la
  cuota que se apartó el mes anterior no vuelve a bajar lo libre.
- **7.8** — el mes arranca solo: al abrir el Inicio (una vez al día) se crean
  los pagos programados del mes y, si falta, se copia el presupuesto anterior
  ajustado a los programados (lo que terminó sale, lo nuevo entra). Motivo: el
  1 de diciembre no apareció nada por confirmar y el periodo quedó sin
  presupuesto, porque ambas cosas dependían de botones.
- **Solidez (dic. 2026, rama `solidez`)** (backend y web, sin cambio de
  pantallas salvo el tema) — lo que hace falta publique o no en tiendas
  (plan-a-tope T1-T5, T7): CORS por lista blanca y sin credenciales;
  Swagger cerrado por defecto; freno por IP y por correo al login, al
  registro y a "olvidé mi contraseña"; los JWT se **revocan** al cambiar o
  recuperar la clave y al borrar la cuenta (auth V11, `token_version`); en el
  teléfono el token va al almacén cifrado (`expo-secure-store`); cabeceras de
  seguridad (CSP) en la web y en el gateway; el tema oscuro/claro sigue al
  sistema mientras la persona no elija uno. Plan para despertar RLS en la
  guía 03 §6.4 (no se hizo).
- **Limpieza y QA (dic. 2026, rama `limpieza-qa`)** (sin cambio de pantallas)
  — se retiró lo que quedaba sin uso (el compose viejo de `backend/`,
  `servo-core`, textos que hablaban de transferencias) y se arreglaron costuras:
  editar una compra con la tarjeta de la pareja o con una tarjeta borrada,
  pasar a ingreso un gasto pagado con ahorro o tarjeta, adelantar una cuota que
  se paga con un ahorro, que cambiar el día de un programado no resucite lo
  omitido, que editar un programado no le quite el ahorro que la lista no
  muestra, crear un segundo hogar, y que un token viejo guardado no impida
  volver a entrar. Lo que se encontró y no se tocó está en la guía 03 §9.
- **Integridad de ahorros (dic. 2026, rama `integridad-ahorros`)** (backend y
  un texto del front) — cuatro fallos confirmados: un ahorro sin movimientos ni
  meta en el mes desaparecía; borrar un depósito ya usado dejaba el ahorro en
  negativo; se podía borrar una categoría con programados activos; y borrar la
  cuenta borraba el ahorro privado con el que se pagaron gastos comunes, que
  pasaban a contar como gasto del sueldo. Decisiones 28–31. Pruebas:
  `LaIntegridadDeLosAhorrosTest` y `BorrarLaCuentaNoTocaAlOtroTest`
  ("Ana pagó gastos comunes con su ahorro privado").
- **Pagos de tarjeta visibles (dic. 2026, rama `feat/pagos-tarjeta-visibles`)**
  — el pago de una tarjeta se ve en Movimientos y en Deudas sin volverse
  movimiento ni sumar en ningún total. Decisión 32.

---

## 2. Lo que se retiró a propósito (no reintroducir sin pedirlo)

Todo se retiró en la **ola 7** (commit `354656c`) bajo una sola idea: **la app
debe ser simple; lo que el hogar no usaba estorbaba**. Las tablas viejas **no se
borraron** todavía (`V14__sin_cuentas_ni_repartos.sql` solo pone un valor por
defecto a `is_transfer`) para poder volver a la imagen anterior si hiciera
falta. No las borres ni las reutilices sin preguntar.

| Retirado | Qué era | Por qué se fue |
|---|---|---|
| **Cuentas** (ola 3.1) | Saldo por cuenta bancaria calculado de los movimientos, con apertura fechada | Obligaba a elegir cuenta en cada movimiento; al hogar le importa en qué se gasta, no en qué banco está. La idea de "saldo" sobrevive solo en los **ahorros**. |
| **Repartos / splits** (ola 3.2) | Repartir un gasto entre personas con balance neto y liquidación | El hogar comparte categorías comunes y "quién paga"; el reparto era una capa de contabilidad que no usaban. |
| **Sobres con arrastre** (ola 3.3) | Lo sobrante pasaba al mes siguiente; el sobregiro se descontaba del total | El presupuesto es por periodo; el arrastre confundía. Lo que queda es presupuesto por categoría + liberar plata del plan. |
| **Importar extracto CSV** (ola 3.4) | Vista previa, deduplicación, aprendizaje de categorías | No se usaba; anotar a mano con nota es lo que da información útil. |
| **Transferencias entre categorías** | Mover plata del bote común a otra categoría | Sobraban con el modelo de "Pagado con" y ahorros. |
| **Consolidado** | Pantalla de consolidado del hogar | Sustituido por el selector Hogar / persona en todas las pantallas. |
| **Ayuno** (`fasting-service`) | Segunda aplicación: ayuno, agua, logros | No se usaba. El servicio ya no está en `backend/`. La plataforma de módulos (ola 4) sigue permitiendo añadir aplicaciones, pero no lo resucites. |
| **Barra de 6 pestañas** (ola 6.1) | Navegación inferior | Reemplazada por Inicio estilo Monefy + menú lateral. |
| **Emojis como iconos** (ola 6.3/6.5) | — | Un solo dibujo SVG por categoría en toda la app. |

---

## 3. Decisiones de producto vigentes

1. **La app debe ser simple.**
   - *Por qué:* la usa un hogar a diario desde el celular; cada pantalla o
     campo de más es fricción para anotar. La ola 7 retiró todo lo no usado.
   - *Dónde:* commit `354656c`; `V14__sin_cuentas_ni_repartos.sql`. Antes de
     añadir una función, preguntar si de verdad hace falta.

2. **La nota del movimiento es muy importante.**
   - *Por qué:* es lo que dice *en qué* se gastó; la categoría sola no basta
     para revisar el mes. Por eso está siempre visible al anotar, va adelante
     (en negrita) en las listas y se puede buscar por ella.
   - *Dónde:* `frontend/src/screens/anotar/AnotarScreen.tsx` ("La nota siempre a
     la vista"); `frontend/src/screens/movimientos/MovimientosScreen.tsx`
     (render de la fila y buscador "por nota o categoría").

3. **Una compra con tarjeta es gasto cuando se compra; pagar la tarjeta no es
   gasto.**
   - *Por qué:* el gasto pertenece a la categoría y al mes en que se hizo (a N
     cuotas, cada cuota cuenta en su mes). Pagar la tarjeta solo salda; si
     contara, el gasto se contaría dos veces.
   - *Dónde:* `backend/budget-service/.../service/impl/DeudasService.java`
     (comentario de cabecera); `db/migration/comun/V15__tarjetas_y_cuotas.sql`
     (`card_id`, `card_paid`, `installment_*`, `purchase_id`).

4. **El pago de tarjeta acepta cualquier monto > 0 y ≤ lo debido a la fecha del
   pago** (no solo "todo hasta el corte"), con la fecha que se quiera.
   - *Por qué:* en la vida real se abona parcialmente o se paga en otra fecha.
     El pago salda las compras más viejas primero; lo que no alcanza a cubrir
     una compra completa queda como **abono** (`credit`) y baja la deuda. Las
     cuotas de meses que no han llegado a la fecha del pago no se pueden pagar
     todavía. Sin monto se paga todo lo debido a esa fecha; sin fecha, hoy.
   - *Dónde:* `DeudasService.pagarTarjeta(...)`;
     `V18__pagos_de_tarjeta.sql` (`oc_budget_card.credit`,
     `oc_budget_card_payment`); `frontend/src/screens/deudas/FormPagoTarjeta.tsx`.

5. **Deudas sin intereses ni tablas de amortización.**
   - *Por qué:* "la app no es el banco". Se ve cuántas cuotas van, cuántas
     faltan y cuánto falta; se puede adelantar una cuota.
   - *Dónde:* `DeudasService.java` (cabecera).

6. **Lo pagado con un ahorro sale en la dona por categoría, pero no cuenta
   contra el ingreso del periodo ni en el total rojo.**
   - *Por qué:* ese gasto sí ocurrió (la porción de su categoría lo muestra),
     pero la plata no salió del sueldo del periodo, salió del ahorro. El centro
     de la dona y el total de "Todos" en Movimientos dicen solo lo que salió de
     lo del periodo, y aparte "y X pagados con ahorros". Tampoco baja lo libre
     para gastar ni la quincena, y no se puede pagar con un ahorro más de lo
     que tiene.
   - *Dónde:* campo `funded_from_category_id` (`V13__gasto_pagado_con_el_ahorro.sql`);
     `EstadoDelPeriodoService.java` (`fromSavings`); `MovementServiceImpl.java`
     (`validarSaldoDelAhorro`); `frontend/src/screens/inicio/InicioScreen.tsx`
     (`gastosDelMes`); `frontend/src/components/molecules/DonaDeCategorias.tsx`
     (`conAhorros`); `MovimientosScreen.tsx` (`salidas` / `conAhorros`).

7. **Orden de categorías: de la que más gastó a la que menos; empates y vacías
   por orden alfabético.**
   - *Por qué:* lo importante arriba; el alfabético hace el orden estable.
     Aplica en la dona, en Movimientos (por categoría) y en Presupuesto (en la
     vista "Planeado" ordena por lo asignado).
   - *Dónde:* `DonaDeCategorias.tsx` (línea del `sort`);
     `MovimientosScreen.tsx`; `PresupuestoScreen.tsx` (`localeCompare(..., 'es')`).

8. **Inicio estilo Monefy, con gestos.**
   - *Por qué:* lo que el hogar quiere al abrir es ver en qué se fue la plata y
     anotar rápido. Dona con **todas** las categorías de gasto y ahorro
     alrededor (cada una con su línea y %), ingresos y gastos en el centro,
     recuadros de ingresos / por pagar / ahorros / deudas, "libre para gastar"
     abajo y dos botones. Tocar una categoría ofrece anotar, ver movimientos o
     presupuesto. Gestos: derecha = gasto, izquierda = ingreso, hacia arriba =
     Movimientos; en la dona, a los lados cambia el periodo. En web se le quitan
     esos gestos al navegador (si no, "derecha" es "página anterior").
   - *Dónde:* `frontend/src/screens/inicio/InicioScreen.tsx` (comentario de
     cabecera y `PanResponder`); `DonaDeCategorias.tsx`.

9. **La quincena resta lo realmente gastado.**
   - *Por qué:* antes decía "te sobra X" sin restar el mercado ni nada fuera de
     lo programado. Ahora resta lo pagado en la ventana (hasta hoy) que no es una
     fecha del plan, suma los ingresos sueltos, y la plata separada solo cuenta
     lo que falta. Lo pagado con ahorro no sale del sueldo; un sub-gasto ya lo
     cuenta su padre. Con un solo pago al mes se llama "mes de salario".
   - *Dónde:* `backend/budget-service/.../service/impl/PlanFinancieroService.java`
     (bloque "LO QUE DE VERDAD SE MOVIO", ola 7.3).

10. **Los ingresos programados son editables, porque el monto real puede
    variar.**
    - *Por qué:* un salario o una quincena programada genera un pendiente con el
      monto esperado, pero lo que llega puede ser distinto. Se edita el
      pendiente (monto, fecha) antes o al confirmarlo; editarlo **no** lo
      confirma, y editar el programado solo propaga a sus pendientes lo que
      cambió. Ingresos muestra esperado vs. recibido, e incluye los ingresos
      sueltos no programados.
    - *Dónde:* `frontend/src/screens/anotar/AnotarScreen.tsx` al editar (estado
      Ya pagado / Por pagar); `ScheduledMovementServiceImpl.java` ("solo se propaga
      lo que cambio"); `frontend/src/screens/ingresos/IngresosScreen.tsx`.

11. **Una sola fuente de cifras.**
    - *Por qué:* las pantallas llegaron a decir cifras distintas para la misma
      plata. Inicio y Presupuesto salen de `/v1/estado/periodo`; "Por pagar" del
      Inicio es la misma cifra que descuenta "Libre para gastar". La regla de
      qué suma vive solo en `Computables`.
    - *Dónde:* `EstadoDelPeriodoService.java`; `util/Computables.java`;
      comentarios en `InicioScreen.tsx`.

12. **Al entrar se ve lo propio, no el hogar.**
    - *Por qué:* cada persona abre la app en lo que paga y le toca; el hogar y
      la pareja están a un toque en el selector Hogar / persona, que comparten
      todas las pantallas. Nadie ve lo privado del otro.
    - *Dónde:* `frontend/src/contexts/AlcanceContext.tsx`; commit `b63e9e4`.

13. **Ahorros: meter plata a un ahorro es anotar en esa categoría (en verde), y
    el saldo se calcula, no se guarda.**
    - *Por qué:* mismo principio que el saldo de cuentas y el arrastre: un dato
      derivado guardado se desincroniza. Saldo = lo metido − lo pagado con él.
    - *Dónde:* `AnotarScreen.tsx` (comentario "Pagado con");
      `EstadoDelPeriodoService.java` (cálculo por ahorro).

14. **Liberar plata del plan sin tocar el presupuesto, y poder deshacerlo.**
    - *Por qué:* a veces lo programado (p. ej. el ahorro del mes) se usa para
      otra cosa; queda en lo libre y el cierre dice cuánto se cumplió y cuánto
      se liberó.
    - *Dónde:* `V12__plata_liberada.sql` (`released_amount`);
      `/v1/movements/unrelease/{id}`.

15. **La app no inventa datos.** Más de 5 ocurrencias atrasadas de un
    programado no se crean en silencio: se proponen. Lo de otro miembro solo se
    materializa hasta hoy.
    - *Dónde:* `util/CalendarioDeRecurrencias.java`,
      `ScheduledMovementServiceImpl.java`.

16. **Un pago de tarjeta o de una deuda que NO se registró en la app se anota
    como gasto normal, y está bien.**
    - *Por qué:* si las compras de esa tarjeta nunca se anotaron (deuda vieja,
      de antes de usar la app, o una tarjeta que no está registrada), pagarla
      es la única huella de ese gasto. Lo mismo con devolverle plata a alguien.
      Los usuarios lo confirmaron: "al final de cuentas fue pagar la tarjeta".
      **No los marques como duplicados ni los "corrijas".** La regla 3 solo
      aplica a tarjetas registradas en Deudas, cuyas compras se anotan con
      "Pagado con: tarjeta".
    - *Dónde:* son movimientos normales, en la categoría que el usuario eligió.

17. **Todo movimiento es editable porque la vida real no cuadra con el plan**
    (llega una extra en el sueldo, un recibo sube). Que un monto real difiera
    del programado no es un error.

18. **El mes arranca solo, pero lo borrado se respeta** (ola 7.8).
    - *Por qué:* los usuarios esperaban que los programados y el presupuesto
      "se cargaran solos"; dependían de botones que nadie presionaba.
    - *Cómo:* crear pendientes es idempotente y lo borrado no vuelve (§5.3 de
      reglas); la copia automática del presupuesto no pisa lo puesto ni repone
      una asignación borrada ese periodo, y se ajusta a los programados para no
      arrastrar cuotas que ya terminaron. No es el "arrastre" retirado: no lleva
      saldos de un mes a otro, solo repite el plan.
19. **"En tu cuenta" y "libre" son dos números distintos** (ola 7.12).
    - *Por qué:* el usuario comparaba lo libre con su banco y no cuadraba: lo
      libre ya descuenta lo que falta pagar y las bolsas.
    - *Cómo:* "en tu cuenta" solo cuenta lo que salió del banco. Una compra con
      tarjeta es gasto del mes al comprarla, pero sale del banco cuando se paga
      la tarjeta ("Pagar tarjeta"). No son cuentas bancarias (siguen
      retiradas): es un cálculo, no un saldo guardado.
20. **La plata por separar se ajusta por mes como excepción** (ola 7.13).
    - *Por qué:* "hubo fiesta" o "este mes no aplica" obligaban a editar el
      programado, que cambia todos los meses.
    - *Cómo:* una tabla de excepciones (no movimientos falsos: una bolsa no se
      paga). Cambiar el valor, incluido 0 ("no aplica"), mueve el presupuesto de
      ese mes; el mes siguiente vuelve solo. Se validó con la práctica de YNAB,
      EveryDollar y Copilot ("solo este mes"). Quién pone la plata es otra cosa y
      no toca el presupuesto (ola 7.14).
21. **Editar un movimiento es la misma pantalla que anotarlo** (dic. 2026).
    - *Por qué:* el dueño lo pidió: editar abría el formulario "clásico", con
      otro diseño, y crear usaba Anotar. Se retiró el clásico (y el chip "Más"
      que llevaba a él); la edición y el sub-gasto viven en Anotar sin perder
      nada de lo que hacía el clásico. No vuelvas a crear un formulario aparte.
    - *Dónde:* `frontend/src/screens/anotar/AnotarScreen.tsx` (parámetros
      `movement` y `parentMovement`).
22. **Nadie entra a un hogar sin aceptar** (dic. 2026, preparación para tiendas).
    - *Por qué:* invitar metía directamente a la persona en el hogar; en una
      app pública eso deja a un desconocido ver tus finanzas. Ahora la
      invitación (por correo o código) queda pendiente hasta que la persona
      acepta. Sigue valiendo "una persona = un hogar".
    - *Dónde:* `InvitacionesAlHogarService`, `HouseholdScreen`.
23. **El registro abierto, el correo y borrar la cuenta se encienden por
    instalación, y por defecto están apagados** (dic. 2026).
    - *Por qué:* la instalación de la familia no debe aceptar desconocidos ni
      depender de un SMTP; la instancia pública de las tiendas sí los necesita.
      La app pregunta `/v1/auth/capacidades` y solo muestra lo que funciona.
      Ojo: antes el registro estaba abierto siempre; tras desplegar queda
      cerrado salvo `REGISTRO_ABIERTO=true`.
24. **Borrar la cuenta no le quita nada a la otra persona del hogar** (dic. 2026).
    - *Por qué:* Google Play y App Store exigen borrar la cuenta desde la app,
      pero en un hogar compartido lo común es de los dos. Lo propio se borra,
      lo común pasa a quien se queda, y la cuenta se anonimiza (no se borra la
      fila) para no romper referencias. Doble confirmación: contraseña y
      `BORRAR`. Reglas en la guía 02 (§9.3).
25. **El token dura 10 días, pero ya se puede revocar** (dic. 2026).
    - *Por qué:* la app se usa como web en el celular y casi a diario; un
      token corto exige renovación silenciosa (refresh token guardado en el
      navegador), que en la web vuelve a dejar un secreto de larga vida en
      `localStorage` y añade otra pieza que puede fallar y sacar a la familia
      de la app. Lo que faltaba de verdad era **poder anularlo**: ahora
      cambiar o recuperar la contraseña y borrar o desactivar la cuenta suben
      `token_version` y todos los tokens anteriores reciben 401 (auth al
      instante; budget a más tardar en 1 minuto). Si algún día se quiere
      acortar, `EXP_TIME` lo cambia sin código y el siguiente paso sería el
      refresh token rotativo del plan-a-tope (T2).
    - *Ojo:* cambiar la contraseña cierra **también** la sesión desde la que
      se cambió (hay que volver a entrar con la nueva). Hoy la app no tiene
      pantalla para cambiarla; solo la API.
    - *Dónde:* `SesionesVigentes`, `VigenciaDeSesionesHttp`, `User.revocarSesiones`.
26. **Seguro por defecto, sin romper la instalación de la familia** (dic. 2026).
    - *Por qué:* el repo es público y la misma imagen sirve para la casa y
      para una instancia pública. Los valores por defecto cierran lo que no
      hace falta (Swagger, CORS a cualquiera, registro sin freno) pero dejan
      funcionando lo de hoy: CORS acepta `localhost` y `*.ts.net` (la web de
      la casa por Tailscale) sin escribir el nombre de la máquina en el repo.
      La instancia pública fija sus valores en su `.env` (`CORS_ORIGENES`,
      `FRENO_*`). Variables en la guía 03 §1.3 y §2.1.
27. **El tema sigue al sistema hasta que la persona elige** (dic. 2026).
    - *Por qué:* la app ya tenía tema claro y oscuro con un interruptor en
      Ajustes, pero arrancaba siempre oscura. Ahora, sin elección guardada,
      usa el del teléfono (o del navegador); en cuanto se toca el interruptor
      manda esa elección, como antes. Quien ya lo había cambiado no nota nada.
    - *Dónde:* `ThemeContext`, `app.json` (`userInterfaceStyle: automatic`).
28. **Un ahorro es una cuenta que no desaparece** (dic. 2026).
    - *Por qué:* como un bolsillo o "pot" de cualquier app de finanzas, su saldo
      se arrastra de un mes a otro. Un mes sin depósitos, retiros ni meta lo
      hacía desaparecer de Ahorros, del total ahorrado y de "Pagado con".
    - *Cómo:* mientras exista (tenga un programado de ahorro), sale con su saldo
      en todos los periodos. Un mes **sin meta** tiene el estado `SIN_META`: no
      cuenta como meta cumplida ni incumplida en el cierre (antes contaba como
      "cumplida"); las metas que sí hay se cuentan igual que antes.
    - *Dónde:* `EstadoDelPeriodoService.calcular` (`ahorrosQueSiempreSeVen`,
      `SIN_META`); `frontend/src/utils/estadoTextos.ts`. Guía 02 §6.1.
29. **Un depósito ya usado no se borra ni se baja** (dic. 2026).
    - *Por qué:* el saldo de un ahorro solo se protegía al retirar; borrar el
      depósito después dejaba el ahorro en negativo. Como en un banco: no se
      anula un ingreso con el que ya se pagó algo sin antes reversar ese pago.
    - *Cómo:* borrar, bajar, mover de categoría o volver pendiente un depósito
      se rechaza si el saldo de quien lo hizo quedaría negativo, con el mensaje
      "No se puede borrar este depósito: ya se usó parte de ese dinero…". Es la
      misma cuenta que valida los retiros (`saldoDe`), no una segunda.
    - *Dónde:* `MovementServiceImpl.validarQueElDepositoNoSeHayaUsado`. Guía 02
      §2.4 y §2.7.
30. **Una categoría con programados activos no se borra** (dic. 2026).
    - *Por qué:* el borrado de categorías es lógico y ya se impedía con
      movimientos activos, pero no con programados: el mes siguiente sus
      pendientes nacían en una categoría borrada y no se podían editar.
    - *Cómo:* se rechaza mientras tenga programados activos en ella o que se
      paguen con ella (como ahorro), diciendo cuántos y que se muevan a otra
      categoría o se borren primero. Lo histórico no se toca.
    - *Dónde:* `CategoryServiceImpl.delete`. Guía 02 §3.
31. **Borrar la cuenta no reescribe la historia del hogar** (dic. 2026).
    - *Por qué:* como en Splitwise o YNAB cuando un miembro sale, lo compartido
      se conserva intacto. Al borrar la cuenta se borraba el ahorro privado con
      el que se habían pagado gastos comunes, y esos gastos pasaban a contar
      como gasto del sueldo del hogar.
    - *Cómo:* ese ahorro queda **archivado** (inactivo, sin nombre ni
      descripción) mientras gastos conservados lo referencien; el estado del
      periodo cuenta como "pagado con ahorro" todo movimiento que lo diga,
      aunque su ahorro esté archivado. Lo que **faltaba** pagar con él pasa a
      pagarse con lo del mes. El resto de lo privado se borra como antes, y
      borrar la cuenta sigue siendo siempre posible (requisito de tiendas).
    - *Dónde:* `BorradoDeDatosService`, `EstadoDelPeriodoService.calcular`.
      Guía 02 §6.3 y §9.3.

32. **El pago de tarjeta se ve, pero no es un movimiento** (dic. 2026).
    - *Por qué:* "hice un pago de la tarjeta y no veo ningún registro". El pago
      se guardaba, pero solo se veía como "Último pago" dentro de la tarjeta.
      Volverlo un gasto contaría dos veces la compra (decisión 3).
    - *Cómo:* `/v1/cards/payments` lista los pagos de quien pide (solo el
      dueño, como el "Último pago"). Movimientos los pinta en la vista por
      fecha como fila gris "Pago a <tarjeta>", sin signo y **fuera de todo
      total** (ni gastos, ni neto del día, ni dona, ni libre, ni Excel), como lo
      pagado con ahorro se dice aparte (decisión 6). Deudas muestra el
      historial "Pagos" de cada tarjeta. "En tu cuenta" lo sigue restando como
      antes (decisión 19). Sin migración: la tabla y su RLS ya existían (V18/V19).
    - *Dónde:* `DeudasService.misPagos`; `MovimientosScreen.tsx`
      (`pagosVisibles`, `filaPago`); `DeudasScreen.tsx` (`pagosDeEsta`).
      Pruebas: `LosPagosDeTarjetaSeVenTest`, `PagosDeTarjeta.test.tsx`.

Además siguen vigentes las invariantes técnicas de las olas 1–4 (identidad del
token, "no existe" en vez de "no puedes", Flyway con `validate`, guardarraíles de
accesibilidad, contraste y tamaño de texto). Están en
`documentación/invariantes.md` (ver sección 4 sobre su vigencia).

---

## 4. Inventario de documentos viejos

**Regla general:** la documentación de este repo se ha quedado atrás varias
veces. Ante la duda, manda el código y el `git log`.

### `documentación/`

| Documento | Estado |
|---|---|
| `enunciado-detallado.md` | **Histórico.** Alcance original de marzo; él mismo lo declara. |
| `auditoria-y-plan-de-estabilizacion.md` | **Histórico.** Plan de olas 1–3 de agosto; su ola 3 (cuentas, repartos, sobres, CSV) se retiró en la ola 7. La sección "lo que NO hay que hacer" sigue siendo buena lectura. |
| `invariantes.md` | **Parcialmente vigente.** Las reglas de identidad, propiedad, cifras y migraciones siguen; menciona ayuno, cuentas y reparto, que ya no existen. |
| `entidades-y-relaciones.md` | **Desactualizado.** Escrito en agosto (11 entidades, incluye ayuno); no tiene tarjetas, pagos de tarjeta, ahorros ni campos de olas 5–7. |
| `ola-4-plataforma-y-permisos.md` | **Vigente como diseño** de roles/módulos/permisos; las referencias al ayuno son históricas. |
| `como-anadir-una-aplicacion.md` | **Vigente** en el mecanismo (módulos y páginas); el ejemplo del ayuno ya no aplica. |
| `puntos-futuros.md` | **Parcialmente vigente.** Puntos 1, 2, 3 y 8 cerrados en la ola 4; los demás (offline, notificaciones, PDF, multi-moneda) siguen abiertos y no decididos. |
| `taller-calidad-sonarqube.md` | **Histórico.** Entregable universitario de junio. |
| `cobertura-tests-changelog.md` | **Histórico.** Cobertura de junio; cifras y puertos muy superados. |
| `api/*.json` | **Parcialmente vigente.** Spec OpenAPI generada de auth y budget (la de `fasting-service` ya se retiró). Regenerar antes de fiarse (hay prueba que la compara). |
| `pruebas/00`–`07` | **Históricos.** Métricas y suites de abril (438 pruebas); `07-como-ejecutar.md` aún orienta en los comandos básicos. |
| `pruebas/plan-adversarial-financiero.md` | **Parcialmente vigente.** Método y suite de la ola 6.1 siguen; varios escenarios hablan de cuentas y repartos, ya retirados. |

### `seguimiento/`

| Documento | Estado |
|---|---|
| `plan-maestro.md` | **Histórico.** Fases 0–11 de marzo; su "qué queda por hacer" remite a la ola 3, ya superada y en buena parte retirada. |
| `bitacora.md` | **Histórico hasta la ola 4** (última parte: 2026-09-04; el encabezado dice 2026-08-11). Las olas 5–7 solo están en los mensajes de commit y en este documento. |
