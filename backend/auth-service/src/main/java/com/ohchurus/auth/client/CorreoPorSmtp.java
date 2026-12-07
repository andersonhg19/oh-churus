package com.ohchurus.auth.client;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.stereotype.Component;

import java.util.Properties;

/**
 * Correo por SMTP, configurado con variables de entorno (SMTP_HOST,
 * SMTP_PORT, SMTP_USERNAME, SMTP_PASSWORD, SMTP_FROM, SMTP_STARTTLS).
 *
 * Sin SMTP_HOST o sin SMTP_FROM no esta disponible, y eso es lo normal en la
 * instalacion de la familia.
 *
 * El JavaMailSender se arma aqui y NO como bean de Spring: si Boot lo
 * autoconfigura, el actuator le agrega un chequeo de salud "mail" y un SMTP
 * caido pondria al servicio entero en DOWN (y el healthcheck de Docker lo
 * reiniciaria) aunque el login funcione perfecto.
 */
@Slf4j
@Component
public class CorreoPorSmtp implements CorreoSaliente {

    private final String remitente;
    private final JavaMailSenderImpl enviador;

    public CorreoPorSmtp(@Value("${app.correo.host:}") String host,
                         @Value("${app.correo.port:587}") int puerto,
                         @Value("${app.correo.usuario:}") String usuario,
                         @Value("${app.correo.clave:}") String clave,
                         @Value("${app.correo.remitente:}") String remitente,
                         @Value("${app.correo.starttls:true}") boolean starttls) {
        this.remitente = remitente == null ? "" : remitente.trim();
        if (host == null || host.isBlank() || this.remitente.isEmpty()) {
            this.enviador = null;
            log.info("Sin SMTP configurado: recuperar la contrasena y verificar el correo quedan apagados");
            return;
        }
        JavaMailSenderImpl s = new JavaMailSenderImpl();
        s.setHost(host.trim());
        s.setPort(puerto);
        if (usuario != null && !usuario.isBlank()) {
            s.setUsername(usuario);
            s.setPassword(clave);
        }
        Properties p = s.getJavaMailProperties();
        p.put("mail.transport.protocol", "smtp");
        p.put("mail.smtp.auth", String.valueOf(usuario != null && !usuario.isBlank()));
        p.put("mail.smtp.starttls.enable", String.valueOf(starttls));
        p.put("mail.smtp.connectiontimeout", "5000");
        p.put("mail.smtp.timeout", "5000");
        p.put("mail.smtp.writetimeout", "5000");
        s.setDefaultEncoding("UTF-8");
        this.enviador = s;
    }

    @Override
    public boolean disponible() {
        return enviador != null;
    }

    @Override
    public void enviar(String para, String asunto, String texto) {
        if (enviador == null) {
            throw new IllegalStateException("No hay SMTP configurado");
        }
        SimpleMailMessage m = new SimpleMailMessage();
        m.setFrom(remitente);
        m.setTo(para);
        m.setSubject(asunto);
        m.setText(texto);
        enviador.send(m);
    }
}
