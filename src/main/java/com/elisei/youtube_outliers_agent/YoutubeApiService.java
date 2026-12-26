package com.elisei.youtube_outliers_agent;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class YoutubeApiService {

    private final RestClient restClient;
    private final String apiKey;

    /** Búsquedas al día entre todos los usuarios. La cuota gratuita de Google ronda las 100. */
    private final int topeDiario;
    private java.time.LocalDate diaCupo;
    private int usadasHoy;

    public YoutubeApiService(@Value("${youtube.api.key}") String apiKey,
                             @Value("${youtube.api.url}") String url,
                             @Value("${youtube.busquedas.dia}") int topeDiario) {
        this.apiKey = apiKey;
        this.topeDiario = topeDiario;
        this.restClient = ClientesHttp.con(20).baseUrl(url).build();
    }

    /** Aparta una búsqueda del cupo del día. false = ya no quedan. Se reinicia al reiniciar el servidor. */
    public synchronized boolean reservarBusqueda() {
        // La cuota de Google se renueva a medianoche de California.
        java.time.LocalDate hoy = java.time.LocalDate.now(java.time.ZoneId.of("America/Los_Angeles"));
        if (!hoy.equals(diaCupo)) {
            diaCupo = hoy;
            usadasHoy = 0;
        }
        if (usadasHoy >= topeDiario) return false;
        usadasHoy++;
        return true;
    }

    /** Devuelve al cupo una búsqueda que al final no se hizo. */
    public synchronized void liberarBusqueda() {
        if (usadasHoy > 0) usadasHoy--;
    }

    /**
     * @param publishedAfter  fecha-hora RFC 3339 (ej. 2026-01-01T00:00:00Z) o null
     * @param publishedBefore fecha-hora RFC 3339 o null
     * @param order           "date" (más recientes primero) o "viewCount" (más vistos primero)
     * @param soloCortos      true = pide a YouTube solo vídeos de menos de 4 minutos (para Shorts)
     */
    public YoutubeSearchResponse searchVideos(String query, String pageToken, String idioma,
                                              String publishedAfter, String publishedBefore,
                                              String order, boolean soloCortos) {
        return restClient.get()
                .uri(uriBuilder -> {
                    uriBuilder
                            .path("/search")
                            .queryParam("part", "snippet")
                            .queryParam("q", query)
                            .queryParam("type", "video")
                            .queryParam("order", order)
                            .queryParam("maxResults", 50)
                            .queryParam("key", apiKey);
                    if (pageToken != null) {
                        uriBuilder.queryParam("pageToken", pageToken);
                    }
                    if (idioma != null && !idioma.isBlank()) {
                        uriBuilder.queryParam("relevanceLanguage", idioma);
                    }
                    if (publishedAfter != null) {
                        uriBuilder.queryParam("publishedAfter", publishedAfter);
                    }
                    if (publishedBefore != null) {
                        uriBuilder.queryParam("publishedBefore", publishedBefore);
                    }
                    if (soloCortos) {
                        uriBuilder.queryParam("videoDuration", "short");
                    }
                    return uriBuilder.build();
                })
                .retrieve()
                .body(YoutubeSearchResponse.class);
    }

    public YoutubeVideoStatsResponse getVideoStats(List<String> videoIds) {
        String idsUnidos = String.join(",", videoIds);
        return restClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/videos")
                        .queryParam("part", "statistics,contentDetails")
                        .queryParam("id", idsUnidos)
                        .queryParam("key", apiKey)
                        .build())
                .retrieve()
                .body(YoutubeVideoStatsResponse.class);
    }

    /**
     * Descripción y etiquetas de los vídeos (part=snippet). Cuesta 1 unidad de cuota por cada llamada de hasta 50 vídeos,
     * no cuenta como búsqueda. Devuelve un mapa videoId -> snippet (con "description" y "tags" si existen).
     */
    public Map<String, Map<String, Object>> getVideoSnippets(List<String> videoIds) {
        Map<String, Map<String, Object>> resultado = new HashMap<>();
        for (int i = 0; i < videoIds.size(); i += 50) {
            String idsUnidos = String.join(",", videoIds.subList(i, Math.min(i + 50, videoIds.size())));
            Map<?, ?> respuesta = restClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/videos")
                            .queryParam("part", "snippet")
                            .queryParam("id", idsUnidos)
                            .queryParam("key", apiKey)
                            .build())
                    .retrieve()
                    .body(Map.class);
            if (respuesta != null && respuesta.get("items") instanceof List<?> items) {
                for (Object it : items) {
                    if (it instanceof Map<?, ?> m && m.get("id") != null && m.get("snippet") instanceof Map<?, ?> sn) {
                        Map<String, Object> copia = new HashMap<>();
                        for (Map.Entry<?, ?> e : sn.entrySet()) copia.put(String.valueOf(e.getKey()), e.getValue());
                        resultado.put(String.valueOf(m.get("id")), copia);
                    }
                }
            }
        }
        return resultado;
    }

    public YoutubeChannelResponse getChannelInfo(List<String> channelIds) {
        String idsUnidos = String.join(",", channelIds);
        return restClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/channels")
                        .queryParam("part", "snippet,statistics")
                        .queryParam("id", idsUnidos)
                        .queryParam("key", apiKey)
                        .build())
                .retrieve()
                .body(YoutubeChannelResponse.class);
    }
}
