package com.elisei.youtube_outliers_agent;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

/** Envía correos con la API de Resend (HTTPS: Railway no deja usar SMTP en los planes baratos). */
@Service
class CorreoService {

    private static final Logger log = LoggerFactory.getLogger(CorreoService.class);

    /**
     * Cada tipo de correo lleva su propia cuenta, para que unos no bloqueen a otros. La espera entre
     * envíos es menor que la vida del enlace: quien lo pida siempre tiene uno válido en el buzón.
     */
    enum Tipo {
        RECUPERAR(Duration.ofMinutes(20), 0, false),
        REENVIO(Duration.ofMinutes(20), 0, true),
        CONFIRMAR(Duration.ZERO, 10, true),
        AVISO(Duration.ofHours(12), 0, true);

        private final long espera;
        private final int porDia;
        private final boolean cupoComun;

        Tipo(Duration espera, int porDia, boolean cupoComun) {
            this.espera = espera.toMillis();
            this.porDia = porDia;
            this.cupoComun = cupoComun;
        }
    }

    private static final long UN_DIA = Duration.ofDays(1).toMillis();
    private final Map<String, Deque<Long>> enviados = new HashMap<>();
    // Todo menos recuperar contraseña comparte este cupo: así siempre queda margen para recuperar.
    private final Deque<Long> comunes = new ArrayDeque<>();
    private final int maximoComun;

    private final String clave;
    private final String remitente;
    private final RestClient cliente;
    // Se envía aparte para que la página tarde lo mismo exista o no la cuenta.
    private final ThreadPoolExecutor cola = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(100),
            (tarea, c) -> LoggerFactory.getLogger(CorreoService.class).warn("Cola de correo llena: se descarta un envío"));

    CorreoService(@Value("${resend.api.key:}") String clave,
                  @Value("${resend.api.url:https://api.resend.com}") String url,
                  @Value("${correo.remitente:NicheHunter <no-reply@nichehunter.fyi>}") String remitente,
                  @Value("${correo.max.dia:60}") int maximoComun) {
        this.maximoComun = maximoComun;
        this.clave = clave;
        this.remitente = remitente;
        this.cliente = ClientesHttp.con(15).baseUrl(url).build();
    }

    boolean activado() {
        return !clave.isBlank();
    }

    private synchronized boolean dentroDelTope(Tipo tipo, String para) {
        long ahora = System.currentTimeMillis();
        if (enviados.size() > 10_000) enviados.values().removeIf(d -> d.isEmpty() || d.peekLast() < ahora - UN_DIA);
        Deque<Long> envios = enviados.computeIfAbsent(tipo + "|" + para, k -> new ArrayDeque<>());
        while (!envios.isEmpty() && envios.peekFirst() < ahora - UN_DIA) envios.pollFirst();
        while (!comunes.isEmpty() && comunes.peekFirst() < ahora - UN_DIA) comunes.pollFirst();
        if (!envios.isEmpty() && ahora - envios.peekLast() < tipo.espera) return false;
        if (tipo.porDia > 0 && envios.size() >= tipo.porDia) return false;
        if (tipo.cupoComun) {
            if (comunes.size() >= maximoComun) {
                LoggerFactory.getLogger(CorreoService.class).warn("Cupo diario de correos agotado");
                return false;
            }
            comunes.add(ahora);
        }
        envios.add(ahora);
        return true;
    }

    /** Solo para las pruebas. */
    synchronized void olvidarLimites() {
        enviados.clear();
        comunes.clear();
    }

    void enviar(Tipo tipo, String para, String asunto, String texto) {
        // En silencio: quien lo pide recibe la misma respuesta de siempre.
        if (!dentroDelTope(tipo, para)) return;
        cola.execute(() -> {
            try {
                cliente.post().uri("/emails")
                        .header("Authorization", "Bearer " + clave)
                        .header("User-Agent", "NicheHunter/1.0")
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(Map.of("from", remitente, "to", List.of(para), "subject", asunto, "text", texto))
                        .retrieve().toBodilessEntity();
            } catch (RuntimeException e) {
                log.warn("No se pudo enviar un correo: {}", RegistroSeguro.describir(e));
            }
        });
    }
}
