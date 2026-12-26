package com.elisei.youtube_outliers_agent;

import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Service
public class OutlierSearchService {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(OutlierSearchService.class);

    // Páginas de YouTube que se revisan como máximo en cada pulsación de "Buscar" / "Volver a buscar".
    // Cuántas páginas de YouTube se recorren como máximo por pulsación, y cuántos outliers se intenta
    // reunir antes de parar. Cada página es 1 de las 100 llamadas diarias a search.list que da Google por defecto (5 páginas = 5 llamadas).
    private static final int MAX_PAGINAS_POR_BUSQUEDA = 5;
    private static final int OBJETIVO_RESULTADOS = 50;
    private static final int DURACION_MAXIMA_SHORT_SEGUNDOS = 183;
    private static final String ORDEN_POR_VISTAS = "viewCount";
    private static final String ORDEN_POR_RELEVANCIA = "relevance";

    private final YoutubeApiService youtubeApiService;
    private final OutlierEvaluator outlierEvaluator;
    private final VideoOutlierRepository videoOutlierRepository;
    private final PuntosService puntosService;

    public OutlierSearchService(YoutubeApiService youtubeApiService,
                                OutlierEvaluator outlierEvaluator,
                                VideoOutlierRepository videoOutlierRepository,
                                PuntosService puntosService) {
        this.youtubeApiService = youtubeApiService;
        this.outlierEvaluator = outlierEvaluator;
        this.videoOutlierRepository = videoOutlierRepository;
        this.puntosService = puntosService;
    }

    /**
     * Busca outliers revisando hasta MAX_PAGINAS_POR_BUSQUEDA páginas de YouTube a partir de pageTokenInicial
     * (null = desde la primera). Revisa siempre todas las páginas permitidas (salvo que YouTube no tenga más).
     *
     * Devuelve TODOS los outliers que cumplen los filtros (aunque ya estuvieran guardados),
     * pero solo inserta en la base de datos los vídeos que no existían. Si ya existían,
     * únicamente se les añade la marca de origen (segundo plano o búsqueda manual).
     */
    public ResultadoBusqueda buscarOutliers(FiltrosBusqueda filtros, String pageTokenInicial, boolean desdeSegundoPlano, Long usuarioId) {
        return buscarOutliers(filtros, pageTokenInicial, desdeSegundoPlano, usuarioId, MAX_PAGINAS_POR_BUSQUEDA);
    }

