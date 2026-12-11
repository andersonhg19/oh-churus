package com.ohchurus.budget.client;

/**
 * ¿Un token bien firmado y sin caducar sigue valiendo, o lo revocaron?
 *
 * Revocar es cosa de auth-service (cambiar o recuperar la contrasena, borrar o
 * desactivar la cuenta: ver SesionesVigentes alli), y la version de las
 * sesiones vive en auth_db, que este servicio no ve. Por eso es una interfaz:
 * la implementacion de verdad le pregunta a auth-service por HTTP, y las
 * pruebas del hogar o de los movimientos no tienen que levantarlo.
 */
public interface VigenciaDeSesiones {

    /**
     * false SOLO si auth-service dijo que el token ya no vale. Si auth-service
     * no contesta, true: ver VigenciaDeSesionesHttp por que.
     */
    boolean sigueVigente(String token);
}
