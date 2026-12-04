-- El ajuste del mes de una bolsa se comparte como sus movimientos: por la
-- CATEGORIA (la pareja ajusta el mercado comun). Lo escribe quien lo hace.
ALTER TABLE oc_budget_provision_month ENABLE ROW LEVEL SECURITY;
ALTER TABLE oc_budget_provision_month FORCE ROW LEVEL SECURITY;
CREATE POLICY p_provision_month ON oc_budget_provision_month
    USING (user_id = oc_usuario_actual()
           OR category_id IN (SELECT oc_categorias_de_mis_hogares()))
    WITH CHECK (user_id = oc_usuario_actual());
