package com.elisei.youtube_outliers_agent;

import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

@Service
public class SegundoPlanoService {

    private final BusquedaProgramadaRepository busquedaProgramadaRepository;
    private final VideoOutlierRepository videoOutlierRepository;
    private final OutlierSearchService outlierSearchService;

    public SegundoPlanoService(BusquedaProgramadaRepository busquedaProgramadaRepository,
                               VideoOutlierRepository videoOutlierRepository,
                               OutlierSearchService outlierSearchService) {
        this.busquedaProgramadaRepository = busquedaProgramadaRepository;
        this.videoOutlierRepository = videoOutlierRepository;
        this.outlierSearchService = outlierSearchService;
    }

    public SegundoPlanoEstado activar(SegundoPlanoSolicitud solicitud, Long usuarioId) {
        BusquedaProgramada bp = busquedaProgramadaRepository.findByUsuarioId(usuarioId)
                .orElseGet(BusquedaProgramada::new);

        bp.setUsuarioId(usuarioId);
        bp.setActiva(true);

        FiltrosBusqueda f = solicitud.filtros();
        bp.setNicho(f.query());
        bp.setRatioMinimo(f.ratioMinimo());
        bp.setVistasMinimas(f.vistasMinimas());
        bp.setTipo(f.tipoContenido());
        bp.setSubsMinimo(f.subsMinimo());
        bp.setSubsMaximo(f.subsMaximo());
        bp.setCanalDesde(f.canalCreadoDesde());
        bp.setCanalHasta(f.canalCreadoHasta());
        bp.setVideoDesde(f.videoPublicadoDesde());
        bp.setVideoHasta(f.videoPublicadoHasta());
        bp.setIdioma(f.idioma());

        bp.setHoraInicio(solicitud.horaInicio());
        bp.setHoraFin(solicitud.horaFin());
        bp.setFechaInicio(solicitud.fechaInicio());
        bp.setFechaFin(solicitud.fechaFin());
        bp.setFrecuenciaMinutos(solicitud.frecuenciaMinutos());
        bp.setZonaHoraria(zonaValida(solicitud.zonaHoraria()));

        // Filtros nuevos = búsqueda nueva: se empieza otra vez por la primera página.
        bp.setPageToken(null);

        busquedaProgramadaRepository.save(bp);

        if (solicitud.empezarAhora()) {
            ejecutarYGuardar(f, usuarioId);
            marcarEjecutado(usuarioId);
        }

        return obtenerEstado(usuarioId);
    }

    /** Devuelve la zona si es un identificador IANA válido; si no, null (se usará UTC). */
    private static String zonaValida(String zona) {
        if (zona == null || zona.isBlank()) return null;
        try {
            return java.time.ZoneId.of(zona.trim()).getId();
        } catch (Exception e) {
            return null;
        }
    }

    public void detener(Long usuarioId) {
        busquedaProgramadaRepository.findByUsuarioId(usuarioId).ifPresent(bp -> {
            bp.setActiva(false);
            busquedaProgramadaRepository.save(bp);
            System.out.println("[SEGUNDO PLANO usuario=" + usuarioId + "] DESACTIVADO por el usuario");
        });
    }

    public SegundoPlanoEstado obtenerEstado(Long usuarioId) {
        return busquedaProgramadaRepository.findByUsuarioId(usuarioId)
                .map(bp -> new SegundoPlanoEstado(
                        bp.isActiva(),
                        bp.getNicho(),
                        bp.getFechaInicio(),
                        bp.getFechaFin(),
                        bp.getHoraInicio(),
                        bp.getHoraFin(),
                        bp.getFrecuenciaMinutos()
                ))
                .orElse(new SegundoPlanoEstado(false, null, null, null, null, null, null));
    }

    public void marcarEjecutado(Long usuarioId) {
        busquedaProgramadaRepository.findByUsuarioId(usuarioId).ifPresent(bp -> {
            bp.setUltimaEjecucion(LocalDateTime.now());
            busquedaProgramadaRepository.save(bp);
        });
    }

    public FiltrosBusqueda aFiltros(BusquedaProgramada bp) {
        return new FiltrosBusqueda(
                bp.getNicho(),
                bp.getRatioMinimo(),
                bp.getVistasMinimas(),
                bp.getTipo(),
                bp.getSubsMinimo(),
                bp.getSubsMaximo(),
                bp.getCanalDesde(),
                bp.getCanalHasta(),
                bp.getVideoDesde(),
                bp.getVideoHasta(),
                bp.getIdioma()
        );
    }

    // ---------- Historial (solo segundo plano) ----------

    public List<HistorialItem> obtenerHistorial(Long usuarioId) {
        return listar(usuarioId, VideoOutlier::estaEnHistorial);
    }

    public void borrarHistorial(List<Long> ids, Long usuarioId) {
        for (VideoOutlier v : videoOutlierRepository.findAllById(ids)) {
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
        for (VideoOutlier v : videoOutlierRepository.findAllById(ids)) {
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
        return videoOutlierRepository.findAll().stream()
                .filter(v -> Objects.equals(v.getUsuarioId(), usuarioId))
                .filter(filtro)
                .sorted(Comparator.comparing(VideoOutlier::getDetectedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(200)
                .map(this::aHistorialItem)
                .collect(Collectors.toList());
    }

    // ---------- Ejecución en segundo plano ----------

    public void ejecutarYGuardar(FiltrosBusqueda filtros, Long usuarioId) {
        BusquedaProgramada bp = busquedaProgramadaRepository.findByUsuarioId(usuarioId).orElse(null);
        String token = bp != null ? bp.getPageToken() : null;

        ResultadoBusqueda resultado = outlierSearchService.buscarOutliers(filtros, token, true, usuarioId);

        if (bp != null) {
            bp.setPageToken(resultado.siguientePagina());
            busquedaProgramadaRepository.save(bp);
        }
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
