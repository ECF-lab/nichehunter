package com.elisei.youtube_outliers_agent;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/** Cada noche borra los vídeos guardados hace más de 30 días. */
@Component
public class LimpiezaDatosJob {

    private final VideoOutlierRepository videoOutlierRepository;

    public LimpiezaDatosJob(VideoOutlierRepository videoOutlierRepository) {
        this.videoOutlierRepository = videoOutlierRepository;
    }

    @Scheduled(cron = "0 0 3 * * *")
    @org.springframework.transaction.annotation.Transactional
    public void limpiarDatosAntiguos() {
        LocalDateTime limite = LocalDateTime.now().minusDays(30);
        videoOutlierRepository.deleteByDetectedAtBefore(limite);
    }
}
