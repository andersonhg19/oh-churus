package com.ohchurus.auth.security;

import com.ohchurus.auth.repository.UserRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * ¿Sigue valiendo un token que ya paso la firma y la caducidad?
 *
 * Vale si la cuenta existe, esta activa y su version de sesiones
 * (oc_auth_user.token_version, V11) es la que el token lleva firmada en el
 * claim "ver". Cambiar o recuperar la contrasena y borrar la cuenta suben la
 * version (User.revocarSesiones); desactivar una cuenta tambien la deja fuera.
 *
 * Un token sin "ver" (emitido antes de V11) cuenta como version 0: los que ya
 * estaban abiertos al desplegar siguen valiendo hasta que caduquen o hasta el
 * primer cambio de contrasena.
 *
 * Es una lectura por clave primaria en cada peticion autenticada de
 * auth-service, que recibe pocas. budget-service no tiene esta base: le
 * pregunta a auth-service (POST /v1/auth/sesion) y guarda la respuesta un rato.
 */
@Component
public class SesionesVigentes {

    private final UserRepository usuarios;

    public SesionesVigentes(UserRepository usuarios) {
        this.usuarios = usuarios;
    }

    @Transactional(readOnly = true)
    public boolean esVigente(Long userId, Integer versionDelToken) {
        if (userId == null) return false;
        int version = versionDelToken == null ? 0 : versionDelToken;
        return usuarios.findByIdAndActiveTrue(userId)
                .map(u -> (u.getTokenVersion() == null ? 0 : u.getTokenVersion()) == version)
                .orElse(false);
    }
}