    /** Igual que la anterior, pero con un máximo de páginas elegido por quien llama (la búsqueda intensiva pide pocas por frase). */
    public ResultadoBusqueda buscarOutliers(FiltrosBusqueda filtros, String pageTokenInicial, boolean desdeSegundoPlano, Long usuarioId, int maxPaginas) {
        List<OutlierResultado> encontrados = new ArrayList<>();
        Set<String> vistosEnEstaBusqueda = new HashSet<>();

        // La ventana de fechas del vídeo se manda a YouTube (no solo se filtra después).
        String publishedAfter = filtros.videoPublicadoDesde() != null
                ? filtros.videoPublicadoDesde().atStartOfDay(ZoneOffset.UTC).toInstant().toString()
                : null;
        String publishedBefore = filtros.videoPublicadoHasta() != null
                ? filtros.videoPublicadoHasta().plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toString()
                : null;

        // Un outlier es un vídeo con MUCHAS vistas para el tamaño de su canal. Por eso partimos de los
        // vídeos más vistos (dentro de la ventana de fechas) y luego nos quedamos con los de canales
        // pequeños/nuevos. Pedir los más recientes (order=date) traería vídeos casi sin vistas que no
        // pasan ni el mínimo de vistas ni el ratio, así que se piden siempre los más vistos.
        String orden = (publishedAfter != null || publishedBefore != null) ? ORDEN_POR_VISTAS : ORDEN_POR_RELEVANCIA;
        boolean soloCortos = "SHORTS".equalsIgnoreCase(filtros.tipoContenido());

        String pageToken = pageTokenInicial;
        String siguientePagina = null;
        int paginasRevisadas = 0;

        boolean sinPuntos = false;
        boolean cuotaAgotada = false;
        int revisados = 0, sinDatos = 0, porVistas = 0, porSubs = 0;
        int porFechaCanal = 0, porFechaVideo = 0, porTipo = 0, porRatio = 0;
        while (paginasRevisadas < maxPaginas) {
            // Cada página = 1 llamada a search.list = 1 punto.
            if (!youtubeApiService.reservarBusqueda()) {
                cuotaAgotada = true;
                log.warn("[BUSQUEDA usuario={}] parada: tope diario de búsquedas de la aplicación", usuarioId);
                break;
            }
            if (!puntosService.consumir(usuarioId, 1)) {
                youtubeApiService.liberarBusqueda();
                sinPuntos = true;
                log.warn("[BUSQUEDA usuario={} segundoPlano={}] parada: sin puntos", usuarioId, desdeSegundoPlano);
                break;
            }
            YoutubeSearchResponse searchResponse;
            try {
                searchResponse = pedirPagina(filtros, pageToken, publishedAfter, publishedBefore, orden, soloCortos, usuarioId);
            } catch (org.springframework.web.client.RestClientException ex) {
                // Si el fallo es nuestro o de Google, no se gasta el punto. Una petición mal formada (400) sí.
                if (!(ex instanceof HttpClientErrorException mala && mala.getStatusCode().value() == 400)) {
                    puntosService.devolver(usuarioId, 1);
                }
                if (ex instanceof HttpClientErrorException e && esCuotaAgotada(e)) {
                    cuotaAgotada = true;
                    log.warn("[BUSQUEDA usuario={} segundoPlano={}] parada: cuota diaria de YouTube agotada", usuarioId, desdeSegundoPlano);
                    break;
                }
                throw ex;
            }
            paginasRevisadas++;

            List<YoutubeSearchResponse.SearchItem> items = searchResponse.items();
            if (items == null || items.isEmpty()) {
                siguientePagina = null;
                break;
            }

            List<String> videoIds = items.stream().map(item -> item.id().videoId()).toList();
            List<String> channelIds = items.stream().map(item -> item.snippet().channelId()).distinct().toList();

            YoutubeVideoStatsResponse statsResponse = youtubeApiService.getVideoStats(videoIds);
            YoutubeChannelResponse channelResponse = youtubeApiService.getChannelInfo(channelIds);

            Map<String, YoutubeVideoStatsResponse.VideoStatsItem> statsPorId = new HashMap<>();
            for (YoutubeVideoStatsResponse.VideoStatsItem item : statsResponse.items()) {
                statsPorId.put(item.id(), item);
            }

            Map<String, YoutubeChannelResponse.ChannelItem> canalPorId = new HashMap<>();
            for (YoutubeChannelResponse.ChannelItem item : channelResponse.items()) {
                canalPorId.put(item.id(), item);
            }

            for (YoutubeSearchResponse.SearchItem item : items) {
                String videoId = item.id().videoId();
                String channelId = item.snippet().channelId();

                if (!vistosEnEstaBusqueda.add(videoId)) {
                    continue;
                }
                revisados++;

                YoutubeVideoStatsResponse.VideoStatsItem statsItem = statsPorId.get(videoId);
                YoutubeChannelResponse.ChannelItem canal = canalPorId.get(channelId);

                if (statsItem == null || canal == null || statsItem.statistics() == null || canal.statistics() == null) {
                    sinDatos++;
                    continue;
                }

                Long vistas = statsItem.statistics().viewCount();
                if (vistas == null || vistas < filtros.vistasMinimas()) {
                    porVistas++;
                    continue;
                }

                Long subs = canal.statistics().subscriberCount();
                if (subs == null) {
                    sinDatos++;
                    continue;
                }
                if ((filtros.subsMinimo() != null && subs < filtros.subsMinimo())
                        || (filtros.subsMaximo() != null && subs > filtros.subsMaximo())) {
                    porSubs++;
                    continue;
                }

                LocalDate fechaCanal = Instant.parse(canal.snippet().publishedAt()).atZone(ZoneOffset.UTC).toLocalDate();
                if ((filtros.canalCreadoDesde() != null && fechaCanal.isBefore(filtros.canalCreadoDesde()))
                        || (filtros.canalCreadoHasta() != null && fechaCanal.isAfter(filtros.canalCreadoHasta()))) {
                    porFechaCanal++;
                    continue;
                }

                LocalDate fechaVideo = Instant.parse(item.snippet().publishedAt()).atZone(ZoneOffset.UTC).toLocalDate();
                if ((filtros.videoPublicadoDesde() != null && fechaVideo.isBefore(filtros.videoPublicadoDesde()))
                        || (filtros.videoPublicadoHasta() != null && fechaVideo.isAfter(filtros.videoPublicadoHasta()))) {
                    porFechaVideo++;
                    continue;
                }

                boolean esShort = esContenidoShort(statsItem.contentDetails());

                if (("SHORTS".equalsIgnoreCase(filtros.tipoContenido()) && !esShort)
                        || ("VIDEOS".equalsIgnoreCase(filtros.tipoContenido()) && esShort)) {
                    porTipo++;
                    continue;
                }

                if (!outlierEvaluator.esOutlier(subs, vistas, filtros.ratioMinimo())) {
                    porRatio++;
                    continue;
                }

                long subsParaRatio = Math.max(subs, 1);
                double ratio = (double) vistas / subsParaRatio;

                VideoOutlier guardado = guardarOSincronizar(item, statsItem, canal, videoId, channelId,
                        filtros.query(), esShort, ratio, desdeSegundoPlano, usuarioId);

                encontrados.add(new OutlierResultado(
                        guardado.getId(),
                        item.snippet().title(),
                        item.snippet().channelTitle(),
                        vistas,
                        subs,
                        canal.snippet().publishedAt(),
                        "https://www.youtube.com/watch?v=" + videoId,
                        "https://img.youtube.com/vi/" + videoId + "/hqdefault.jpg",
                        esShort,
                        ratio
                ));
            }

            siguientePagina = searchResponse.nextPageToken();
            pageToken = siguientePagina;

            if (siguientePagina == null) {
                break;
            }
            // Ya tenemos suficientes para llenar la página: paramos y dejamos el resto para "Volver a buscar".
            if (encontrados.size() >= OBJETIVO_RESULTADOS) {
                break;
            }
        }

        ResumenFiltros resumen = new ResumenFiltros(revisados, sinDatos, porVistas, porSubs,
                porFechaCanal, porFechaVideo, porTipo, porRatio);
        return new ResultadoBusqueda(encontrados, siguientePagina, sinPuntos, resumen, cuotaAgotada);
    }

