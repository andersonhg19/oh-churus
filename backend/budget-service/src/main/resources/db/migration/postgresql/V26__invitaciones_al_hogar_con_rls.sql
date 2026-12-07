-- Invitaciones al hogar (V25) con Row Level Security.
--
-- Las ve: quien invito, la persona invitada por correo, los miembros del hogar
-- que invita y —solo mientras estan PENDIENTES— las de codigo, porque quien
-- tiene el codigo todavia no es miembro de nada y tiene que poder encontrarla
-- por su huella. Una fila de codigo solo dice "hay una invitacion a tal hogar";
-- el codigo en si no esta en la base.
--
-- La escribe quien invita (al crearla o cancelarla) o quien responde (al
-- aceptarla o rechazarla).
ALTER TABLE oc_budget_household_invitation ENABLE ROW LEVEL SECURITY;
ALTER TABLE oc_budget_household_invitation FORCE ROW LEVEL SECURITY;
CREATE POLICY p_household_invitation ON oc_budget_household_invitation
    USING (invited_by = oc_usuario_actual()
           OR invited_user_id = oc_usuario_actual()
           OR household_id IN (SELECT oc_mis_hogares())
           OR (code_hash IS NOT NULL AND status = 'PENDING'))
    WITH CHECK (invited_by = oc_usuario_actual()
                OR invited_user_id = oc_usuario_actual()
                OR responded_by = oc_usuario_actual());
