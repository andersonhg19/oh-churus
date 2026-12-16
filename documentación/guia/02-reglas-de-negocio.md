# 02 — Reglas de negocio de budget-service

> Guía para quien va a tocar el backend sin conocer el proyecto. Todo lo de aquí
> se sacó **leyendo el código** de `backend/budget-service/src/main` (no de los
> documentos viejos de `documentación/` y `seguimiento/`, que están
> desactualizados: cuentas, repartos/splits, transferencias, importación y
> "sobres con arrastre" ya **no existen en el código**, aunque algunas tablas y
> columnas sigan en la base, ver V14).
>
> Convención de rutas: `BS/` = `backend/budget-service/src/main/java/com/ohchurus/budget/`,
> `MIG/` = `backend/budget-service/src/main/resources/db/migration/`,
> `FE/` = `frontend/src/`.
>
> Los montos de los ejemplos son inventados.

---

## 0. Mapa rápido

| Concepto | Entidad / tabla | Servicio que manda | Endpoint base |
|---|---|---|---|
| Movimiento (gasto o ingreso real o pendiente) | `BS/entity/Movement.java` / `oc_budget_movement` | `BS/service/impl/MovementServiceImpl.java` | `/v1/movements` |
| Categoría | `BS/entity/Category.java` / `oc_budget_category` | `BS/service/impl/CategoryServiceImpl.java` | `/v1/categories` |
| Asignación de presupuesto | `BS/entity/BudgetAllocation.java` / `oc_budget_allocation` | `BS/service/impl/BudgetAllocationServiceImpl.java` | `/v1/budget-allocation` |
| Programado (recurrencia) | `BS/entity/ScheduledMovement.java` / `oc_budget_scheduled_movement` | `BS/service/impl/ScheduledMovementServiceImpl.java` | `/v1/scheduled` |
| Tarjeta de crédito | `BS/entity/Card.java` / `oc_budget_card` | `BS/service/impl/DeudasService.java` | `/v1/cards` |
| Pago de tarjeta | `BS/entity/CardPayment.java` / `oc_budget_card_payment` | `DeudasService.pagarTarjeta`, `misPagos` | `/v1/cards/pay/{id}`, `/v1/cards/payments` |
| Deudas (tarjetas + cuotas) | — (calculado) | `DeudasService.deudas` | `/v1/debts` |
| Hogar y miembros | `Household`, `HouseholdMember` | `BS/service/impl/HouseholdServiceImpl.java` | `/v1/household` |
| **Estado del periodo** (todas las cifras) | — (calculado) | `BS/service/impl/EstadoDelPeriodoService.java` | `/v1/estado/periodo`, `/v1/estado/historial` |
| Plan / quincena / calendario / proyección | — (calculado) | `BS/service/impl/PlanFinancieroService.java` | `/v1/plan/*` |
| Pendientes (lista) | — | `BS/service/impl/DashboardServiceImpl.java` | `/v1/dashboard/pending` |
| Excel | — | `BS/service/impl/ExcelExportService.java` | `/v1/export/excel` |

Principio que se repite en todo el código: **nada derivado se guarda**. El plan,
el saldo de un ahorro, lo que se debe en una tarjeta y "lo libre" se calculan
cada vez desde movimientos y programados (comentario de cabecera de
`PlanFinancieroService` y de `Card`). No crees tablas de totales.

Todos los endpoints son `POST`, y **la identidad sale siempre del token**
(`SecurityUtils.getAuthenticatedUserId()`), nunca del cuerpo (ver §9).

---

## 1. El periodo de presupuesto

- **Qué:** un "mes" que empieza el día de corte del usuario (`budgetStartDay`, 1–31,
  vive en el perfil de auth-service y el front lo manda en cada petición).
- **Cómo:** `BS/util/PeriodUtils.java`
  - `getStartOfPeriod(corte, fecha)`: el día `min(corte, largo del mes)` del mes de
    la fecha; si la fecha es anterior, el del mes anterior.
  - `getEndOfPeriod(corte, inicio)`: día `min(corte, largo del mes siguiente)` del
    mes siguiente, menos 1 día.
- Si el corte no llega, se usa 1 (`DashboardController.corte`, `EstadoDelPeriodoService.estado`).
  `EstadoDelPeriodoService.estado/historial` rechazan cortes fuera de 1..31.
- **Excepción importante:** la **quincena** (§7) NO usa el día de corte; usa las
  fechas de pago de los ingresos programados.
- **Cerrado:** un periodo está "cerrado" si `fin < hoy` (`EstadoDelPeriodoService.calcular`,
  variable `cerrado`). No hay acción de "cerrar mes": el cierre es solo mirar un
  periodo pasado (`/v1/estado/historial`, máximo 12 periodos).

---

## 2. Movimientos

Entidad `BS/entity/Movement.java`. Lógica en `BS/service/impl/MovementServiceImpl.java`.

### 2.1 Campos y su significado

| Campo | Significado |
|---|---|
| `userId` | Dueño **y pagador**. Lo pone el token al crear y no cambia al editar (`updateMovement`, comentario "El dueno NUNCA cambia"). Excepción: `reasignarPagador` (§2.6) y `realinearOcurrencias` (§5.5). |
| `categoryId` | Obligatorio. Su `type` (INCOME/EXPENSE) decide si es ingreso o gasto. **No hay tipo en el movimiento.** |
| `date` | Fecha. Validada entre 2000-01-01 y hoy+5 años (`validarFechaYMonto`). |
| `amount` | > 0 en el DTO (`MovementSaveDTO`, `@DecimalMin 0.01`), máx. 100.000.000.000. En BD se permite 0 (pendiente de programado sin importe, `MIG/postgresql/V2__invariantes.sql` §4). |
| `description` | La **nota** (máx. 255). Es lo que el front muestra delante en Movimientos. |
| `confirmed` | `true` = pagado/recibido. `false` = **pendiente** (por pagar / por recibir). Al crear, nulo ⇒ `true`; al editar, nulo ⇒ no se toca. |
| `active` | Borrado lógico. `false` = no existe para ninguna suma. |
| `parentMovementId` | Sub-gasto (hijo) de otro movimiento. |
| `scheduledMovementId` + `periodStart` | Viene de un programado; `periodStart` es la **clave de la ocurrencia** (§5.3). |
| `releasedAmount` | Plata liberada de un pendiente del plan (§5.6). |
| `fundedFromCategoryId` | Pagado con un ahorro (§6). |
| `cardId`, `cardPaid`, `installmentNumber`, `installmentTotal`, `purchaseId` | Tarjeta y cuotas (§8). |

**Medio de pago:** no hay campo "efectivo". El medio se deduce:
`cardId != null` ⇒ tarjeta; `fundedFromCategoryId != null` ⇒ ahorro; ninguno ⇒
"fondos del mes" (efectivo/débito). Ahorro y tarjeta son excluyentes
(`validarTarjeta`: "Se paga con el ahorro o con la tarjeta, no con los dos").
El texto que ve el usuario lo arma el front en `FE/utils/medioDePago.ts` (`comoSePago`).

En el DTO, `0` en `fundedFromCategoryId` o `cardId` significa "quitarlo" y nulo
"no lo dije" (`MovementServiceImpl.origen`, `idONulo`).

### 2.2 Qué cuenta en una suma: `Computables`

`BS/util/Computables.java` es **la única definición** de "este movimiento suma":

```java
suma(m) = m != null && m.active != false && m.parentMovementId == null
```

- Lo borrado no existe.
- **El hijo es detalle del padre, nunca un gasto aparte** (si desglosas el mercado en
  tres líneas, gastaste el total del mercado, no el total más las tres líneas).
- `importe(m)` trata `amount` nulo como 0; `total(col)` suma los que computan.

Lo usan `EstadoDelPeriodoService.calcular`, `saldoDelAhorro`,
`PlanFinancieroService.ventana` y `MovementServiceImpl.validarSaldoDelAhorro`.
**Si cambias la regla, cámbiala aquí.** Ojo: no todos los sitios la usan (ver §12).

Confirmado/no confirmado **no** está en `Computables`: cada cálculo elige
(`real` = confirmados, `comprometido` = pendientes).

### 2.3 Sub-gastos (padre/hijo)

`MovementServiceImpl.createMovement`:
- El padre debe existir, estar activo y ser visible para mí.
- Profundidad máxima 3 niveles (padre → hijo → nieto); un cuarto nivel da 400.
- **El hijo hereda la categoría del padre** (se sobreescribe la del DTO).
- Un sub-gasto no se puede dividir en cuotas.
- `getChildren(parentId)` devuelve `childrenTotal`, `remaining = padre − hijos` y
  `executionPct`. Que los hijos no cuadren con el padre está permitido.