    /** True si el error 403 de Google significa que se agotó la cuota diaria (y no otro problema de permisos). */
    private boolean esCuotaAgotada(HttpClientErrorException e) {
        if (e.getStatusCode().value() != 403 && e.getStatusCode().value() != 429) return false;
        String cuerpo = e.getResponseBodyAsString();
        if (cuerpo == null) return false;
        String c = cuerpo.toLowerCase();
        return c.contains("quota") || c.contains("limitexceeded");
    }

    private YoutubeSearchResponse pedirPagina(FiltrosBusqueda filtros, String pageToken,
                                              String publishedAfter, String publishedBefore,
                                              String orden, boolean soloCortos, Long usuarioId) {
        try {
            return youtubeApiService.searchVideos(filtros.query(), pageToken, filtros.idioma(),
                    publishedAfter, publishedBefore, orden, soloCortos);
        } catch (HttpClientErrorException e) {
            // Un pageToken caducado o inválido da 400: empezamos de nuevo por la primera página.
            // Cualquier otro error (por ejemplo 403 por cuota agotada) se deja subir tal cual.
            // El segundo intento es otra búsqueda: también cuenta para el cupo del día.
            if (pageToken != null && e.getStatusCode().value() == 400 && puntosService.consumir(usuarioId, 1)
                    && youtubeApiService.reservarBusqueda()) {
                return youtubeApiService.searchVideos(filtros.query(), null, filtros.idioma(),
                        publishedAfter, publishedBefore, orden, soloCortos);
            }
            throw e;
        }
    }

