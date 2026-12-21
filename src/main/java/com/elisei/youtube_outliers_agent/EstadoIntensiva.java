package com.elisei.youtube_outliers_agent;

import java.util.List;

/** Foto del estado de una búsqueda intensiva, que el navegador consulta cada pocos segundos. */
public record EstadoIntensiva(
        String fase,                    // EXPANDIENDO, BUSCANDO, CLASIFICANDO, TERMINADO o ERROR
        int frasesHechas,
        int frasesTotal,
        String fraseActual,
        int candidatos,                 // vídeos que ya han pasado los filtros numéricos
        int puntosGastados,
        List<OutlierRelevante> resultados,   // solo cuando fase = TERMINADO
        ResumenFiltros resumen,
        int descartadosIa,              // candidatos que la IA consideró que no tratan del tema
        boolean sinPuntos,
        boolean cuotaGoogleAgotada,
        boolean limiteAlcanzado,        // se paró por el tope de puntos de una búsqueda intensiva
        boolean iaFalloClasificando,    // la IA no pudo clasificar: se devuelven los candidatos sin filtrar
        String error
) {}
