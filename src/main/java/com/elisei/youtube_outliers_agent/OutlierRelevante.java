package com.elisei.youtube_outliers_agent;

/** Un outlier de la búsqueda intensiva: los mismos datos que OutlierResultado más el motivo que dio la IA. */
public record OutlierRelevante(
        Long id,
        String titulo,
        String canal,
        long vistas,
        long suscriptores,
        String canalCreadoEn,
        String videoUrl,
        String thumbnailUrl,
        boolean esShort,
        double ratio,
        String motivo
) {
    public static OutlierRelevante de(OutlierResultado o, String motivo) {
        return new OutlierRelevante(o.id(), o.titulo(), o.canal(), o.vistas(), o.suscriptores(),
                o.canalCreadoEn(), o.videoUrl(), o.thumbnailUrl(), o.esShort(), o.ratio(), motivo);
    }
}
