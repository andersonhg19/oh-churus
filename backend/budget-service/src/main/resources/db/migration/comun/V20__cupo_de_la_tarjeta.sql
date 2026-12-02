-- Ola 7.7: el cupo de la tarjeta de credito.
--
-- El cupo es un dato que pone el usuario (lo dice el banco), no un total
-- calculado: por eso si se guarda. Lo disponible (cupo - lo que se debe) NO se
-- guarda: se calcula cada vez desde las compras, como lo que se debe.
-- Nulo = no se sabe o no se quiere llevar; la tarjeta funciona igual.
-- Aditiva: columna nueva, nula, sin tocar datos.
ALTER TABLE oc_budget_card ADD COLUMN IF NOT EXISTS credit_limit NUMERIC(15,2);
