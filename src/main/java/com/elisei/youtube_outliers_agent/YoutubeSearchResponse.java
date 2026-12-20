package com.elisei.youtube_outliers_agent;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record YoutubeSearchResponse(String nextPageToken, List<SearchItem> items) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SearchItem(VideoId id, Snippet snippet) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record VideoId(String videoId) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Snippet(String publishedAt, String channelId, String title, String channelTitle) {}
}