### 2.4 Validaciones al crear/editar

`createMovement` / `updateMovement`, en este orden:
1. La categoría tiene que existir y ser visible (`ControlAcceso.puedeVerCategoria`), si no 404 "Category not found".
2. Fecha y monto en rango (`validarFechaYMonto`).
3. Si trae `scheduledMovementId`, el programado debe ser visible (`validarProgramado`).
4. Ahorro de origen válido (`validarOrigen`) y con saldo suficiente (`validarSaldoDelAhorro`).
   Al editar, si el retiro del mismo ahorro **sigue igual o baja**, no se vuelve a
   exigir saldo (así se corrige la nota de un gasto común pagado con un ahorro
   archivado, §9.3).
5. Tarjeta válida (`validarTarjeta`): **mía**, activa, y la categoría debe ser EXPENSE.
   Al editar, la tarjeta o el ahorro que el movimiento **ya tenía** no se vuelven a
   exigir como míos ni activos (la pareja corrige la nota de una compra hecha con mi
   tarjeta, o edito una compra de una tarjeta ya borrada); ponerle uno **nuevo** sí.
6. Al editar: no se puede mover un gasto de la pareja a **mi** categoría privada (404).
7. Al editar: no se cambian las cuotas (400 "borra la compra y anótala de nuevo").
8. Al editar: `scheduledMovementId` nulo no desengancha (solo se cambia si llega valor).
9. Al editar un **depósito** (gasto confirmado en una categoría con la que ya se
   pagó algo): bajarlo, moverlo de categoría o volverlo pendiente no puede dejar
   ese ahorro en negativo (`validarQueElDepositoNoSeHayaUsado`, dic. 2026). 400
   "No se puede bajar este depósito: ya se usó parte de ese dinero…".

Errores: cualquier excepción ⇒ `Transacciones.revertir()` + `ResultDTO(false, ..., 500)`.
Esto es necesario porque atrapar una excepción dentro de `@Transactional` no
revierte (`BS/util/Transacciones.java`).

### 2.5 Confirmar

- `confirmWithAmount(id, monto)`: pone `confirmed = true`; si llega monto distinto
  lo reemplaza; monto ≤ 0 ⇒ 400 (antes se ignoraba en silencio).
- `confirmarVarios(ids, montos)` (`/confirm-batch`): **todo o nada**. Valida todo
  antes de escribir (ids duplicados, ajenos, montos ≤ 0); salta los ya confirmados;
  si uno falla, revierte. Devuelve `confirmed` y `total` del lote.
- Si el pendiente se paga con un ahorro (`fundedFromCategoryId`), confirmar
  **valida el saldo de ese ahorro** (§6.3) antes de tocar nada; en lote, cada
  confirmación ya ve lo que sacó la anterior (auditoría 2026-12-05).

### 2.6 Reasignar quién paga un pendiente

`reasignarPagador(id, nuevoPagador)` (`/reassign/{id}`): cambia `userId` del
movimiento. Solo pendientes (`confirmed=false`), solo en categorías **compartidas**,
y el nuevo pagador debe ser del hogar (`companerosDeHogar`). Es "esta vez lo paga
el otro"; el cambio permanente se hace en el programado (`payerUserId`).

### 2.7 Borrar

`delete(id)`: borrado lógico (`active=false`). Si es una compra a cuotas
(`purchaseId`), **se borran todas las cuotas**. Borrar un pendiente de un
programado significa "omite esta ocurrencia": no se regenera (§5.3).

**Un depósito ya usado no se borra** (dic. 2026): si borrar un gasto confirmado
dejaría en negativo el saldo de quien lo hizo en esa categoría (porque ya pagó
cosas "con" ese ahorro), responde 400 "No se puede borrar este depósito: ya se
usó parte de ese dinero. Borra primero los gastos o retiros pagados con este
ahorro." Es la misma cuenta de `validarSaldoDelAhorro` (`saldoDe`: lo que esa
persona metió menos lo que pagó con él, todas las fechas), mirada del lado del
depósito. Si con esa categoría nunca se pagó nada, no hay nada que validar.

### 2.8 Listar

- `getAll` (`/all`): paginado por fecha desc. Con hogar usa
  `MovementRepository.findAllWithFiltersAndHousehold`: **mis movimientos + todos
  los de categorías de mis hogares**. El filtro por alcance (HOGAR/PERSONA) lo
  hace el front.
- `getByPeriod` (`/by-period`): igual pero sin paginar.
- Ninguno filtra sub-gastos: eso lo hace el que suma.

---

## 3. Categorías

`BS/entity/Category.java`, `BS/service/impl/CategoryServiceImpl.java`.

- **Tipos:** solo `INCOME` y `EXPENSE` (`BS/enums/CategoryType.java`). **No existe
  un tipo SAVING.** Una categoría "de ahorro" es una EXPENSE cuyos programados son
  de clase `SAVING` (§6.1).
- **Personal vs del hogar:** `householdId == null` ⇒ personal (solo la ve su dueño);
  `householdId != null` ⇒ compartida con todo el hogar. Solo se puede compartir con
  un hogar del que se es miembro (403).
- **Jerarquía:** `parentId`, máximo 3 niveles (`MAX_DEPTH`), sin ciclos (`getDepth`).
- **Nombre único** por dueño y nivel, comparando sin mayúsculas, tildes ni espacios
  extra, contra las propias **y las del hogar** (`yaExisteParecida`, `normalizar`).
- **Borrar:** lógico (`active=false`; los movimientos no se tocan); prohibido si
  tiene hijas activas, movimientos activos (pagados o pendientes) **o programados
  activos** en ella o que se pagan con ella (`fundedFromCategoryId`). En ese último
  caso responde 400 "No se puede borrar esta categoría: tiene N programados
  activos. Muévelos a otra categoría o bórralos primero en Programados." (dic.
  2026; antes se borraba y el mes siguiente sus pendientes nacían sin categoría y
  no se podían editar). El formulario de categoría muestra el mensaje del servidor.
- **Árbol:** `getTree` — si el padre no es visible, el hijo sube a raíz (pasaba al
  salir de un hogar).
- `reimbursable`: se guarda y se edita, pero **ningún cálculo lo usa hoy** (era
  del arrastre de sobres, que ya no existe).

### 3.1 Modo PERSONA vs HOGAR (alcance)

El "modo" no es de la categoría, es de la **consulta**:
`EstadoDelPeriodoService.Alcance.de(tipo, persona, yo)`.

| Alcance | Qué entra |
|---|---|
| `HOGAR` (o tipo nulo) | Solo lo de **categorías compartidas** (de cualquiera del hogar). |
| `PERSONA` (persona nula ⇒ yo) | Lo que **esa persona paga** (movimientos con su `userId`, programados con ella como pagador), en categorías que **yo** veo. De otra persona, solo lo compartido. |

Pedir PERSONA de alguien que no es del hogar ⇒ 400. El front arranca en PERSONA
(yo) y el selector vive en `FE/contexts/AlcanceContext.tsx`.

---

## 4. Presupuesto (asignaciones)

`BS/service/impl/BudgetAllocationServiceImpl.java`.

- Una asignación = (categoría, periodo) → monto. **Upsert**: si ya existe una activa
  para esa categoría y `periodStart`, se actualiza (`save`). Índice único parcial
  `ux_asignacion_viva_categoria_periodo` (`MIG/postgresql/V2__invariantes.sql`).
- Solo sobre categorías visibles. `householdId` se copia de la categoría.
- `list`: oculta asignaciones de categorías INCOME y de categorías que hoy son
  privadas de otro (`visibles`): **manda cómo está la categoría HOY**.
- `copiarDelAnterior` (`/copy-previous`): copia las del periodo anterior **solo a
  categorías sin asignación** en el actual, conservando el dueño original.
  - **Ajustada a los programados (ola 7.8):** monto = anterior + lo que suman los
    programados de la categoría en este periodo − lo que sumaban en el anterior
    (`PresupuestoDeProgramados`, con el monto del programado, no lo pagado). Lo
    que terminó (el Éxito) sale, lo nuevo (el aseo) entra, el margen puesto a mano
    queda. Un programado **borrado** cuenta en el anterior por sus pagos
    confirmados. Si da 0 o menos, no se crea.
  - `automatic=true` es la copia que hace la app sola: además **no repone** una
    categoría cuya asignación se borró este periodo (borrar = "este mes no").
- **El presupuesto sigue al programado (ola 7.10):** crear, editar o borrar un
  programado con `budgetStartDay` (el front lo manda; en borrar va como parámetro)
  mueve la asignación **del periodo actual** de cada categoría tocada por la
  diferencia de lo que suman sus programados (`PresupuestoQueSigueAlPlan`). Sin
  asignación no se crea ninguna; nunca baja de cero; sin día de corte no actúa.
  Así la copia del mes siguiente no sale descuadrada.
