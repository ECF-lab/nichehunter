package com.elisei.youtube_outliers_agent;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record YoutubeChannelResponse(List<ChannelItem> items) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ChannelItem(String id, Snippet snippet, Statistics statistics) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Snippet(String publishedAt) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Statistics(Long subscriberCount) {}
}