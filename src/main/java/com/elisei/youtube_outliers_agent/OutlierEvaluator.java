package com.elisei.youtube_outliers_agent;

import org.springframework.stereotype.Component;

@Component
public class OutlierEvaluator {

    /**
     * Decide si un vídeo es outlier solo por ratio (vistas / suscriptores).
     * La edad del canal ya NO se decide aquí: la controla el usuario con los filtros
     * "Canal creado desde / hasta", que se aplican en OutlierSearchService.
     */
    public boolean esOutlier(Long subscriberCount, Long viewCount, double ratioMinimo) {
        if (subscriberCount == null || viewCount == null) {
            return false;
        }

        long subsParaRatio = Math.max(subscriberCount, 1);
        boolean superaRatio = viewCount >= subsParaRatio * ratioMinimo;
        boolean superaPisoMinimo = subscriberCount > 0 || viewCount >= 1000;

        return superaRatio && superaPisoMinimo;
    }
}
