package com.elisei.youtube_outliers_agent;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Bloqueo que se alarga con la insistencia: cada tanda de fallos bloquea el doble que la anterior
 * (5 min, 10, 20, 40...) hasta un máximo. Vive en memoria: se borra al reiniciar el servidor.
 */
final class BloqueoProgresivo {

    private static final long PRIMERO = Duration.ofMinutes(5).toMillis();
    private static final long OLVIDO_SIN_BLOQUEOS = Duration.ofDays(1).toMillis();
    private static final long OLVIDO_CON_BLOQUEOS = Duration.ofDays(30).toMillis();
    private static final int MAX_ENTRADAS = 50_000;

    private record Estado(int intentos, int nivel, long hasta, long ultimo) {
        boolean caducado(long ahora) {
            return ahora > Math.max(hasta, ultimo) + (nivel == 0 ? OLVIDO_SIN_BLOQUEOS : OLVIDO_CON_BLOQUEOS);
        }
    }

    private final int umbral;
    private final long maximo;
    private final Map<String, Estado> estados = new ConcurrentHashMap<>();
    private volatile long ultimaPurga;

    BloqueoProgresivo(int umbral, Duration maximo) {
        this.umbral = umbral;
        this.maximo = maximo.toMillis();
    }

    /** Apunta el intento antes de comprobar la contraseña. Devuelve false si la clave está bloqueada. */
    boolean permitir(String clave, long ahora) {
        if (estados.size() >= MAX_ENTRADAS && !estados.containsKey(clave)) {
            if (ahora - ultimaPurga > 10_000) {
                ultimaPurga = ahora;
                estados.values().removeIf(e -> e.caducado(ahora));
                // Si aún está lleno, salen los que nunca han llegado a bloquearse.
                if (estados.size() >= MAX_ENTRADAS) estados.values().removeIf(e -> e.nivel() == 0);
            }
            // Si aun así no cabe, no se sigue: quedan los demás límites.
            if (estados.size() >= MAX_ENTRADAS) return true;
        }
        boolean[] permitido = {false};
        estados.compute(clave, (k, previo) -> {
            Estado e = previo == null || previo.caducado(ahora) ? new Estado(0, 0, 0, ahora) : previo;
            if (ahora < e.hasta()) return e;
            permitido[0] = true;
            int intentos = e.intentos() + 1;
            if (intentos < umbral) return new Estado(intentos, e.nivel(), e.hasta(), ahora);
            long espera = Math.min(maximo, PRIMERO << Math.min(e.nivel(), 30));
            return new Estado(0, e.nivel() + 1, ahora + espera, ahora);
        });
        return permitido[0];
    }

    /** El intento apuntado no era un fallo: se descuenta. */
    void devolver(String clave) {
        estados.computeIfPresent(clave, (k, e) -> {
            if (e.intentos() > 0) return new Estado(e.intentos() - 1, e.nivel(), e.hasta(), e.ultimo());
            // Era el intento que acababa de disparar el bloqueo: se deshace.
            return e.nivel() > 0 ? new Estado(umbral - 1, e.nivel() - 1, 0, e.ultimo()) : e;
        });
    }

    void olvidar(String clave) {
        estados.remove(clave);
    }
}
