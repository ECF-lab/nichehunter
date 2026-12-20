package com.elisei.youtube_outliers_agent;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record YoutubeVideoStatsResponse(List<VideoStatsItem> items) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record VideoStatsItem(String id, Statistics statistics, ContentDetails contentDetails) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Statistics(Long viewCount, Long likeCount, Long commentCount) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ContentDetails(String duration) {}
}