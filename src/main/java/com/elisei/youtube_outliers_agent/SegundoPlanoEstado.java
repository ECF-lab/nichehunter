package com.elisei.youtube_outliers_agent;

import java.time.LocalDate;

public record SegundoPlanoEstado(
        boolean activa,
        String nicho,
        LocalDate fechaInicio,
        LocalDate fechaFin,
        Integer horaInicio,
        Integer horaFin,
        Integer frecuenciaMinutos
) {}