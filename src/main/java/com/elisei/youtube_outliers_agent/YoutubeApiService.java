package com.elisei.youtube_outliers_agent;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.List;

@Service
public class YoutubeApiService {

    private final RestClient restClient;
    private final String apiKey;

    public YoutubeApiService(@Value("${youtube.api.key}") String apiKey) {
        this.apiKey = apiKey;
        this.restClient = RestClient.create("https://www.googleapis.com/youtube/v3");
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
