package com.elisei.youtube_outliers_agent;

public record OutlierResultado(
        Long id,
        String titulo,
        String canal,
        long vistas,
        long suscriptores,
        String canalCreadoEn,
        String videoUrl,
        String thumbnailUrl,
        boolean esShort,
        double ratio
) {}