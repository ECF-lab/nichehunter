package com.elisei.youtube_outliers_agent;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Bloquea las búsquedas (y análisis) si el usuario no tiene acceso activo (admin o acceso temporal vigente).
 * Devuelve HTTP 402 Payment Required con JSON { "accesoActivo": false }.
 * El frontend lo captura y muestra la pantalla de "canjea un código o suscríbete".
 */
@Configuration
public class AccesoActivoInterceptor implements WebMvcConfigurer {

    private final UsuarioRepository usuarioRepository;
    private final CodigoAccesoService codigoAccesoService;

    public AccesoActivoInterceptor(UsuarioRepository usuarioRepository, CodigoAccesoService codigoAccesoService) {
        this.usuarioRepository = usuarioRepository;
        this.codigoAccesoService = codigoAccesoService;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
                Authentication auth = SecurityContextHolder.getContext().getAuthentication();
                if (auth == null || !auth.isAuthenticated() || "anonymousUser".equals(auth.getPrincipal())) {
                    return true; // que lo bloquee Spring Security con 401
                }
                Usuario u = usuarioRepository.findByEmail(auth.getName()).orElse(null);
                if (u == null) { // sesión de una cuenta que ya no existe
                    response.setStatus(401);
                    return false;
                }
                if (codigoAccesoService.tieneAccesoActivo(u)) return true;

                response.setStatus(402); // Payment Required
                response.setContentType("application/json;charset=UTF-8");
                response.getWriter().write("{\"accesoActivo\":false,\"error\":\"Tu acceso ha expirado. Canjea un código o suscríbete.\"}");
                return false;
            }
        }).addPathPatterns(
                "/api/outliers/buscar",
                "/api/outliers/intensiva",
                "/api/outliers/intensiva/**",
                "/api/outliers/analizar"
        );
    }
}