- **El mes arranca solo (ola 7.8):** la primera vez al día que se abre el Inicio,
  el front (`FE/services/prepararElMes.ts`) llama `generate-pending` y
  `copy-previous` con `automatic=true`, antes de traer las cifras. Si falla, el
  Inicio sigue.
- `delete`: lógico.
- El campo `status` y el "cierre automático" ya no existen (comentario en `BudgetAllocation`, V7).

**Si una categoría no tiene asignación**, el estado del periodo usa como
presupuesto lo planeado en sus programados del periodo (`planDeLineas`, §10).

---

## 5. Programados (recurrencias)

`BS/entity/ScheduledMovement.java`, `BS/service/impl/ScheduledMovementServiceImpl.java`,
`BS/util/CalendarioDeRecurrencias.java`.

### 5.1 Campos

| Campo | Regla |
|---|---|
| `frequency` | `DAILY, WEEKLY, BIWEEKLY, MONTHLY, BIMONTHLY, QUARTERLY, SEMIANNUAL, ANNUAL`. |
| `startDate` | El **ancla**. Obligatoria. |
| `durationMonths` → `endDate` | `endDate = startDate + n meses − 1 día` (`calculateEndDate`). Duración ≤ 0 ⇒ 400. Sin duración = no termina. |
| `dayOfMonth` | Día fijo para mensual y más espaciados; si falta, el día del ancla. Recortado al último día del mes. |
| `weekOfMonth` + `dayOfWeek` | "El tercer viernes" (ISO, lunes=1). Van los dos o ninguno (400). Mandan sobre `dayOfMonth`. Ordinal 5 = "el último". |
| `weekendPolicy` | `KEEP` (defecto, nulo = KEEP), `PREVIOUS_BUSINESS_DAY` (viernes antes), `NEXT_BUSINESS_DAY` (lunes después). |
| `payerUserId` | Quién paga. Nulo ⇒ quien lo creó (`pagadorDe`). Debe ser del hogar; en categoría privada solo puede ser su dueño (`pagadorInvalido`). |
| `kind` | `PAYMENT` (defecto, nulo = PAYMENT), `DEDUCTION`, `SAVING`, `PROVISION` (`BS/enums/ScheduledKind.java`, `MIG/comun/V10__...sql`). |
| `notes` | Supuestos sin confirmar. En edición, nulo = no tocar; texto vacío = borrar. |
| `fundedFromCategoryId` | **Ola 7.9, fondo de pago:** el ahorro con el que se paga (V21). Solo en un `PAYMENT` de gasto, con un ahorro visible distinto de su categoría. Sus pendientes nacen "Pagado con" ese ahorro y, al cambiarlo, se propaga a los sin confirmar. En el estado y en la quincena **no cuenta** como presupuesto, "por pagar" ni gasto del mes (`fromSavingsItems`); su pago real cuenta como retiro del ahorro. En edición, nulo = no tocar; 0 = quitarlo. Caso real: Samy aparta en las quincenas del mes N y paga la cuota del crédito el 1 del mes N+1. |

### 5.2 Las cuatro clases (`kind`)

| Clase | ¿Genera pendiente? | En el plan / estado |
|---|---|---|
| `PAYMENT` | Sí | Obligación con fecha ("factura"). |
| `DEDUCTION` | Sí | Descuento de nómina: en la quincena **resta del ingreso** (`netIncome`); no cuenta como factura ni como vencida, no genera alertas. |
| `SAVING` | Sí | Ahorro: sale pero no es consumo. Marca la categoría como de ahorro. |
| `PROVISION` | **No** | "Bolsa": plata separada (mercado). Lo real se anota al comprar y se descuenta de la bolsa. |

El **salario** no es especial: es un programado en una categoría `INCOME`
(típicamente `MONTHLY` o con patrón "tercer viernes"). Sus fechas definen la quincena (§7).

### 5.3 Calendario e idempotencia

`CalendarioDeRecurrencias.ocurrenciasHasta(programado, hasta)`:
- La ocurrencia n se calcula **siempre desde el ancla** (`ancla + n periodos`), nunca
  "la anterior + 1". Así el 31 vuelve a ser 31 después de febrero, y DAILY/WEEKLY/BIWEEKLY
  generan de verdad varias por mes.
- Tope de 4000 ocurrencias por enumeración (`TOPE_DE_ENUMERACION`).
- Cada ocurrencia tiene tres fechas: **canónica** (del ancla), **fecha** (tras la
  política de fin de semana, es la que se graba) y **clave**.
- **Clave** (`claveDeLaOcurrencia`): para DAILY/WEEKLY/BIWEEKLY es la fecha canónica;
  para mensual o más espaciado es **el día 1 del mes** de la canónica. Se graba en
  `Movement.periodStart`. Así, mover el cobro del 5 al 25 no genera un segundo
  cobro ese mes, y mover la fecha de un pendiente no lo regenera.
- Índice único `ux_movement_ocurrencia (scheduled_movement_id, period_start)`
  (`MIG/postgresql/V11__una_ocurrencia_un_movimiento.sql`): si dos personas
  refrescan a la vez, la segunda inserción falla.
- Filas viejas sin `periodStart` se reconocen por su fecha dentro de la ventana de
  la clave (`cubiertaPorUnaFilaVieja`, `ventanaDeLaClave`).

### 5.4 Generar pendientes

`ScheduledMovementServiceImpl.generatePending(userId, corte)` (`/v1/scheduled/generate-pending`),
transacción propia (`REQUIRES_NEW`):

1. Lee programados visibles (míos + de categorías del hogar).
2. Salta `PROVISION` y los que terminaron antes del periodo actual.
3. Hasta dónde: **lo mío hasta el fin de mi periodo; lo de otro solo hasta hoy**
   (no se inventan pendientes futuros con el calendario de otra persona).
4. Faltantes = ocurrencias cuya clave no existe en **ningún** movimiento del
   programado, **vivo o borrado** (borrar = omitir).
5. Si hay más de 5 atrasadas (`TOPE_DE_MATERIALIZACION`), **no crea ninguna** de
   ese programado: las devuelve como `proposals` (máx. 50 por programado) y
   `needsReview=true`. Se aceptan con `/v1/scheduled/materialize`, que revalida
   cada clave contra el calendario (`buscarPorClave`) y salta las existentes.
6. `crearPendiente`: `userId = pagadorDe(programado)`, `amount = programado.amount`
   (o 0), `description = name`, `confirmed=false`, `periodStart = clave`.

Lo llaman el Inicio una vez al día (`FE/services/prepararElMes.ts`, §4) y el botón
de `FE/screens/scheduled/ScheduledScreen.tsx`. Las
pantallas de Inicio/Presupuesto no lo necesitan para sus cifras porque el estado
cuenta las ocurrencias no generadas como `PREVISTO` (§10).

### 5.5 Editar un programado

`updateScheduled` → `realinearOcurrencias(p, cambioElCalendario, corte, antes)`:
- El dueño (`userId`) nunca cambia.
- **Se valida todo antes de tocar la entidad** (responsable, ahorro de origen):
  un 400 no guarda nada. Antes un error después de los `set` igual guardaba el
  monto y el calendario nuevos (auditoría 2026-12-05).
- **Si ahora es PROVISION:** se **borran físicamente** (`deleteAll`) sus pendientes sin confirmar.
- **Si cambió el calendario** (frecuencia, fechas, día, patrón, política):
  - Pendientes sin confirmar de hoy en adelante y sin liberar ⇒ `deleteAll` (borrado
    físico, para que el siguiente refresco los genere con el calendario nuevo).
  - Lo demás (confirmado, atrasado, omitido, liberado) se **re-clava** a la
    ocurrencia nueva del mismo periodo de presupuesto, la más cercana, sin repetir.
    Lo que no tiene pareja queda con `periodStart = null`.
- **Si no cambió el calendario:** solo lo que cambió (importe, categoría, nombre,
  pagador) pasa a los pendientes sin confirmar. Tocar solo la nota no pisa un
  pendiente corregido a mano.

### 5.6 Liberar plata de un pendiente

`MovementServiceImpl.liberar(id, monto)` (`/release/{id}`) y `deshacerLiberacion`
(`/unrelease/{id}`), migración `MIG/comun/V12__plata_liberada.sql`:
- Solo pendientes. Monto entre 1 y lo pendiente; sin monto = todo.
- `releasedAmount += monto`. Si se libera todo: `active=false` (cerrado sin pagar).
  Si es parte: `amount -= monto`, sigue pendiente por el resto.
