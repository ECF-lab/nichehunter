package com.elisei.youtube_outliers_agent;

import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

@Service
public class SegundoPlanoService {

    private final VideoOutlierRepository videoOutlierRepository;

    public SegundoPlanoService(VideoOutlierRepository videoOutlierRepository) {
        this.videoOutlierRepository = videoOutlierRepository;
    }

    // ---------- Historial (lo que guardó el antiguo segundo plano) ----------

    public List<HistorialItem> obtenerHistorial(Long usuarioId) {
        return listar(usuarioId, VideoOutlier::estaEnHistorial);
    }

    public void borrarHistorial(List<Long> ids, Long usuarioId) {
        for (VideoOutlier v : videoOutlierRepository.findAllById(ids.stream().limit(500).toList())) {
            if (!Objects.equals(v.getUsuarioId(), usuarioId)) continue; // de otro usuario, no se toca
            if (v.estaEnMisBusquedas()) {
                v.setDeSegundoPlano(false);
                videoOutlierRepository.save(v);
            } else {
                videoOutlierRepository.delete(v);
            }
        }
    }

    // ---------- Mis búsquedas ----------

    public List<HistorialItem> obtenerMisBusquedas(Long usuarioId) {
        return listar(usuarioId, VideoOutlier::estaEnMisBusquedas);
    }

    public void borrarMisBusquedas(List<Long> ids, Long usuarioId) {
        for (VideoOutlier v : videoOutlierRepository.findAllById(ids.stream().limit(500).toList())) {
            if (!Objects.equals(v.getUsuarioId(), usuarioId)) continue;
            if (v.estaEnHistorial()) {
                v.setGuardadoManual(false);
                videoOutlierRepository.save(v);
            } else {
                videoOutlierRepository.delete(v);
            }
        }
    }

    private List<HistorialItem> listar(Long usuarioId, java.util.function.Predicate<VideoOutlier> filtro) {
        return videoOutlierRepository.findByUsuarioId(usuarioId).stream()
                .filter(filtro)
                .sorted(Comparator.comparing(VideoOutlier::getDetectedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(200)
                .map(this::aHistorialItem)
                .collect(Collectors.toList());
    }

    private HistorialItem aHistorialItem(VideoOutlier v) {
        return new HistorialItem(
                v.getId(),
                v.getTitle(),
                v.getChannelName(),
                v.getViewCount() != null ? v.getViewCount() : 0L,
                v.getSubscriberCount() != null ? v.getSubscriberCount() : 0L,
                v.getChannelCreatedAt() != null ? v.getChannelCreatedAt().toString() : "",
                v.getVideoUrl(),
                v.getThumbnailUrl(),
                v.getEsShort() != null ? v.getEsShort() : false,
                v.getRatio() != null ? v.getRatio() : 0.0
        );
    }
}
