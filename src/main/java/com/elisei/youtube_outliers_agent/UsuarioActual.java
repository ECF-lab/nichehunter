package com.elisei.youtube_outliers_agent;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Helper para saber quién es el usuario autenticado en la petición HTTP actual.
 * Lo usamos en servicios y controladores que tienen que filtrar datos por dueño.
 */
@Component
public class UsuarioActual {

    private final UsuarioRepository usuarioRepository;

    public UsuarioActual(UsuarioRepository usuarioRepository) {
        this.usuarioRepository = usuarioRepository;
    }

    /** Devuelve el id del usuario autenticado, o lanza excepción si no hay sesión. */
    public Long getId() {
        return getUsuario().getId();
    }

    public Usuario getUsuario() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || "anonymousUser".equals(auth.getPrincipal())) {
            throw new IllegalStateException("No hay usuario autenticado en el contexto de seguridad.");
        }
        String email = auth.getName();
        return usuarioRepository.findByEmail(email)
                .orElseThrow(() -> new IllegalStateException("El usuario de la sesión no está en la base de datos."));
    }
}
