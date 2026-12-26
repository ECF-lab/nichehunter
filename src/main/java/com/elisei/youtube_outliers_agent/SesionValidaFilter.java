package com.elisei.youtube_outliers_agent;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Cierra las sesiones que ya no deberían valer: cuenta borrada o contraseña cambiada en otro sitio.
 * No es un @Component a propósito: solo lo usa la cadena de Spring Security.
 */
public class SesionValidaFilter extends OncePerRequestFilter {

    private static final String HUELLA = "huellaSesion";

    private final UsuarioRepository usuarioRepository;

    public SesionValidaFilter(UsuarioRepository usuarioRepository) {
        this.usuarioRepository = usuarioRepository;
    }

    /** Recuerda con qué contraseña (su huella) se abrió la sesión. */
    public void marcar(HttpServletRequest request, String email) {
        usuarioRepository.findByEmail(email)
                .ifPresent(u -> request.getSession().setAttribute(HUELLA, u.getPasswordHash()));
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String ruta = request.getServletPath();
        return ruta.startsWith("/images/") || ruta.startsWith("/legal/") || "/favicon.ico".equals(ruta);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken)) {
            Usuario u = usuarioRepository.findByEmail(auth.getName()).orElse(null);
            HttpSession sesion = request.getSession(false);
            Object huella = sesion == null ? null : sesion.getAttribute(HUELLA);
            if (u == null || (huella != null && !huella.equals(u.getPasswordHash()))) {
                if (sesion != null) sesion.invalidate();
                SecurityContextHolder.clearContext();
                if (request.getServletPath().startsWith("/api/")) {
                    // setStatus y no sendError: sendError acabaría redirigiendo al login.
                    response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                } else {
                    response.sendRedirect(request.getContextPath() + "/login?caducada");
                }
                return;
            }
            if (huella == null) request.getSession().setAttribute(HUELLA, u.getPasswordHash());
        }
        chain.doFilter(request, response);
    }
}
