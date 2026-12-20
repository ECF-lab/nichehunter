package com.elisei.youtube_outliers_agent;

/**
 * Cuántos vídeos se revisaron y por qué filtro se descartó cada uno (en el orden en que se aplican:
 * se cuenta solo el primer filtro que lo descarta). Sirve para que el usuario sepa qué filtro aflojar.
 */
public record ResumenFiltros(
        int revisados,
        int sinDatos,
        int porVistas,
        int porSubs,
        int porFechaCanal,
        int porFechaVideo,
        int porTipo,
        int porRatio
) {}
