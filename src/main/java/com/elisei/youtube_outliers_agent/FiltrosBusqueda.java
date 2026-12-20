package com.elisei.youtube_outliers_agent;

import java.time.LocalDate;

public record FiltrosBusqueda(
        String query,
        double ratioMinimo,
        long vistasMinimas,
        String tipoContenido,
        Long subsMinimo,
        Long subsMaximo,
        LocalDate canalCreadoDesde,
        LocalDate canalCreadoHasta,
        LocalDate videoPublicadoDesde,
        LocalDate videoPublicadoHasta,
        String idioma
) {}
