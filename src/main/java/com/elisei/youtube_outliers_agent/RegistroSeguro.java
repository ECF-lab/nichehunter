package com.elisei.youtube_outliers_agent;

import java.util.regex.Pattern;

/** Describe errores para el registro sin dejar escritas claves de API ni direcciones de correo. */
final class RegistroSeguro {

    private static final int LARGO_MAXIMO = 300;
    private static final Pattern PARAMETRO_CLAVE = Pattern.compile("(?i)([?&]key=)[^&\\s\"']+");
    private static final Pattern CLAVE_SUELTA = Pattern.compile("AIza[0-9A-Za-z_\\-]+|sk-[0-9A-Za-z_\\-]{8,}|re_[0-9A-Za-z_]{8,}");
    private static final Pattern DIRECCION = Pattern.compile("[^\\s\"'<>(),:]+@[^\\s\"'<>(),:]+");

    private RegistroSeguro() {}

    /** Tipo y mensaje de cada causa, y la primera línea de nuestro código por la que pasó. */
    static String describir(Throwable error) {
        StringBuilder sb = new StringBuilder();
        Throwable e = error;
        for (int i = 0; e != null && i < 4; i++, e = e.getCause()) {
            if (i > 0) sb.append(" <- causa: ");
            sb.append(e.getClass().getSimpleName()).append(": ").append(limpiar(e.getMessage()));
        }
        for (StackTraceElement paso : error.getStackTrace()) {
            if (paso.getClassName().startsWith("com.elisei.")) {
                sb.append(" (en ").append(paso.getFileName()).append(':').append(paso.getLineNumber()).append(')');
                break;
            }
        }
        return sb.toString();
    }

    private static String limpiar(String mensaje) {
        if (mensaje == null) return "sin mensaje";
        String m = PARAMETRO_CLAVE.matcher(mensaje).replaceAll("$1[OCULTO]");
        m = CLAVE_SUELTA.matcher(m).replaceAll("[OCULTO]").replaceAll("\\s+", " ");
        m = DIRECCION.matcher(m).replaceAll("[EMAIL]");
        return m.length() > LARGO_MAXIMO ? m.substring(0, LARGO_MAXIMO) + "..." : m;
    }
}