- **El presupuesto no cambia**: lo planeado = `amount + releasedAmount`
  (`PlanFinancieroService.Fecha.planeado`). En el plan la fecha sale como `LIBERADO`.
- Deshacer usa `findById` (no `ActiveTrue`) a propósito, para encontrar el inactivo.

### 5.6b La plata por separar de UN mes (ola 7.13)

`BolsaDelMesService` (`/v1/scheduled/provision-month/set` y `/undo`), tabla
`oc_budget_provision_month` (`MIG/comun/V22__bolsa_del_mes.sql`, RLS en
`MIG/postgresql/V23__...`). Una PROVISION (mercado, carro) no genera pendiente,
así que su ajuste del mes vive aparte:
- Solo se guarda la **excepción** (programado, clave del mes = `periodKey`, valor).
  Poner el valor de siempre es deshacer. **0 = "no aplica este mes"**.
- `PlanFinancieroService.fechas` usa ese valor en la fecha de esa clave; por eso la
  bolsa, lo planeado (`planDeLineas`), lo libre y las responsabilidades cambian
  solo ese mes.
- **El presupuesto de la categoría en ese periodo se mueve por la diferencia**
  (`PresupuestoQueSigueAlPlan.foto(yo, corte, fecha de la ocurrencia)`), también
  con "no aplica" (nadie lo gasta). Y como `PresupuestoDeProgramados` cuenta cada
  mes con su valor, **la copia al mes siguiente vuelve al de siempre**.
- "Lo paga la pareja este mes" (el total del hogar no cambia) **no** es esto: es la
  ola 7.14.
- Solo PROVISION, solo una clave real de su calendario, valor ≥ 0. Lo puede
  ajustar quien ve el programado (lo suyo o una categoría del hogar).
- Si el programado cambia de calendario o deja de ser PROVISION, se **borran** sus
  ajustes desde el mes actual (`ScheduledMovementServiceImpl.update`): no
  reaparecen si vuelve a ser bolsa.
- El estado expone por categoría `provisionOver` (cuánto se pasó la bolsa) y en
  cada elemento `periodKey`, `baseAmount` y `adjusted`.
- En la pantalla "Por pagar" (`PorConfirmarScreen` + `PlataPorSeparar`), sección
  "Plata por separar": "quedan X de Y" **por categoría** (una compra no dice de la
  parte de quién salió) y debajo lo que pone cada uno. Se lee del estado del HOGAR,
  así que solo salen las bolsas de categorías compartidas.

### 5.7 Borrar un programado

`delete`: lógico, y desactiva sus pendientes **sin confirmar**. Lo confirmado queda.

---

## 6. Ahorros

### 6.1 Qué es un ahorro

Una categoría EXPENSE es "de ahorro" en el estado del periodo si **tiene algún
programado visible de clase SAVING y ninguno de clase PAYMENT/DEDUCTION**
(`EstadoDelPeriodoService.calcular`, bloque `deAhorro`/`dePago`; y `esAhorro =
c.ahorro && !c.pagoOFactura`). Se decide por sus programados, no por si este periodo
tiene una fecha suya.

- **Depositar** = anotar un gasto (confirmado) en esa categoría.
- **Meta del periodo** = asignación, o lo planeado en sus programados SAVING.
- Estado: `SIN_META` si la meta del periodo es 0 (no cuenta ni como cumplida ni
  como incumplida en `compliance`); `META_CUMPLIDA` si real ≥ meta;
  `META_INCUMPLIDA` si el periodo está cerrado y no; si no `EN_CURSO`.
- **Un ahorro siempre se ve** (dic. 2026): es una cuenta que sigue existiendo
  aunque el mes no se toque, y su saldo se arrastra. Aunque no tenga depósitos,
  retiros, meta ni fecha en el periodo, sale en `categories` (con `balance`), suma
  en `totals.savingsBalance` y por eso aparece en la pantalla Ahorros y en
  "Pagado con" (`useAhorros`). Entra si es del alcance: en HOGAR, si es común; en
  PERSONA, si es privado suyo, si le toca ponerle plata (es el pagador de un
  programado SAVING) o si tiene saldo ahí (`ahorrosQueSiempreSeVen` en
  `EstadoDelPeriodoService.calcular`). El privado de otra persona nunca entra.
- `currentGoal = max(0, meta − liberado)` (lo que sigue pidiendo el mes).

### 6.2 Saldo

`EstadoDelPeriodoService.saldoDelAhorro(cat, alcance, hasta)`:

```
saldo = Σ confirmados activos y computables EN la categoría (fecha ≤ fin del periodo)
      − Σ confirmados activos y computables con fundedFromCategoryId = categoría (fecha ≤ fin)
```

No se reinicia cada mes. En HOGAR cuenta lo de todos; en PERSONA, lo que metió y
sacó esa persona. Sale como `categories[].balance` y `totals.savingsBalance`.

### 6.3 Pagar con el ahorro (`fundedFromCategoryId`)

Migración `MIG/comun/V13__gasto_pagado_con_el_ahorro.sql`. Reglas (`MovementServiceImpl.validarOrigen`, `validarSaldoDelAhorro`):
- El origen debe ser una categoría EXPENSE visible, **distinta** de la del gasto, y el movimiento debe ser un gasto.
- **No se puede dejar el ahorro en negativo**: el saldo que se valida es el **de
  quien paga** en ese ahorro (lo que él metió menos lo que él pagó con él, todas
  las fechas), no el del hogar. Al editar se suma de vuelta lo que el propio
  movimiento ya restaba (`yaSalia`). Se valida al anotar, al editar **y al
  confirmar** un pendiente (§2.5).
- No se combina con tarjeta.
- **De qué ahorro sale una fecha del plan** (`PlanFinancieroService.fondoDe`):
  manda el **pendiente** si ya existe (a ese se le pudo quitar o poner el ahorro);
  si no, el programado. Lo usan el estado del periodo y la quincena.

**Cómo cuenta** (`EstadoDelPeriodoService.calcular`, bloque "Pagado con plata ya ahorrada"):
- Lo decide el **movimiento** (`fundedFromCategoryId` no nulo), aunque el ahorro
  de origen ya esté archivado (su dueño borró la cuenta, §9.3).
- **Sí** es gasto de su categoría (`actual` lo incluye; la reparación del carro es gasto del carro).
- **No** baja lo libre: se suma a `delAhorro`/`totals.fromSavings` y se resta de lo gastado al calcular `freeToSpend`.
- Baja el saldo del ahorro de origen (`withdrawn`, `withdrawals`).
- El presupuesto de la categoría se mide con `realDelMes = actual − fromSavings`
  (no "la pasa" por algo pagado con ahorros).
- Pendientes pagados con ahorro (`comprometidoDelAhorro`) tampoco cuentan en `toPay`.
- En la quincena, `PlanFinancieroService.ventana` **excluye** de `otherSpending` todo movimiento con `fundedFromCategoryId`.

`totals.netSaved = saved − fromSavings`.

---

## 7. Plan financiero y quincena

`BS/service/impl/PlanFinancieroService.java`. Todo de solo lectura.

### 7.1 Piezas

- `visibles(yo)` → lista de `Linea` (programado + categoría + pagador + clase + sus
  movimientos indexados por clave). Incluye pendientes inactivos **solo si fueron liberados**.
  Los inactivos no liberados son **omitidos** (borrar = omitir, §2.7): su clave se
  guarda en `omitidas` y `fechas` **no emite** esa ocurrencia (ni PREVISTO ni
  VENCIDO, ni cuenta en `toPay`, ingresos esperados, quincena o deudas). No aplica
  a PROVISION (su "no aplica" es §5.6b).
- `pagadorEfectivo(linea, fecha)`: el dueño del pendiente si existe, si no el del
  programado. **Única definición**, usada por estado, quincena, calendario y
  responsabilidades.
- `fechas(linea, desde, hasta, hoy)` → `Fecha` con estado:

| Estado | Condición (en este orden) |
|---|---|
| `PROVISION` | La línea es PROVISION. |
| `LIBERADO` | El movimiento existe y está inactivo (liberado del todo). Monto 0. |
| `PAGADO` | Movimiento confirmado. |
| `VENCIDO` | Fecha < hoy y no confirmado (exista o no el movimiento). |
| `PENDIENTE` | Movimiento existe, no confirmado, fecha ≥ hoy. |
| `PREVISTO` | Aún no generado. |

  El monto es el **real** del movimiento si existe; si no, el del programado. Si el
  pendiente existe, manda **su** fecha. Se enumeran 3 días de más para no perder
  pagos movidos al viernes anterior.

### 7.2 La quincena (`quincena(yo, referencia)`, `/v1/plan/quincena`)

