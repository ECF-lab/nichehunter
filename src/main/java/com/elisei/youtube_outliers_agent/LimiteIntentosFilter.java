package com.elisei.youtube_outliers_agent;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Limita los intentos de inicio de sesión y de registro.
 * Los contadores viven en memoria: se reinician al reiniciar el servidor.
 * No es un @Component a propósito: solo lo usa la cadena de Spring Security.
 */
public class LimiteIntentosFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(LimiteIntentosFilter.class);

    private static final Duration VENTANA_LOGIN = Duration.ofMinutes(15);
    private static final Duration VENTANA_LARGA = Duration.ofHours(1);
    private static final int MAX_LOGIN_IP_Y_EMAIL = 5;
    private static final int MAX_LOGIN_IP = 20;
    private static final int MAX_LOGIN_EMAIL = 50;
    private static final int MAX_REGISTRO_IP = 10;

    private static final int MAX_CANJE_IP = 10;
    private static final int MAX_CUENTA_IP = 10;

    private record Contador(long caduca, int intentos) {}

    private final Map<String, Contador> contadores = new ConcurrentHashMap<>();

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if ("POST".equals(request.getMethod())) {
            String ruta = request.getServletPath();
            if ("/login".equals(ruta) && !permitirLogin(request)) {
                bloquear(request, response, "/login");
                return;
            }
            if ("/api/auth/registro".equals(ruta)
                    && !permitir("registro:" + ip(request), MAX_REGISTRO_IP, VENTANA_LARGA)) {
                bloquear(request, response, "/registro");
                return;
            }
            if ("/api/auth/canjear-codigo".equals(ruta)
                    && !permitir("canje:" + ip(request), MAX_CANJE_IP, VENTANA_LARGA)) {
                response.setContentType("application/json;charset=UTF-8");
                response.getWriter().write("{\"ok\":false,\"error\":\"Demasiados intentos. Espera una hora.\"}");
                return;
            }
            if (ruta.startsWith("/cuenta/") && !permitir("cuenta:" + ip(request), MAX_CUENTA_IP, VENTANA_LOGIN)) {
                bloquear(request, response, "/cuenta");
                return;
            }
        }
        chain.doFilter(request, response);
    }

    /**
     * Cada intento se apunta antes de comprobar la contraseña, para que muchas peticiones
     * a la vez no se cuelen. Si el inicio de sesión sale bien, se descuenta en loginCorrecto.
     */
    private boolean permitirLogin(HttpServletRequest request) {
        String ip = ip(request);
        String email = email(request);
        return permitir("login:" + ip + "|" + email, MAX_LOGIN_IP_Y_EMAIL, VENTANA_LOGIN)
                && permitir("login-ip:" + ip, MAX_LOGIN_IP, VENTANA_LOGIN)
                && permitir("login-email:" + email, MAX_LOGIN_EMAIL, VENTANA_LARGA);
    }

    public void loginCorrecto(HttpServletRequest request) {
        String ip = ip(request);
        String email = email(request);
        contadores.remove("login:" + ip + "|" + email);
        descontar("login-ip:" + ip);
        descontar("login-email:" + email);
    }

    private boolean permitir(String clave, int maximo, Duration ventana) {
        long ahora = System.currentTimeMillis();
        if (contadores.size() > 10_000) {
            contadores.values().removeIf(c -> c.caduca() < ahora);
        }
        Contador nuevo = contadores.compute(clave, (k, c) ->
                c == null || c.caduca() < ahora
                        ? new Contador(ahora + ventana.toMillis(), 1)
                        : new Contador(c.caduca(), Math.min(c.intentos() + 1, maximo + 1)));
        return nuevo.intentos() <= maximo;
    }

    private void descontar(String clave) {
        contadores.computeIfPresent(clave, (k, c) -> new Contador(c.caduca(), Math.max(c.intentos() - 1, 0)));
    }

    private void bloquear(HttpServletRequest request, HttpServletResponse response, String pagina) throws IOException {
        log.warn("Demasiados intentos en {} desde {}", pagina, ip(request));
        response.sendRedirect(request.getContextPath() + pagina + "?bloqueado");
    }

    /** En Railway la IP real llega en X-Real-IP (la pone su proxy). En local no existe esa cabecera. */
    private static String ip(HttpServletRequest request) {
        String real = request.getHeader("X-Real-IP");
        return real != null && !real.isBlank() && real.length() <= 45 ? real.trim() : request.getRemoteAddr();
    }

    private static String email(HttpServletRequest request) {
        String email = request.getParameter("email");
        if (email == null) return "";
        email = email.trim().toLowerCase();
        return email.length() > 200 ? email.substring(0, 200) : email;
    }
}
