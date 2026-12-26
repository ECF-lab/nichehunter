package com.elisei.youtube_outliers_agent;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Comprobaciones en el servidor de lo que llega desde el navegador. */
final class Validaciones {

    static final int MAX_NICHO = 200;
    static final int MAX_VIDEOS_ANALISIS = 10;

    private static final Set<String> TIPOS = Set.of("TODOS", "SHORTS", "VIDEOS");
    private static final Pattern IDIOMA = Pattern.compile("[a-zA-Z]{2}(-[a-zA-Z]{2,4})?");
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_=-]{1,200}");
    private static final Pattern VIDEO = Pattern.compile("https://(www\\.)?youtube\\.com/(watch\\?v=|shorts/)[A-Za-z0-9_-]{5,20}");
    private static final Pattern MINIATURA = Pattern.compile("https://(i\\.ytimg\\.com|img\\.youtube\\.com|yt3\\.ggpht\\.com)/[A-Za-z0-9_./?=&-]{1,200}");
    private static final Set<String> CONTRASENAS_COMUNES = Set.of(
            "12345678", "123456789", "1234567890", "password", "password1", "qwertyui", "qwerty123",
            "11111111", "00000000", "contraseña", "contrasena", "abc12345", "iloveyou", "youtube123");

    private Validaciones() {}

    private static ResponseStatusException mal(String motivo) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, motivo);
    }

    /** Devuelve los filtros ya limpios o lanza un error 400. */
    static FiltrosBusqueda filtros(FiltrosBusqueda f) {
        // Las llaves se quitan: la librería HTTP las interpreta como huecos de una plantilla.
        String nicho = f.query() == null ? "" : f.query().replace('{', ' ').replace('}', ' ').trim();
        if (nicho.isEmpty() || nicho.length() > MAX_NICHO) throw mal("El nicho debe tener entre 1 y " + MAX_NICHO + " caracteres.");
        if (!(f.ratioMinimo() >= 0 && f.ratioMinimo() <= 1_000_000)) throw mal("Ratio no válido.");
        if (f.vistasMinimas() < 0) throw mal("Las vistas no pueden ser negativas.");
        if ((f.subsMinimo() != null && f.subsMinimo() < 0) || (f.subsMaximo() != null && f.subsMaximo() < 0)) {
            throw mal("Los suscriptores no pueden ser negativos.");
        }
        String tipo = f.tipoContenido() == null ? "TODOS" : f.tipoContenido().toUpperCase();
        if (!TIPOS.contains(tipo)) throw mal("Tipo de contenido no válido.");
        String idioma = f.idioma() == null || f.idioma().isBlank() ? null : f.idioma().trim();
        if (idioma != null && !IDIOMA.matcher(idioma).matches()) throw mal("Idioma no válido.");
        for (LocalDate fecha : new LocalDate[]{f.canalCreadoDesde(), f.canalCreadoHasta(),
                f.videoPublicadoDesde(), f.videoPublicadoHasta()}) {
            if (fecha != null && (fecha.getYear() < 2005 || fecha.isAfter(LocalDate.now().plusDays(1)))) {
                throw mal("Las fechas deben estar entre 2005 y hoy.");
            }
        }
        return new FiltrosBusqueda(nicho, f.ratioMinimo(), f.vistasMinimas(), tipo, f.subsMinimo(), f.subsMaximo(),
                f.canalCreadoDesde(), f.canalCreadoHasta(), f.videoPublicadoDesde(), f.videoPublicadoHasta(), idioma);
    }

    static String pageToken(String token) {
        if (token == null || token.isBlank()) return null;
        if (!TOKEN.matcher(token).matches()) throw mal("Página no válida.");
        return token;
    }

    static void analisis(AnalisisSolicitud s) {
        if (s.proveedor() == null || !(s.proveedor().equalsIgnoreCase("GEMINI") || s.proveedor().equalsIgnoreCase("CHATGPT"))) {
            throw mal("Proveedor no válido.");
        }
        if (s.claveCliente() != null && (s.claveCliente().length() > 300 || !s.claveCliente().matches("[\\x21-\\x7E]*"))) {
            throw mal("Clave no válida.");
        }
        List<OutlierResultado> videos = s.videos();
        if (videos == null || videos.isEmpty() || videos.size() > MAX_VIDEOS_ANALISIS) {
            throw mal("Elige entre 1 y " + MAX_VIDEOS_ANALISIS + " vídeos.");
        }
        for (OutlierResultado v : videos) {
            if (v == null || v.videoUrl() == null || !VIDEO.matcher(v.videoUrl()).matches()
                    || v.thumbnailUrl() == null || !MINIATURA.matcher(v.thumbnailUrl()).matches()
                    || (v.titulo() != null && v.titulo().length() > 500)
                    || (v.canal() != null && v.canal().length() > 200)) {
                throw mal("Vídeo no válido.");
            }
        }
    }

    // Solo una dirección suelta: sin nombres, ángulos, comas ni espacios que el servicio de correo
    // pudiera interpretar como otro destinatario.
    private static final java.util.regex.Pattern EMAIL = java.util.regex.Pattern.compile(
            "[a-z0-9._%+'-]{1,64}@([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,24}");

    static boolean emailValido(String email) {
        return email.length() <= 254 && EMAIL.matcher(email).matches();
    }

    /** Devuelve el motivo del rechazo, o null si la contraseña vale. */
    static String errorContrasena(String password) {
        if (password == null || password.length() < 8) return "La contraseña debe tener al menos 8 caracteres.";
        // BCrypt solo admite 72 bytes.
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) return "La contraseña es demasiado larga (máximo 72 caracteres).";
        if (CONTRASENAS_COMUNES.contains(password.toLowerCase())) return "Esa contraseña es demasiado común. Elige otra.";
        return null;
    }
}
