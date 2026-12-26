package com.elisei.youtube_outliers_agent;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BloqueoProgresivoTest {

    private static final long MINUTO = Duration.ofMinutes(1).toMillis();
    private static final Duration CINCO_ANIOS = Duration.ofDays(5 * 365);

    private void gastarCinco(BloqueoProgresivo b, long ahora) {
        for (int i = 0; i < 5; i++) assertTrue(b.permitir("k", ahora));
        assertFalse(b.permitir("k", ahora));
    }

    @Test
    void cadaTandaDeFallosBloqueaElDoble() {
        BloqueoProgresivo b = new BloqueoProgresivo(5, CINCO_ANIOS);
        long ahora = 1_000_000;
        for (long minutos = 5; minutos <= 640; minutos *= 2) {
            gastarCinco(b, ahora);
            assertFalse(b.permitir("k", ahora + minutos * MINUTO - 1));
            ahora += minutos * MINUTO;
        }
    }

    @Test
    void llegaAAniosYNoPasaDelMaximo() {
        BloqueoProgresivo b = new BloqueoProgresivo(5, CINCO_ANIOS);
        long maximo = CINCO_ANIOS.toMillis();
        long ahora = 1_000_000;
        // Cada vez vuelve a fallar justo al terminar el castigo.
        for (int tanda = 0; tanda < 40; tanda++) {
            gastarCinco(b, ahora);
            long espera = Math.min(maximo, (5 * MINUTO) << Math.min(tanda, 30));
            assertFalse(b.permitir("k", ahora + espera - 1));
            ahora += espera;
        }
        assertTrue(b.permitir("k", ahora));
    }

    @Test
    void acertarBorraElHistorialYDescontarNoBloquea() {
        BloqueoProgresivo b = new BloqueoProgresivo(5, Duration.ofDays(1));
        gastarCinco(b, 1000);
        b.olvidar("k");
        assertTrue(b.permitir("k", 1000));
        for (int i = 0; i < 100; i++) {
            assertTrue(b.permitir("ip", 1000));
            b.devolver("ip");
        }
    }
}
