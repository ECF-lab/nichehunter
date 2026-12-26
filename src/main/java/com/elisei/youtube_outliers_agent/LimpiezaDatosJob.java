package com.elisei.youtube_outliers_agent;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/** Cada noche borra los vídeos de hace más de 30 días y las cuentas sin confirmar de hace más de 7. */
@Component
public class LimpiezaDatosJob {

    private final VideoOutlierRepository videoOutlierRepository;

    private final UsuarioRepository usuarioRepository;

    public LimpiezaDatosJob(VideoOutlierRepository videoOutlierRepository, UsuarioRepository usuarioRepository) {
        this.videoOutlierRepository = videoOutlierRepository;
        this.usuarioRepository = usuarioRepository;
    }

    @Scheduled(cron = "0 0 3 * * *")
    @org.springframework.transaction.annotation.Transactional
    public void limpiarDatosAntiguos() {
        LocalDateTime limite = LocalDateTime.now().minusDays(30);
        videoOutlierRepository.deleteByDetectedAtBefore(limite);
        // Solo las que siguen sin confirmar: la consulta no puede alcanzar a una confirmada.
        usuarioRepository.borrarPendientesAnterioresA(LocalDateTime.now().minusDays(7));
    }
}
