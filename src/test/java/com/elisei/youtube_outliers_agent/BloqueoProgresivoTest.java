package com.elisei.youtube_outliers_agent;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BloqueoProgresivoTest {

    private static final long MINUTO = Duration.ofMinutes(1).toMillis();
    private static final Duration UN_DIA = Duration.ofDays(1);

    private void gastarCinco(BloqueoProgresivo b, long ahora) {
        for (int i = 0; i < 5; i++) assertTrue(b.permitir("k", ahora));
        assertFalse(b.permitir("k", ahora));
    }

    @Test
    void cadaTandaDeFallosBloqueaElDoble() {
        BloqueoProgresivo b = new BloqueoProgresivo(5, UN_DIA);
        long ahora = 1_000_000;
        for (long minutos = 5; minutos <= 640; minutos *= 2) {
            gastarCinco(b, ahora);
            assertFalse(b.permitir("k", ahora + minutos * MINUTO - 1));
            ahora += minutos * MINUTO;
        }
    }

    @Test
    void nuncaPasaDe24Horas() {
        BloqueoProgresivo b = new BloqueoProgresivo(5, UN_DIA);
        long maximo = UN_DIA.toMillis();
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
    void pasarseDePeticionesBloqueaLaIpEnteraDiezMinutos() throws Exception {
        long[] ahora = {1_000_000};
        LimiteIntentosFilter filtro = new LimiteIntentosFilter(() -> ahora[0]);
        for (int i = 0; i < 300; i++) assertEquals(200, pedir(filtro, "10.0.0.1", "/login"));
        assertEquals(429, pedir(filtro, "10.0.0.1", "/login"));
        assertEquals(429, pedir(filtro, "10.0.0.1", "/images/logo.png"));
        assertEquals(200, pedir(filtro, "10.0.0.2", "/login"));
        ahora[0] += 10 * MINUTO - 1;
        assertEquals(429, pedir(filtro, "10.0.0.1", "/login"));
        ahora[0] += 2;
        assertEquals(200, pedir(filtro, "10.0.0.1", "/login"));
    }

    private int pedir(LimiteIntentosFilter filtro, String ip, String ruta) throws Exception {
        MockHttpServletRequest peticion = new MockHttpServletRequest("GET", ruta);
        peticion.setServletPath(ruta);
        peticion.addHeader("X-Real-IP", ip);
        MockHttpServletResponse respuesta = new MockHttpServletResponse();
        filtro.doFilter(peticion, respuesta, new MockFilterChain());
        return respuesta.getStatus();
    }

    @Test
    void conElContadorLlenoNoSeVetaANadieNuevo() throws Exception {
        LimiteIntentosFilter filtro = new LimiteIntentosFilter(() -> 1_000_000L);
        for (int i = 0; i < 50_000; i++) pedir(filtro, "10." + (i >> 16) + "." + ((i >> 8) & 255) + "." + (i & 255), "/login");
        for (int i = 0; i < 3; i++) assertEquals(200, pedir(filtro, "192.168.1.1", "/login"));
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
