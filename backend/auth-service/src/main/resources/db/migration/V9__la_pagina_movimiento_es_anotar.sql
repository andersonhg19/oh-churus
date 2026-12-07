-- ============================================================================
-- V9 — La pagina "Movimiento" ahora es la pantalla Anotar
-- ============================================================================
--
-- Editar un movimiento abria un formulario aparte (MovementFormModal), con
-- otro diseno. Desde ahora crear y editar son la misma pantalla, Anotar, y el
-- formulario clasico se borro del movil. La pagina sigue existiendo (con su
-- permiso), solo cambia su ruta, igual que hizo la V8 con las pestanas viejas.
--
-- Una sentencia por linea: ElMenuLlevaAPantallasQueExistenTest lee los
-- UPDATE ... SET route de las migraciones. Valida en PostgreSQL y en H2.
-- ============================================================================

UPDATE oc_auth_page SET route = 'Anotar', updated_at = CURRENT_TIMESTAMP WHERE route = 'MovementFormModal';