- Todas las líneas que veo, y de cada una **las fechas que pago yo**
  (`pagadorEfectivo`): un pendiente que esta vez se pasó a la pareja sale de su
  quincena, no de la mía. Los días de pago y las cuotas sí salen de `mias`.
- Días de pago = fechas de **mis** programados INCOME entre hoy−70 y hoy+100.
- Ventana actual = del último pago ≤ hoy hasta el día antes del siguiente pago.
  Sin pagos: de hoy a hoy+1 mes−1. También se calcula la siguiente (`next`).
- `overdueFromBefore`: VENCIDOS de los 90 días anteriores (sin ingresos ni provisiones).

### 7.3 `ventana(...)`: fórmula de lo que queda

```
grossIncome    = Σ fechas de líneas INCOME
deductions     = Σ fechas DEDUCTION
netIncome      = grossIncome − deductions
payments       = Σ fechas PAYMENT + mis "por pagar" anotados a mano de la ventana
                 (paymentsPaid = las PAGADO)
savings        = Σ fechas SAVING
provisions     = Σ fechas PROVISION
otherIncome    = Σ mis movimientos confirmados INCOME en [inicio, min(hoy, fin)]
                 sin scheduledMovementId y sin fundedFromCategoryId, computables
otherSpending  = lo mismo pero EXPENSE
provisionsLeft = Σ por categoría max(0, provisión − otherSpending de esa categoría
                                       − "por pagar" a mano de esa categoría)

leftover = netIncome + otherIncome − payments − savings − provisionsLeft − otherSpending
tight    = leftover < 0
```

Notas:
- Los montos de las fechas son reales si ya existe el movimiento (lo pagado con
  otro valor cuenta con el valor real).
- Lo gastado en una categoría con provisión se resta una sola vez (consume la bolsa).
- Las compras con tarjeta **sí** entran en `otherSpending` el día de la compra.
- Una cuota adelantada (§8.4) tiene `scheduledMovementId`, así que entra por el plan, no por `otherSpending`.

### 7.4 Otros endpoints del plan

- `cuotas(lineas, hoy)`: programados (no INCOME) con fecha de fin: cuotas totales,
  pagadas (estado PAGADO), restantes (ni PAGADO ni LIBERADO), `remainingTotal`,
  `endDate` = última que falta, `monthlyFreed = mensualizado(p)`. Si el fin ya
  pasó, sigue saliendo **solo** mientras le quede un pendiente real sin pagar
  (fechas viejas que nunca tuvieron pendiente no cuentan). Se enumera con ±3
  días de margen por la política de fin de semana.
- `mensualizado(p)`: DAILY ×30; WEEKLY ×52/12; BIWEEKLY ×26/12; MONTHLY ×1; BIMONTHLY /2; QUARTERLY /3; SEMIANNUAL /6; ANNUAL /12.
- `alertas`: VENCIDO, PROXIMO (≤ 3 días, `DIAS_DE_AVISO`), CUOTA_TERMINA (quedan ≤ 2), QUINCENA_AJUSTADA. Sin ingresos, provisiones ni deducciones.
- `calendario(desde, hasta)`: todas las fechas visibles, máx. 400 días.
- `responsabilidades(corte, ref)`: quién paga qué en el periodo; de los demás solo lo compartido. Cada fecha va con el **pagador efectivo** (el del pendiente si existe).
- `proyeccion(corte, n)`: `ventana` por periodo (máx. 12) + cuotas que terminan y cuánto liberan.

---

## 8. Tarjetas de crédito y deudas

`BS/service/impl/DeudasService.java`, migraciones `MIG/comun/V15`, `V17`, `V18`.

### 8.1 Regla central: sin doble conteo

- **Una compra con tarjeta es un gasto normal de su categoría**, confirmado, el día
  de la compra (`createMovement` la crea con `confirmed` normal y `cardId`).
- **Pagar la tarjeta NO es un gasto**: crea un `CardPayment` (tabla aparte) y marca
  compras como `cardPaid=true`. No crea ningún `Movement`, así que no cuenta en
  `spent`, ni en lo libre, ni en la dona, ni en los totales de Movimientos, ni
  en el Excel. **Sí se muestra** (decisión 32): una fila gris "Pago a <tarjeta>"
  en Movimientos (vista por fecha) y el historial "Pagos" de cada tarjeta en
  Deudas, ambos desde `/v1/cards/payments` (§8.3). Solo resta en "En tu
  cuenta" (`paidToCards`, decisión 19), como antes.
- La tarjeta **no guarda saldo**: lo que se debe = Σ compras activas con
  `cardPaid=false` − abono (`credit`).
- Solo se paga con tarjeta un gasto (EXPENSE), con una tarjeta **mía**.

### 8.2 Compras a cuotas

`MovementServiceImpl.crearCompraACuotas` (solo con tarjeta, 2..72 cuotas):
- N movimientos, uno por mes desde la fecha de compra (`date + (k−1) meses`), todos `confirmed=true`.
- Monto: `floor(total / N)` en pesos enteros; el resto va en la **primera** cuota.
- Todas comparten `purchaseId` = id de la primera. Borrar una borra todas;
  cambiar la tarjeta cambia todas (`cambiarTarjeta`).
- Cada cuota cuenta como gasto **en su mes**, no todo el mes de la compra.

### 8.3 Corte, pago y `payableNow`

`DeudasService.resumen(card, yo, hoy)`:
- `ultimoCorte`: el último día de corte ≤ hoy (sin corte, hoy).
- Por cada compra no pagada: `dueNow` (fecha ≤ corte), `currentCycle` (corte < fecha ≤ hoy), resto = futuras (`upcoming`).
- El abono se aplica de lo más viejo a lo más nuevo: primero `dueNow`, luego `currentCycle`, luego en la lista de compras.
- `owed = Σ no pagadas − abono`; **`payableNow = dueNow + currentCycle`** (todo lo comprado hasta hoy menos abono).
- De la tarjeta de la pareja solo se ven compras en categorías que yo veo.

`pagarTarjeta(yo, id, fecha, monto)` (`/v1/cards/pay/{id}`, cuerpo `{upTo, amount}`):
- Solo el dueño. Fecha nula = hoy; fecha futura ⇒ 400.
- `máximo = Σ compras no pagadas con fecha ≤ fecha del pago − abono`. Si es 0 ⇒ 400.
- Monto nulo = el máximo; ≤ 0 o > máximo ⇒ 400.
- `bolsa = abono + pago`; se marcan `cardPaid=true` las compras más viejas **que quepan completas**; lo que sobra queda como nuevo `credit`.
- Se guarda un `CardPayment(cardId, userId, amount, paymentDate)`.
- No hay "deshacer pago".

