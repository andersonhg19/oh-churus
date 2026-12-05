-- V24: indices para las consultas que la app hace de verdad (auditoria 2026-12-05).
--
-- Solo se AGREGAN indices: no cambia ninguna tabla ni ningun dato. Con el
-- volumen de un hogar PostgreSQL todavia prefiere recorrer la tabla, pero estas
-- son las columnas por las que el estado del periodo, el plan y las tarjetas
-- buscan, y crecen con cada mes.
--
-- El unico indice que habia sobre scheduled_movement_id (ux_movement_ocurrencia)
-- es parcial, asi que no sirve para "todos los movimientos de este programado".

CREATE INDEX IF NOT EXISTS idx_movement_scheduled
    ON oc_budget_movement (scheduled_movement_id);

CREATE INDEX IF NOT EXISTS idx_movement_category_date
    ON oc_budget_movement (category_id, date);

CREATE INDEX IF NOT EXISTS idx_movement_funded_from
    ON oc_budget_movement (funded_from_category_id);

CREATE INDEX IF NOT EXISTS idx_movement_parent
    ON oc_budget_movement (parent_movement_id);

CREATE INDEX IF NOT EXISTS idx_card_payment_user_date
    ON oc_budget_card_payment (user_id, payment_date);
