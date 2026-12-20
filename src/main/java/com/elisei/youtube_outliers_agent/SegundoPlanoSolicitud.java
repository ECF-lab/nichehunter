package com.elisei.youtube_outliers_agent;

import java.time.LocalDate;

public record SegundoPlanoSolicitud(
        FiltrosBusqueda filtros,
        LocalDate fechaInicio,
        LocalDate fechaFin,
        Integer horaInicio,
        Integer horaFin,
        int frecuenciaMinutos,
        boolean empezarAhora
) {}