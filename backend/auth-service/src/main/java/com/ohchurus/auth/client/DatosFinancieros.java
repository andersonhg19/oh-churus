package com.ohchurus.auth.client;

/**
 * Los datos financieros de una persona viven en OTRA base (budget_db, de
 * budget-service). Borrar la cuenta exige borrarlos alli primero.
 */
public interface DatosFinancieros {

    /**
     * Pide a budget-service que borre (o pase al hogar) los datos de esta
     * persona. Devuelve true solo si budget confirmo que lo hizo.
     *
     * @param autorizacion la cabecera Authorization de quien pide el borrado
     * @param confirmacion el comprobante firmado de que la persona confirmo
     *                     con su contrasena (ver ConfirmacionDeBorrado)
     */
    boolean borrarDatosDe(String autorizacion, String confirmacion);
}
