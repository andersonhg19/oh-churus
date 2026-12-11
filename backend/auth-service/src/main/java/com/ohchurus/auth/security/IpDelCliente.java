package com.ohchurus.auth.security;

import jakarta.servlet.http.HttpServletRequest;

import java.util.ArrayList;
import java.util.List;

/**
 * La IP de quien hace la peticion, para frenar por IP.
 *
 * Detras del gateway, getRemoteAddr() es la IP del gateway: la misma para todo
 * el mundo. La de verdad viene en X-Forwarded-For, que cada proxy ALARGA por la
 * derecha con la direccion que le hablo. Pero esa cabecera tambien la puede
 * escribir el cliente, asi que solo valen las entradas que pusieron proxies
 * nuestros: se cuentan {@code proxiesDeConfianza} saltos desde la derecha.
 *
 * Con 1 (el gateway, valor por defecto) se usa la direccion que vio el
 * gateway. Si delante del gateway hay otro proxy que tambien alarga la
 * cabecera (Tailscale serve, Caddy, Nginx), se sube a 2 para llegar a la IP
 * del telefono. Si se pone de mas, como mucho se frena por una IP inventada
 * por el cliente; si se pone de menos, todos comparten la IP del proxy y el
 * limite se reparte entre todos (sigue frenando, solo que en grupo).
 */
public final class IpDelCliente {

    private static final String CABECERA = "X-Forwarded-For";

    private IpDelCliente() { }

    public static String de(HttpServletRequest peticion, int proxiesDeConfianza) {
        List<String> cadena = new ArrayList<>();
        String reenviada = peticion.getHeader(CABECERA);
        if (reenviada != null) {
            for (String parte : reenviada.split(",")) {
                if (!parte.isBlank()) cadena.add(parte.trim());
            }
        }
        cadena.add(peticion.getRemoteAddr());
        int indice = Math.max(0, cadena.size() - 1 - Math.max(0, proxiesDeConfianza));
        return cadena.get(indice);
    }
}
