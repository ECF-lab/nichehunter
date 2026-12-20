package com.elisei.youtube_outliers_agent;

import java.util.List;

/**
 * Lo que devuelve /api/outliers/buscar al frontend.
 * - resultados: outliers encontrados en esta pulsación.
 * - siguientePagina: pageToken de YouTube para "Volver a buscar" (null = no hay más).
 * - sinPuntos: true si la búsqueda se paró antes de tiempo porque el usuario se quedó sin puntos.
 */
public record ResultadoBusqueda(
        List<OutlierResultado> resultados,
        String siguientePagina,
        boolean sinPuntos
) {}
