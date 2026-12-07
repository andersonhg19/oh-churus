package com.ohchurus.auth.client;

/**
 * Enviar un correo. Si la instalacion no tiene SMTP, {@link #disponible()} es
 * falso y quien lo use debe apagar su funcion (recuperar la contrasena,
 * verificar el correo) en vez de fingir que envio algo.
 */
public interface CorreoSaliente {

    boolean disponible();

    /** Envia un correo de texto plano. Lanza si no esta disponible o si falla el envio. */
    void enviar(String para, String asunto, String texto);
}