    private boolean esContenidoShort(YoutubeVideoStatsResponse.ContentDetails contentDetails) {
        if (contentDetails == null || contentDetails.duration() == null) {
            return false;
        }
        try {
            Duration duracion = Duration.parse(contentDetails.duration());
            return duracion.getSeconds() <= DURACION_MAXIMA_SHORT_SEGUNDOS;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Si el vídeo no existe, lo inserta. Si ya existe, NO inserta otra fila: solo le añade la marca
     * de origen y rellena lo que le faltara (miniatura, tipo, ratio de filas antiguas incompletas).
     */
    private VideoOutlier guardarOSincronizar(YoutubeSearchResponse.SearchItem item,
                                             YoutubeVideoStatsResponse.VideoStatsItem statsItem,
                                             YoutubeChannelResponse.ChannelItem canal,
                                             String videoId,
                                             String channelId,
                                             String niche,
                                             boolean esShort,
                                             double ratio,
                                             boolean desdeSegundoPlano,
                                             Long usuarioId) {

        Optional<VideoOutlier> existente = videoOutlierRepository.findFirstByVideoIdAndUsuarioId(videoId, usuarioId);

        if (existente.isPresent()) {
            VideoOutlier v = existente.get();
            boolean cambiado = marcarOrigen(v, desdeSegundoPlano);
            if (v.getThumbnailUrl() == null) {
                v.setThumbnailUrl("https://img.youtube.com/vi/" + videoId + "/hqdefault.jpg");
                cambiado = true;
            }
            if (v.getEsShort() == null) {
                v.setEsShort(esShort);
                cambiado = true;
            }
            if (v.getRatio() == null || v.getRatio() == 0.0) {
                v.setRatio(ratio);
                cambiado = true;
            }
            return cambiado ? videoOutlierRepository.save(v) : v;
        }

        LocalDate fechaCreacionCanal = Instant.parse(canal.snippet().publishedAt())
                .atZone(ZoneOffset.UTC)
                .toLocalDate();

        LocalDateTime fechaPublicacionVideo = Instant.parse(item.snippet().publishedAt())
                .atZone(ZoneOffset.UTC)
                .toLocalDateTime();

        VideoOutlier entidad = new VideoOutlier();
        entidad.setVideoId(videoId);
        entidad.setVideoUrl("https://www.youtube.com/watch?v=" + videoId);
        entidad.setTitle(item.snippet().title());
        entidad.setChannelId(channelId);
        entidad.setChannelName(item.snippet().channelTitle());
        entidad.setChannelCreatedAt(fechaCreacionCanal);
        entidad.setSubscriberCount(canal.statistics().subscriberCount());
        entidad.setViewCount(statsItem.statistics().viewCount());
        entidad.setLikeCount(statsItem.statistics().likeCount());
        entidad.setCommentCount(statsItem.statistics().commentCount());
        entidad.setNiche(niche);
        entidad.setPublishedAt(fechaPublicacionVideo);
        entidad.setDetectedAt(LocalDateTime.now());
        entidad.setThumbnailUrl("https://img.youtube.com/vi/" + videoId + "/hqdefault.jpg");
        entidad.setEsShort(esShort);
        entidad.setRatio(ratio);
        entidad.setDeSegundoPlano(desdeSegundoPlano);
        entidad.setGuardadoManual(!desdeSegundoPlano);
        entidad.setUsuarioId(usuarioId);

        return videoOutlierRepository.save(entidad);
    }

    /** Devuelve true si ha cambiado alguna marca. */
    private boolean marcarOrigen(VideoOutlier v, boolean desdeSegundoPlano) {
        if (desdeSegundoPlano) {
            if (!Boolean.TRUE.equals(v.getDeSegundoPlano())) {
                v.setDeSegundoPlano(true);
                return true;
            }
            return false;
        }

        if (!Boolean.TRUE.equals(v.getGuardadoManual())) {
            // Fila antigua (sin marcas): hasta ahora se veía en el historial, así que se conserva ahí.
            if (v.estaEnHistorial() && !Boolean.TRUE.equals(v.getDeSegundoPlano())) {
                v.setDeSegundoPlano(true);
            }
            v.setGuardadoManual(true);
            return true;
        }
        return false;
    }
}
