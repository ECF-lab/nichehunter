package com.elisei.youtube_outliers_agent;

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

    private final String clave;
    private final String remitente;
    private final RestClient cliente;
    // Se envía aparte para que la página tarde lo mismo exista o no la cuenta.
    private final ThreadPoolExecutor cola = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(100), new ThreadPoolExecutor.DiscardPolicy());

    CorreoService(@Value("${resend.api.key:}") String clave,
                  @Value("${resend.api.url:https://api.resend.com}") String url,
                  @Value("${correo.remitente:NicheHunter <no-reply@nichehunter.fyi>}") String remitente) {
        this.clave = clave;
        this.remitente = remitente;
        this.cliente = ClientesHttp.con(15).baseUrl(url).build();
    }

    boolean activado() {
        return !clave.isBlank();
    }

    void enviar(String para, String asunto, String texto) {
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
