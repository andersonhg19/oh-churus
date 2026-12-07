package com.ohchurus.auth.config;

import com.ohchurus.auth.client.CorreoSaliente;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Lo que esta instalacion deja hacer, decidido por variables de entorno.
 *
 * La misma imagen corre en dos sitios muy distintos:
 *   - la instalacion de la FAMILIA, en la red privada: sin registro abierto,
 *     sin SMTP y sin borrar la cuenta desde la app (no hace falta y un toque
 *     de mas no puede llevarse los datos reales);
 *   - la instancia PUBLICA para las tiendas (otro servidor, otra base): con
 *     registro, correo y borrado de cuenta, que Apple y Google exigen.
 *
 * Por defecto todo queda en lo seguro (cerrado/apagado). La app pregunta por
 * /v1/auth/capacidades para saber que botones pintar; la regla de verdad la
 * aplica cada endpoint.
 */
@Component
public class CapacidadesDeLaInstalacion {

    private final boolean registroAbierto;
    private final boolean borradoDeCuentaHabilitado;
    private final String versionDePrivacidad;
    private final CorreoSaliente correo;

    public CapacidadesDeLaInstalacion(
            @Value("${app.registro.abierto:false}") boolean registroAbierto,
            @Value("${app.cuenta.borrado-habilitado:false}") boolean borradoDeCuentaHabilitado,
            @Value("${app.privacidad.version:1.0}") String versionDePrivacidad,
            CorreoSaliente correo) {
        this.registroAbierto = registroAbierto;
        this.borradoDeCuentaHabilitado = borradoDeCuentaHabilitado;
        this.versionDePrivacidad = versionDePrivacidad;
        this.correo = correo;
    }

    public boolean registroAbierto() {
        return registroAbierto;
    }

    public boolean borradoDeCuentaHabilitado() {
        return borradoDeCuentaHabilitado;
    }

    public boolean correoDisponible() {
        return correo.disponible();
    }

    public String versionDePrivacidad() {
        return versionDePrivacidad;
    }

    /** Lo que se le cuenta a la app (sin secretos: solo si/no y la version). */
    public Map<String, Object> resumen() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("registroAbierto", registroAbierto);
        r.put("correoDisponible", correoDisponible());
        r.put("borrarCuentaHabilitado", borradoDeCuentaHabilitado);
        r.put("versionPrivacidad", versionDePrivacidad);
        return r;
    }
}
