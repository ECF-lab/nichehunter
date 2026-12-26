package com.elisei.youtube_outliers_agent;

import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/** Clientes HTTP que nunca se quedan esperando para siempre. */
final class ClientesHttp {

    private ClientesHttp() {}

    static RestClient.Builder con(int segundosRespuesta) {
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(Duration.ofSeconds(10));
        fabrica.setReadTimeout(Duration.ofSeconds(segundosRespuesta));
        return RestClient.builder().requestFactory(fabrica);
    }
}
