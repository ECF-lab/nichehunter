package com.elisei.youtube_outliers_agent;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Límites de abuso: intentos de acceso, ritmo de peticiones y tamaño de lo que se envía.
 * Los contadores viven en memoria: se reinician al reiniciar el servidor.
 * No es un @Component a propósito: solo lo usa la cadena de Spring Security.
 */
public class LimiteIntentosFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(LimiteIntentosFilter.class);

    private static final Duration VENTANA_GENERAL = Duration.ofMinutes(1);
    private static final Duration VENTANA_LOGIN = Duration.ofMinutes(15);
    // La espera por contraseñas falladas se va doblando, con un máximo de 24 horas.
    private final BloqueoProgresivo porCuenta = new BloqueoProgresivo(5, Duration.ofDays(1));
    private final BloqueoProgresivo porIp = new BloqueoProgresivo(20, Duration.ofDays(1));
    private static final Duration VENTANA_LARGA = Duration.ofHours(1);
    private static final int MAX_PETICIONES_MINUTO = 300;
    private static final Duration VETO = Duration.ofMinutes(10);
    private static final int MAX_LOGIN_EMAIL = 50;
    private static final int MAX_REGISTRO_IP = 10;
    static final String RECUPERADA = "cuentaRecuperada";
    private static final int MAX_RECUPERAR_IP = 5;
    private static final int MAX_RECUPERAR_IP_DIA = 20;
    private static final int MAX_CANJE_IP = 10;
    private static final int MAX_CUENTA_IP = 10;
    private static final int MAX_CONTADORES = 50_000;
    private static final int MAX_CUERPO = 100_000;

    private record Contador(long caduca, int intentos) {}

    private final Map<String, Contador> contadores = new ConcurrentHashMap<>();
    private volatile long ultimaPurga;
    private final Map<String, Contador> ritmo = new ConcurrentHashMap<>();
    private final Map<String, Contador> vetos = new ConcurrentHashMap<>();
    private volatile long ultimaPurgaRitmo;
    private final LongSupplier reloj;

    public LimiteIntentosFilter() {
        this(System::currentTimeMillis);
    }

    LimiteIntentosFilter(LongSupplier reloj) {
        this.reloj = reloj;
    }

    /** Parejas IP y email que ya entraron bien: a ellas no les afecta el tope por email. */
    private final Set<String> conocidos = Collections.newSetFromMap(Collections.synchronizedMap(
            new LinkedHashMap<String, Boolean>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Boolean> e) {
                    return size() > 10_000;
                }
            }));

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String ruta = request.getServletPath();
        // Una IP que se pasa del límite queda fuera del todo (páginas, API e imágenes) durante 10 minutos.
        String veto = "veto:" + ip(request);
        long ahora = reloj.getAsLong();
        Contador vetada = vetos.get(veto);
        if (vetada != null && vetada.caduca() > ahora) {
            rechazar(response, vetada.caduca() - ahora);
            return;
        }
        if (!ruta.startsWith("/images/") && !"/favicon.ico".equals(ruta) && excedeRitmo(ip(request), ahora)) {
            if (vetos.size() >= MAX_CONTADORES) vetos.values().removeIf(c -> c.caduca() < ahora);
            if (vetos.size() < MAX_CONTADORES) vetos.put(veto, new Contador(ahora + VETO.toMillis(), 1));
            log.warn("IP bloqueada 10 minutos por exceso de peticiones: {}", ip(request));
            rechazar(response, VETO.toMillis());
            return;
        }
        if ("POST".equals(request.getMethod())) {
            if ("/login".equals(ruta) && !permitirLogin(request)) {
                bloquear(request, response, "/login");
                return;
            }
            if ("/api/auth/registro".equals(ruta)
                    && !permitir("registro:" + ip(request), MAX_REGISTRO_IP, VENTANA_LARGA)) {
                bloquear(request, response, "/registro");
                return;
            }
            // Tope por IP y por email: nadie puede llenar de correos el buzón de otro.
            if (("/olvide".equals(ruta) || "/reenviar".equals(ruta))
                    // Por email no se bloquea: cualquiera podría gastar el cupo de otro.
                    && !(permitir(ruta + ":" + ip(request), MAX_RECUPERAR_IP, VENTANA_LARGA)
                    && permitir(ruta + "-dia:" + ip(request), MAX_RECUPERAR_IP_DIA, Duration.ofDays(1)))) {
                bloquear(request, response, ruta);
                return;
            }
            if ("/confirmar".equals(ruta)
                    && !permitir("confirmar:" + ip(request), MAX_CUENTA_IP, VENTANA_LARGA)) {
                bloquear(request, response, "/reenviar");
                return;
            }
            if ("/restablecer".equals(ruta)
                    && !permitir("restablecer:" + ip(request), MAX_CUENTA_IP, VENTANA_LARGA)) {
                bloquear(request, response, "/olvide");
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
        // Los formularios ya los limita Tomcat; el resto de cuerpos (JSON) se limita aquí.
        String tipo = request.getContentType();
        if (ruta.startsWith("/api/") && tipo != null && !tipo.startsWith("application/x-www-form-urlencoded")) {
            byte[] cuerpo = request.getInputStream().readNBytes(MAX_CUERPO + 1);
            if (cuerpo.length > MAX_CUERPO) {
                response.setStatus(413);
                return;
            }
            chain.doFilter(conCuerpo(request, cuerpo), response);
            return;
        }
        chain.doFilter(request, response);
        // Quien demuestra con el enlace que el correo es suyo ya no tiene que esperar.
        if (request.getAttribute(RECUPERADA) instanceof String email) {
            porCuenta.olvidar(ip(request) + "|" + email);
            contadores.remove("login-email:" + email);
            // Desde aquí ya no le afectan los fallos que otros hagan con su email.
            conocidos.add(ip(request) + "|" + email);
        }
    }

    private static void rechazar(HttpServletResponse response, long faltan) {
        response.setStatus(429);
        response.setHeader("Retry-After", Long.toString((faltan + 999) / 1000));
    }

    private static HttpServletRequest conCuerpo(HttpServletRequest request, byte[] cuerpo) {
        return new HttpServletRequestWrapper(request) {
            private final ByteArrayInputStream datos = new ByteArrayInputStream(cuerpo);
            private final ServletInputStream entrada = new ServletInputStream() {
                @Override public int read() { return datos.read(); }
                @Override public int read(byte[] b, int off, int len) { return datos.read(b, off, len); }
                @Override public boolean isFinished() { return datos.available() == 0; }
                @Override public boolean isReady() { return true; }
                @Override public void setReadListener(ReadListener l) { throw new UnsupportedOperationException(); }
            };

            @Override public ServletInputStream getInputStream() { return entrada; }

            @Override public BufferedReader getReader() {
                return new BufferedReader(new InputStreamReader(entrada, StandardCharsets.UTF_8));
            }
        };
    }

    /**
     * Cada intento se apunta antes de comprobar la contraseña, para que muchas peticiones
     * a la vez no se cuelen. Primero el tope por IP: una IP bloqueada no crea más contadores.
     */
    private boolean permitirLogin(HttpServletRequest request) {
        String ip = ip(request);
        String email = email(request);
        long ahora = reloj.getAsLong();
        if (!porIp.permitir(ip, ahora)) return false;
        if (!porCuenta.permitir(ip + "|" + email, ahora)) {
            porIp.devolver(ip);
            return false;
        }
        // Así nadie puede dejar fuera al dueño fallando aposta con su email.
        return conocidos.contains(ip + "|" + email)
                || permitir("login-email:" + email, MAX_LOGIN_EMAIL, VENTANA_LARGA);
    }

    public void loginCorrecto(HttpServletRequest request) {
        String ip = ip(request);
        String email = email(request);
        conocidos.add(ip + "|" + email);
        porCuenta.olvidar(ip + "|" + email);
        porIp.devolver(ip);
        descontar("login-email:" + email);
    }

    /** Con el mapa lleno se deja pasar: no saber contar a alguien no es motivo para vetarlo. */
    private boolean excedeRitmo(String ip, long ahora) {
        if (ritmo.size() >= MAX_CONTADORES && !ritmo.containsKey(ip)) {
            if (ahora - ultimaPurgaRitmo > 10_000) {
                ultimaPurgaRitmo = ahora;
                ritmo.values().removeIf(c -> c.caduca() < ahora);
            }
            if (ritmo.size() >= MAX_CONTADORES) return false;
        }
        return ritmo.compute(ip, (k, c) -> c == null || c.caduca() < ahora
                ? new Contador(ahora + VENTANA_GENERAL.toMillis(), 1)
                : new Contador(c.caduca(), Math.min(c.intentos() + 1, MAX_PETICIONES_MINUTO + 1)))
                .intentos() > MAX_PETICIONES_MINUTO;
    }

    private boolean permitir(String clave, int maximo, Duration ventana) {
        long ahora = reloj.getAsLong();
        if (contadores.size() >= MAX_CONTADORES && !contadores.containsKey(clave)) {
            if (ahora - ultimaPurga > 10_000) {
                ultimaPurga = ahora;
                contadores.values().removeIf(c -> c.caduca() < ahora);
            }
            if (contadores.size() >= MAX_CONTADORES) return false;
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
    static String ip(HttpServletRequest request) {
        String real = request.getHeader("X-Real-IP");
        String ip = real != null && real.trim().matches("[0-9a-fA-F:.]{2,45}") ? real.trim() : request.getRemoteAddr();
        // En IPv6 una sola persona tiene millones de direcciones: se cuenta el bloque /64.
        if (ip.indexOf(':') >= 0) {
            try {
                return HexFormat.of().formatHex(InetAddress.getByName(ip).getAddress(), 0, 8);
            } catch (Exception e) {
                return ip;
            }
        }
        return ip;
    }

    private static String email(HttpServletRequest request) {
        String email = request.getParameter("email");
        if (email == null) return "";
        email = email.trim().toLowerCase();
        return email.length() > 200 ? email.substring(0, 200) : email;
    }
}
