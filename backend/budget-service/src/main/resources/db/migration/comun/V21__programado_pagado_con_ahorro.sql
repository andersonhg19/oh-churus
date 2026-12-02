-- Ola 7.9: un programado puede pagarse con un ahorro (fondo de pago).
--
-- Samy aparta en las quincenas de un mes (ahorro) para pagar la cuota del
-- credito a inicio del siguiente. Sin esto, la cuota bajaba lo libre otra vez:
-- la plata ya habia salido del mes anterior, al ahorro. Con esto, cada
-- pendiente del programado nace "Pagado con: <ahorro>" (funded_from_category_id
-- del movimiento, V13): es gasto de su categoria, baja el ahorro y no lo libre.
--
-- Aditiva y sin datos de usuario nuevos: la tabla ya tiene su politica RLS.
ALTER TABLE oc_budget_scheduled_movement ADD COLUMN IF NOT EXISTS funded_from_category_id BIGINT;
