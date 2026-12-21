package com.elisei.youtube_outliers_agent;

import java.time.LocalDate;

public record SegundoPlanoSolicitud(
        FiltrosBusqueda filtros,
        LocalDate fechaInicio,
        LocalDate fechaFin,
        Integer horaInicio,
        Integer horaFin,
        int frecuenciaMinutos,
        boolean empezarAhora,
        String zonaHoraria   // zona del navegador del usuario (ej. America/Mexico_City); null en clientes antiguos
) {}