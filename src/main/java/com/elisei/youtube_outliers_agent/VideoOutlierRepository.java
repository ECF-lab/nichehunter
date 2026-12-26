package com.elisei.youtube_outliers_agent;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.Optional;

public interface VideoOutlierRepository extends JpaRepository<VideoOutlier, Long> {
    boolean existsByVideoId(String videoId);
    Optional<VideoOutlier> findByVideoId(String videoId);
    Optional<VideoOutlier> findFirstByVideoId(String videoId);

    // Buscar un vídeo ya guardado por este usuario para no duplicarlo
    Optional<VideoOutlier> findFirstByVideoIdAndUsuarioId(String videoId, Long usuarioId);

    void deleteByDetectedAtBefore(LocalDateTime fecha);

    void deleteByUsuarioId(Long usuarioId);
    java.util.List<VideoOutlier> findByUsuarioId(Long usuarioId);
}
