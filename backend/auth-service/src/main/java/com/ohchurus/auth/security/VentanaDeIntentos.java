package com.ohchurus.auth.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Cuantas veces paso algo con una misma clave dentro de una ventana de tiempo
 * que se desliza (los ultimos N minutos, no "esta hora en punto").
 *
 * Es la pieza que antes vivia dentro de LimiteDeIntentosDeLogin (QA M7) y que
 * ahora tambien usa el freno del registro, del login por IP y de "olvide mi
 * contrasena" (FrenoDeEntradaPublica). Un solo contador probado, no tres
 * copias parecidas.
 *
 * VIVE EN MEMORIA a proposito: la app corre en una sola instancia y perder los
 * contadores al reiniciar es aceptable (como mucho, un atacante gana un
 * reinicio). Si algun dia hay varias instancias, esto tiene que pasar a una
 * tabla o a Redis (plan-a-tope T27).
 *
 * Las claves no distinguen mayusculas ni espacios: si no, "ANA@x.com" y
 * "ana@x.com" serian dos contadores y el limite se saltaria cambiando una letra.
 */
public class VentanaDeIntentos {

    /** Por encima de este tamano se barren las entradas caducadas. */
    private static final int LIMPIAR_DESDE = 10_000;

    private final int maximo;
    private final Duration ventana;
    private final Clock reloj;
    private final Map<String, Deque<Instant>> intentosPorClave = new ConcurrentHashMap<>();

    public VentanaDeIntentos(int maximo, Duration ventana, Clock reloj) {
        if (maximo < 1) throw new IllegalArgumentException("El maximo tiene que ser 1 o mas");
        this.maximo = maximo;
        this.ventana = ventana;
        this.reloj = reloj;
    }

    /** ¿Esa clave ya agoto sus intentos dentro de la ventana? */
    public boolean estaAgotada(String clave) {
        String k = normalizar(clave);
        if (k == null) return false;
        Deque<Instant> intentos = intentosPorClave.get(k);
        if (intentos == null) return false;
        synchronized (intentos) {
            purgar(intentos);
            return intentos.size() >= maximo;
        }
    }

    /** Anota un intento y devuelve cuantos lleva dentro de la ventana. */
    public int registrar(String clave) {
        String k = normalizar(clave);
        if (k == null) return 0;
        if (intentosPorClave.size() > LIMPIAR_DESDE) {
            barrerCaducados();
        }
        Deque<Instant> intentos = intentosPorClave.computeIfAbsent(k, x -> new ArrayDeque<>());
        synchronized (intentos) {
            purgar(intentos);
            intentos.addLast(reloj.instant());
            return intentos.size();
        }
    }

    /** Olvida la clave (p. ej. un login correcto borra los fallos de ese correo). */
    public void olvidar(String clave) {
        String k = normalizar(clave);
        if (k != null) {
            intentosPorClave.remove(k);
        }
    }

    public int maximo() {
        return maximo;
    }

    private void purgar(Deque<Instant> intentos) {
        Instant limite = reloj.instant().minus(ventana);
        while (!intentos.isEmpty() && !intentos.peekFirst().isAfter(limite)) {
            intentos.pollFirst();
        }
    }

    private void barrerCaducados() {
        intentosPorClave.entrySet().removeIf(e -> {
            synchronized (e.getValue()) {
                purgar(e.getValue());
                return e.getValue().isEmpty();
            }
        });
    }

    private static String normalizar(String clave) {
        if (clave == null || clave.isBlank()) return null;
        return clave.trim().toLowerCase(Locale.ROOT);
    }
}