`misPagos(yo, desde, hasta)` (`/v1/cards/payments`, cuerpo `{startDate, endDate}`,
ambas opcionales; sin fechas, todos):
- Solo lectura. Devuelve **solo los pagos de quien pide** (igual que
  `lastPayment*`, que solo llega si `mine`; y la RLS de `card_payment` es "solo
  lo tuyo"), el más reciente primero: `{id, cardId, cardName, cardColor, amount, date}`.
- Incluye los pagos de una tarjeta ya borrada (el pago se hizo). Fechas al revés ⇒ 400.
- No suma nada: el front los pinta sin signo y fuera de todo total (decisión 32).

`borrarTarjeta`: solo si no tiene compras sin pagar. La tarjeta nueva toma el primer hogar del dueño como `householdId`.

### 8.3b Cupo y disponible (ola 7.7)

- `Card.creditLimit` (`MIG/comun/V20`): lo pone el usuario en Agregar/Editar
  tarjeta. Nulo = no se lleva. Debe ser > 0 (`CardSaveDTO`, `@DecimalMin(1)`).
  Editar sin cupo **lo quita** (el front siempre manda el que tenía).
- `resumen` devuelve `creditLimit` y `available = creditLimit − owed`. **No se
  guarda.** Las cuotas futuras de una compra a cuotas ocupan cupo (están en `owed`).
- Pasarse del cupo **no se impide** (el banco manda): `available` sale negativo
  y Deudas dice "Te pasaste del cupo por X".
- **Solo el dueño** ve cupo y disponible (`mia`). De la tarjeta de la pareja
  solo se ven las compras de categorías visibles, así que su disponible saldría
  mal y dejaría adivinar lo privado: llegan nulos.
- El disponible es exacto solo si **todas** las compras de esa tarjeta se anotan
  con "Pagado con: tarjeta". Una deuda que la tarjeta ya traía se carga como una
  compra con la tarjeta (ver decisión 16 de `06-historia-y-decisiones.md`).

### 8.4 Deudas en cuotas (programados con fin)

`DeudasService.deudas(yo, ref)` (`/v1/debts/all`):
- Tarjetas visibles (mías + del hogar) con su `owed`.
- `loans` = `plan.cuotas(...)` sin SAVING ni PROVISION y sin las que ya no tienen cuotas pendientes.
- `totalOwed = owedOnCards + owedInInstallments`; `monthlyInstallments = Σ monthlyFreed`.

`adelantarCuota(yo, programadoId)` (`/v1/debts/advance/{id}`): paga **hoy** la
**última** cuota que falta (no PAGADO ni LIBERADO). Si su pendiente existe se
confirma con fecha de hoy; si no, se crea confirmado con la clave de esa última
ocurrencia. Cuenta como gasto de este mes y la deuda termina antes. Si la deuda
se paga con un ahorro (ola 7.9), la cuota adelantada también sale de él
(`fundedFromCategoryId`) y se valida su saldo, como al confirmar.

---

## 9. Seguridad de datos

### 9.1 Identidad

- `BS/security/JWTAuthorizationFilter.java` lee el claim `userId` y lo pone en
  `authentication.details`; los roles salen del claim `roles`.
- `BS/util/SecurityUtils.getAuthenticatedUserId()` es **la única** fuente de identidad.
  Regla escrita: ningún servicio acepta un `userId` de entrada. Los DTO conservan
  `userId` por compatibilidad, pero los controladores lo **pisan** con el del token
  (ej. `MovementController.getAll`).
- Excepción explícita: en `/household/remove-member`, `/display-name`
  y `/movements/reassign`, el `userId`/`payerUserId` del cuerpo es el **objetivo**,
  no quien llama, y el servicio lo valida.
- Todo excepto `/actuator/**` y swagger exige token (`SecurityConfig`).

### 9.2 Quién ve qué (`BS/util/ControlAcceso.java`)

- Un dato es tuyo si lo creaste, o si cuelga de una categoría **compartida** de un hogar al que perteneces (`puedeVer(dueño, categoriaId)`).
- Una categoría: tuya o compartida en tu hogar (`puedeVerCategoria`).
- Ante la duda, no. Nulo nunca concede.
- Un recurso ajeno responde **404 "no existe"**, nunca "no puedes" (no confirmar que el id existe; los ids son consecutivos). Ver `MovementServiceImpl.puedoTocar`.
- Las consultas con hogar del repositorio repiten la misma regla: `m.userId = :yo OR m.categoryId IN (categorías activas de mis hogares)` (`MovementRepository.findHouseholdConfirmed`, `findHouseholdPending`, etc.; `ScheduledMovementRepository.findHouseholdActive`).
- Tarjetas: la ve su dueño y su hogar (`CardRepository.visibles`), solo el dueño la usa, paga o borra. `CardPayment` solo lo ve el dueño (`lastPaymentAmount` solo si `mine`).

### 9.3 Hogar

`HouseholdServiceImpl`:
- Crear: quien crea es `OWNER`. Quien ya está en un hogar activo no puede crear otro (400, una persona = un hogar).
- Invitar (`InvitacionesAlHogarService`): solo el OWNER, por **correo** o con un **código** (`XXXX-XXXX`, un uso, 7 días, guardado como hash). **Nadie entra sin aceptar**: la invitación queda pendiente y la persona la acepta o rechaza desde su pantalla de Hogar, o pega el código. Aceptar exige no estar ya en un hogar activo (una persona = un hogar). Invitar responde lo mismo exista o no el correo. 5 códigos fallidos en 15 min → 429.
- Borrar la cuenta (`BorradoDeCuentaService` en auth + `BorradoDeDatosService` en budget): contraseña + escribir `BORRAR`; solo si `BORRAR_CUENTA_HABILITADO`. Nunca afecta a la otra persona:
  - Si el hogar tiene más miembros, **lo común pasa al heredero** (el OWNER, o el miembro más antiguo, que queda OWNER): categorías del hogar creadas por quien se va, sus programados, pendientes y asignaciones en ellas. Lo ya confirmado en categorías del hogar **se conserva** (es historia común). Donde era "quien paga", queda vacío.
  - Si estaba sola, el hogar se cierra (`active=false`).
  - Todo lo personal se borra (movimientos, programados, tarjetas y sus pagos, asignaciones, bolsas, categorías; las que otros aún referencian se desactivan y se **archivan sin datos**: nombre "Categoría archivada", sin descripción).
  - **Ahorro privado con el que se pagaron gastos comunes** (dic. 2026): esos gastos se conservan con su `fundedFromCategoryId`, así que el ahorro no se borra: queda archivado (inactivo, sin nombre). Esos gastos siguen contando como pagados con ahorro, no como gasto del sueldo del hogar. Lo que **faltaba** pagar con ese ahorro (pendientes y programados de otros) pasa a pagarse con lo del mes (`fundedFromCategoryId` nulo). Borrar la cuenta sigue siendo siempre posible.
  - En auth la cuenta se **anonimiza** (nombre "Cuenta borrada", correo `cuenta-borrada-<id>@borrada.invalid`, clave aleatoria, sin roles, inactiva) y la auditoría pierde el correo real. Si budget falla, no cambia nada.
  - No se puede borrar la última cuenta ADMIN.
- Salir/expulsar: el OWNER saca, o uno mismo se sale; el OWNER no se puede sacar. Al salir, `limpiarRastroDelExpulsado`: sus subcategorías personales colgadas de categorías del hogar suben a raíz, y sus asignaciones sobre lo del hogar se desactivan.
- Apodo (`displayName`): lo pone el OWNER o el propio miembro. Es el nombre que se ve en pantalla (budget-service no puede leer el nombre de la cuenta del otro, V10).

### 9.4 RLS de PostgreSQL

`MIG/postgresql/V9__row_level_security.sql`, `V16`, `V19`; código en
`BS/security/ContextoDeUsuarioEnLaBase.java`, `BS/config/RlsConfig.java`,
`BS/security/ComprobacionDeRls.java`.

- Políticas por tabla leyendo `current_setting('app.user_id')` (función `oc_usuario_actual()`); funciones `SECURITY DEFINER` (`oc_mis_hogares`, `oc_categorias_de_mis_hogares`) para cortar la recursión.
  - `movement`: tuyo o en categoría de tus hogares; escribir solo con tu `user_id`.
  - `category`, `allocation`, `card`: tuyo o de tus hogares; escribir solo lo tuyo.
  - `scheduled_movement`, `card_payment`: **solo lo tuyo**.
- El aspecto `ContextoDeUsuarioEnLaBase` hace `set_config('app.user_id', yo, true)` (local a la transacción) dentro de cada método de clases `@Transactional` de `service.impl`. `RlsConfig` fija el orden (transacción 100, aspecto 200) para que corra dentro.
- **Hoy RLS está dormido**: la app conecta como superusuario (`postgres`), que se salta las políticas. `ComprobacionDeRls` lo avisa en el arranque. El aislamiento real lo da el código (§9.2). Activarlo es un cambio de credenciales descrito al final de V9 — **lee §14 (puntos 1 y 2) antes de hacerlo**.

---

## 10. Estado del periodo y pantalla de inicio

### 10.1 `EstadoDelPeriodoService.calcular(...)` — la fuente única de cifras

Endpoint `/v1/estado/periodo` (cuerpo: `budgetStartDay`, `referenceDate`, `scope`, `personUserId`).
Pasos:

1. **Asignaciones** del periodo (sin INCOME; manda cómo está la categoría hoy; las privadas de otro no entran).
2. **Programados** (`plan.visibles(yo)` + `plan.fechas` en [ini, fin]):
   - INCOME ⇒ `incomeExpected`.
   - PROVISION ⇒ `bolsa` de la categoría.
   - Otras: si no PAGADO ⇒ suma a `toPay` (`porPagarDelPlan`); si PAGADO ⇒ `realDeElementos`. DEDUCTION ⇒ `payrollDeductions` (no cuenta como factura).
   - `planDeLineas` = Σ planeado (monto + liberado).
   - `responsibilities` por pagador (siempre de ambos, sobre lo que yo veo).
3. **Movimientos** del periodo (solo `Computables.suma`, filtrados por alcance):
   - Confirmados INCOME ⇒ `incomeReceived`; si no vienen de un programado también suman a `incomeExpected` (ingreso extra).
   - Confirmados EXPENSE ⇒ `actual` de la categoría; si tienen `fundedFromCategoryId` ⇒ `fromSavings` y `withdrawn` del ahorro.
   - Pendientes EXPENSE ⇒ `committed`; si no son de un programado y no se pagan con ahorro ⇒ también suman a `toPay`.
4. **Por categoría**: `allocated` (asignación o `planDeLineas`), `realDelMes = actual − fromSavings`,
   `available = allocated − realDelMes − comprometidoDelMes`, `difference = allocated − realDelMes`,
   estado `DENTRO / EN_RIESGO / EXCEDIDO / SIN_PRESUPUESTO` (o de meta si es ahorro),
   `otherSpending = max(0, realDelMes − realDeElementos)`,
   `provisionLeft = max(0, bolsa − otherSpending − comprometidoSinElemento)`.
5. **Totales**:

```
spent           = Σ actual de categorías NO de ahorro (incluye lo pagado con ahorro)
saved           = Σ actual de categorías de ahorro
fromSavings     = Σ gastos confirmados pagados con ahorro
toPay           = lo no pagado del plan (PENDIENTE+VENCIDO+PREVISTO) + pendientes manuales
provisionsLeft  = Σ provisionLeft

freeToSpend = incomeExpected − (spent − fromSavings + saved + toPay + provisionsLeft)
freeNow     = incomeReceived − (el mismo paréntesis)
```

Otros: `incomePending`, `budgeted`, `unassigned = incomeExpected − budgeted`,
`committed`, `savingsGoal`, `savingsRatePct`, `unbudgetedSpending`, `released`,
`netSaved`, `savingsBalance`, `executionPct = (spent − fromSavings) / (budgeted − savingsGoal)`,
y `compliance` (facturas pagadas/vencidas, categorías dentro/excedidas, metas).

`/v1/estado/historial` llama a `calcular` para N periodos (1..12, defecto 6) sin detalle.
Retrocede de periodo en periodo (el día antes del inicio), no "N meses atrás":
con corte 29–31 eso saltaba un periodo.

Una categoría es **de ahorro** si entre TODOS sus programados visibles hay un
SAVING y ningún pago/descuento; no depende de qué fechas caen en el periodo.

### 10.2 La pantalla de inicio

`FE/screens/inicio/InicioScreen.tsx`, método `traer`. Llama en paralelo:

| Llamada | Para qué |
|---|---|
| `POST /v1/estado/periodo` (alcance del selector) | Dona, ingresos, por pagar, libre, ahorros. |
| `POST /v1/dashboard/pending` | Contar pendientes (aviso "te toca confirmar") — `DashboardServiceImpl.getPending`: pendientes del periodo + pendientes de periodos anteriores, con categoría y `payerName`. |
| `POST /v1/categories/all` | Poner en la dona las categorías sin movimiento. |
| `POST /v1/debts/all` | Recuadro de deudas (filtrado por alcance en el front). |

Lo que se pinta:
- **Centro de la dona:** ingresos = `totals.incomeReceived`; gastos = `max(0, spent − fromSavings)`; presupuesto = `budgeted − savingsGoal`.
  Si hay `totals.saved > 0`, una tercera línea "X ahorrado" (ola 7.11): el ahorro no es gasto, pero tampoco está disponible.
- **Porciones:** `categories[].actual` de las EXPENSE (las SAVING aparecen con 0).
- **Por pagar:** `totals.toPay` (incluye previstos aún no generados; el número de pagos sale de la lista de pendientes).
- **Barra de abajo** (ola 7.12), en tres líneas:
  - "En tu cuenta · ver movimientos" y, grande, `totals.inAccount`: lo que debería
    haber en el banco hoy, para compararlo con el saldo real. Es lo que llegó menos
    lo que salió del banco (gastos confirmados y lo pasado al ahorro, **sin** las
    compras con tarjeta ni lo pagado con un ahorro) menos lo pagado a las tarjetas
    en el periodo (`totals.paidToCards`). No resta lo que falta pagar ni la plata
    por separar.
  - "Después de pagar todo", chico: `totals.freeToSpend` (lo libre de siempre).
  - Si el servidor no manda `inAccount`, se ve "Libre para gastar" como antes.
- **Ahorros:** `totals.savingsBalance`.
- **Deudas:** `FE/utils/deudas.ts` `deudasDelAlcance` (`totalOwed`, `monthlyInstallments`).

---

## 11. Reglas que parecen bug pero son decisiones

Citadas de comentarios del código (parafraseadas).

1. **Borrar un pendiente no lo regenera** — `ScheduledMovementServiceImpl.ocurrenciasQueFaltan`: las ocurrencias muertas cuentan como existentes; borrar es "omitir".
2. **La clave de un mensual es el mes, no el día** — `CalendarioDeRecurrencias.claveDeLaOcurrencia`: cambiar el día de cobro no genera un segundo cobro ese mes.
3. **Más de 5 atrasadas ⇒ no se crea ninguna** — `ScheduledMovementServiceImpl.TOPE_DE_MATERIALIZACION`: la app no inventa historial; propone.
4. **Lo de otro solo se genera hasta hoy** — `generatePending`, comentario "HASTA DONDE SE GENERA": no adelantar pendientes ajenos con tu día de corte.
5. **WeekendPolicy por defecto KEEP** — `BS/enums/WeekendPolicy.java`: mover la fecha es inventar un dato y cambiaría de periodo gastos existentes.
6. **"Quinto viernes" = el último**, nunca el primero del mes siguiente — `CalendarioDeRecurrencias.elEnesimoDiaDeLaSemana`.
7. **Duración de N meses termina el día anterior** — `calculateEndDate`: 6 meses desde el 15-ene terminan el 14-jul.
8. **PROVISION no genera pendiente** — `ScheduledKind`, `generatePending`: separar plata no es gastarla; si no, el mercado contaría dos veces.
9. **DEDUCTION no avisa ni cuenta como factura vencida** — `PlanFinancieroService.alertas`, `EstadoDelPeriodoService.calcular`: la empresa lo cobra sola.
10. **Liberar no cambia el presupuesto** — `MovementServiceImpl.liberar`, `EstadoDelPeriodoService`: el cierre debe poder decir "se quería ahorrar X y no se ahorró".
11. **Lo pagado con ahorro sí es gasto de su categoría pero no baja lo libre** — `EstadoDelPeriodoService.calcular`.
12. **El saldo validado al pagar con ahorro es el de quien paga, no el del hogar** — `MovementServiceImpl.validarSaldoDelAhorro`.
13. **Pagar la tarjeta no es gasto; la compra sí, el día de la compra** — `DeudasService` cabecera, `CardPayment`.
14. **Las cuotas futuras se crean ya confirmadas** — `crearCompraACuotas`: cada cuota cuenta como gasto en su propio mes.
15. **El resto de la división va en la primera cuota** — `crearCompraACuotas`.
16. **Solo se borra una tarjeta saldada** — `DeudasService.borrarTarjeta`.
17. **Recurso ajeno ⇒ 404, no 403** — `MovementServiceImpl.puedoTocar` y similares.
18. **Ingreso suelto también es "esperado"** — `EstadoDelPeriodoService.calcular`: una venta o bono que ya llegó suma a `incomeExpected` y sale en la lista.
19. **`freeToSpend` usa lo esperado, no lo recibido** — si la quincena de la pareja no ha llegado, el hogar está "esperando", no en rojo; lo de hoy es `freeNow`.
20. **Una categoría es de ahorro por sus programados, no por el periodo** — `EstadoDelPeriodoService.calcular` bloque `deAhorro`.
21. **Manda cómo está la categoría HOY** — asignaciones de una categoría que pasó a privada desaparecen del hogar (`EstadoDelPeriodoService` paso 1, `BudgetAllocationServiceImpl.visibles`).
22. **Copiar el presupuesto anterior no pisa lo ya puesto y sigue a los programados** — `copiarDelAnterior`, `PresupuestoDeProgramados`; la copia automática no repone lo borrado este periodo.
23. **Subcategoría con padre invisible sube a raíz** — `CategoryServiceImpl.getTree`.
24. **Invitar a alguien que ya tiene hogar falla con el mismo mensaje que si no existiera** — `HouseholdServiceImpl.noSePuedeAgregar`.
25. **`confirmed` nulo al editar no confirma** — `MovementSaveDTO`: si no, corregir el valor de un pendiente lo daba por pagado.
26. **Cambiar las cuotas de una compra exige borrarla** — `updateMovement`.
27. **RLS puesto pero dormido** — V9 y `ComprobacionDeRls`: es el estado previsto hasta cambiar credenciales.
28. **Generar pendientes corre en transacción propia** — `generatePending` (`REQUIRES_NEW`): si choca con el índice V11, el resto sigue.
29. **Importe 0 permitido en BD** — `V2__invariantes.sql` §4: un programado sin importe (la luz) genera su pendiente en 0 y se completa al confirmar (aunque el DTO de movimiento exige > 0 al guardar a mano).

---

## 12. Cálculos que existen en más de un sitio

**Antes de calcular un total nuevo, búscalo aquí.** Si necesitas una cifra, pídela
a `EstadoDelPeriodoService` o `PlanFinancieroService`; no la sumes de nuevo.

| Cálculo | Sitios | Diferencias / riesgo |
|---|---|---|
| "¿Este movimiento suma?" | `BS/util/Computables.suma` (canónico); `FE/screens/movimientos/MovimientosScreen.tsx` (`grupos`: `active !== false && !parentMovementId`) | El front la reimplementa a mano. `DeudasService.resumen`/`pagarTarjeta` y `ExcelExportService` **no** la usan (un sub-gasto con `cardId` o en el Excel sumaría junto a su padre). |
| Pagador efectivo de una fecha | `EstadoDelPeriodoService.pagadorDe(Linea, Fecha)` y `PlanFinancieroService.pagadorEfectivo` | Código idéntico duplicado. |
| Pagador de un programado | `ScheduledMovementServiceImpl.pagadorDe(p)` | Canónico; úsalo. |
| Saldo de un ahorro | `EstadoDelPeriodoService.saldoDelAhorro` (por alcance, hasta fin del periodo) y `MovementServiceImpl.validarSaldoDelAhorro` (por pagador, todas las fechas) | Distintos a propósito, pero la fórmula está copiada. |
| Qué categoría es de ahorro | `EstadoDelPeriodoService.calcular` (SAVING y no PAYMENT/DEDUCTION, programados visibles) y `ExcelExportService.categoriasDeAhorro` (cualquier SAVING activo de **toda la tabla**, `findAll`) | Pueden dar respuestas distintas. El front (`useAhorros`, `AhorrosScreen`) usa `kind === 'SAVING'` del estado: bien. |
| Gastos del mes sin ahorro | Back: `freeToSpend` usa `spent − fromSavings`. Front: `InicioScreen` `gastosDelMes = max(0, spent − fromSavings)`; `MovimientosScreen` `salidas`/`conAhorros` filtrando `fundedFromCategoryId` | Tres implementaciones. |
| Presupuesto de gasto | Back: `executionPct` usa `budgeted − savingsGoal`. Front: `InicioScreen` `presupuestoDeGasto` | Duplicado. |
| Cuotas que faltan de un programado | `PlanFinancieroService.cuotas` (por estado ≠ PAGADO, montos reales, desde el inicio) y `ScheduledMovementServiceImpl.enriquecer` (`remainingOccurrences` = ocurrencias con fecha ≥ hoy; `remainingTotal = amount × n`) | **Dan cifras distintas**: una vencida sin pagar cuenta en la primera y no en la segunda; una cuota adelantada al revés. |
| Total de deudas por alcance | Back: `DeudasService.deudas` (`totalOwed`, `monthlyInstallments` = Σ `monthlyFreed`). Front: `FE/utils/deudas.ts` `deudasDelAlcance` recalcula filtrando por persona, con fallback `monthlyFreed || installmentAmount` | El front recalcula; el back no tiene filtro por alcance. |
| Lo que se debe en tarjeta / pagable | `DeudasService.resumen` (`owed`, `payableNow`) y `DeudasService.pagarTarjeta` (`maximo`) | Misma idea con código separado; coinciden cuando la fecha del pago es hoy. |
| Inicio y fin de periodo | `BS/util/PeriodUtils` y `FE/utils/periodUtils.ts` | Si cambias la regla del corte, cambia los dos. |
| Pendientes por pagar (conteo/monto) | Back: `totals.toPay`. Front: `InicioScreen` (`porPagar`, `misPendientes`) y `PorConfirmarScreen` suman `/dashboard/pending` | `toPay` incluye PREVISTOS (no generados) y los de la lista no; Inicio muestra la diferencia como "+ previstos". |
| "Otros gastos" fuera del plan | `PlanFinancieroService.ventana` (`otherSpending`: míos, hasta hoy, sin programado ni ahorro) y `EstadoDelPeriodoService` (`otherSpending` por categoría = `realDelMes − realDeElementos`) | Definiciones distintas con el mismo nombre de campo. |
| Totales del Excel | `ExcelExportService` (fórmulas SUMIFS por "Ingreso"/"Egreso"/"Ahorro" y "Ejecutado"/"Presupuestado") | No coincide con el estado: no excluye sub-gastos, no separa lo pagado con ahorro, no cuenta previstos ni bolsas. |
| Visibilidad hogar | `ControlAcceso`, las `@Query` "Household" de los repositorios y las políticas RLS de V9 | Tres copias de la misma regla; cambiarla exige tocar las tres. |

---

## 13. Checklist antes de tocar algo

- ¿Suma dinero? Usa `Computables` y, si es una cifra de pantalla, añádela a `EstadoDelPeriodoService.calcular` en vez de crear otra suma.
- ¿Lee datos de otra persona? Pasa por `ControlAcceso` o por las consultas "Household" y responde 404 si no.
- ¿Crea movimientos desde programados? Usa la clave de `CalendarioDeRecurrencias` y respeta el índice V11.
- ¿Atrapa excepciones en un `@Transactional`? Llama a `Transacciones.revertir()`.
- ¿Nueva tabla? Añade su política RLS en `MIG/postgresql/` (como V16/V19) y piensa en el `WITH CHECK` (ver §9.4).
- ¿Cambia una regla del periodo? `PeriodUtils` y `FE/utils/periodUtils.ts`.

---

## 14. Rarezas encontradas (sin comentario que las justifique)

No se han corregido; se listan para que nadie las tome por reglas ni las "arregle"
sin pedir permiso (sistema en producción).

1. **RLS rompería flujos si se activa tal cual.** Las políticas de V9 no cuadran con lo que hace el código:
   `p_scheduled` solo deja ver programados propios (pero `findHouseholdActive` lee los de categorías del hogar);
   `p_movement` `WITH CHECK (user_id = yo)` bloquearía `crearPendiente` cuando el pagador es la pareja,
   `reasignarPagador`, `realinearOcurrencias` (cambio de pagador) y `copiarDelAnterior` (copia con el dueño original).
2. **El aspecto RLS no cubre Estado ni Plan.** `ContextoDeUsuarioEnLaBase` usa `@within(Transactional)` (anotación a nivel de clase);
   `EstadoDelPeriodoService` y `PlanFinancieroService` solo la tienen en métodos. Con RLS activo esas consultas irían sin `app.user_id` y no verían filas.
3. **Borrado físico en un sistema de borrado lógico.** `ScheduledMovementServiceImpl.realinearOcurrencias` usa `deleteAll` (pendientes futuros al cambiar el calendario, y todos los sin confirmar al pasar a PROVISION).
4. **Posible fuga de nombre de categoría privada en HOGAR.** En `EstadoDelPeriodoService.calcular`, un gasto en categoría compartida pagado con un ahorro **privado** crea el acumulador del ahorro (`acum(...)` no mira el alcance) y, como `withdrawn > 0`, esa categoría privada sale en la lista del hogar.
5. **`CategoryServiceImpl.updateCategory`**: el primer chequeo de duplicado usa `dto.getUserId()` (del cuerpo, normalmente nulo); además cualquier miembro que vea una categoría compartida puede cambiarle el tipo (INCOME↔EXPENSE, aun con movimientos) o volverla privada (`householdId = null`).
6. **Sub-gastos con tarjeta**: `validarTarjeta` no impide `cardId` en un hijo; `DeudasService.resumen`/`pagarTarjeta` no usan `Computables`, así que padre e hijo con tarjeta sumarían dos veces en lo que se debe.
7. **`Category.reimbursable`** se guarda pero no lo usa ningún cálculo. `BudgetAllocationRepository.findTodasParaElArrastre` y `ScheduledMovementRepository.findActiveInPeriod` no tienen llamadas (restos del arrastre).
8. **Comentarios que hablan de "el panel"** (`generatePending`, `DashboardServiceImpl`, `ExcelExportService`): ese panel ya no existe; `generate-pending` lo llaman el Inicio (una vez al día) y la pantalla de Programados.
9. **Front con texto desactualizado**: `FE/screens/ahorros/AhorrosScreen.tsx` dice "Un ahorro es una categoría de tipo Ahorro", pero ese tipo no existe (§6.1).
10. **`mensualizado`**: DAILY ×30 mientras WEEKLY/BIWEEKLY usan 52/12 y 26/12 (año real).
11. **`LoadData`** siembra datos demo si `app.seed-data-enabled` (por defecto `true`) y la tabla de categorías está vacía.
12. **Pago de tarjeta sin reverso**: borrar o editar una compra ya marcada `cardPaid` no toca el `CardPayment` ni el `credit`.
