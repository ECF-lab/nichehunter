package com.elisei.youtube_outliers_agent;

import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Búsqueda intensiva: en vez de buscar solo la palabra escrita, la IA genera muchas frases relacionadas,
 * se busca cada una en YouTube, se aplican los filtros numéricos de siempre y, al final, la IA lee los
 * candidatos que quedan (título, descripción y etiquetas) y se queda solo con los que de verdad tratan del tema.
 * Tarda minutos, así que corre en segundo plano y el navegador consulta el progreso.
 */
@Service
public class BusquedaIntensivaService {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(BusquedaIntensivaService.class);

    /** Máximo de candidatos que la IA lee (los de mayor ratio primero) para acotar coste y tiempo. */
    private static final int MAX_CANDIDATOS_IA = 150;
    private static final int PAGINAS_FRASE_ORIGINAL = 3;
    private static final long HORAS_GUARDADO = 2;

    /** Tope de puntos (páginas de búsqueda de YouTube) que puede gastar UNA búsqueda intensiva. */
    @Value("${intensiva.max.puntos:30}")
    private int maxPuntos;

    /** Cuántas frases relacionadas se piden a la IA. */
    @Value("${intensiva.frases:22}")
    private int numFrases;

    private final OutlierSearchService outlierSearchService;
    private final YoutubeApiService youtubeApiService;
    private final IaBusquedaService iaBusquedaService;
    private final PuntosService puntosService;

    private final ExecutorService ejecutor = Executors.newFixedThreadPool(2);
    private final Map<String, Trabajo> trabajos = new ConcurrentHashMap<>();

    public BusquedaIntensivaService(OutlierSearchService outlierSearchService,
                                    YoutubeApiService youtubeApiService,
                                    IaBusquedaService iaBusquedaService,
                                    PuntosService puntosService) {
        this.outlierSearchService = outlierSearchService;
        this.youtubeApiService = youtubeApiService;
        this.iaBusquedaService = iaBusquedaService;
        this.puntosService = puntosService;
    }

    /** Al apagar la app (por ejemplo en cada despliegue de Railway) se paran los hilos para que el proceso pueda cerrarse. */
    @PreDestroy
    public void cerrar() {
        ejecutor.shutdownNow();
    }

    public boolean iaConfigurada() {
        return iaBusquedaService.configurada();
    }

    /** Estado mutable de un trabajo. Los campos son volatile porque los escribe un hilo y los lee otro. */
    private static class Trabajo {
        final Long usuarioId;
        volatile boolean cancelado = false;
        final Instant creado = Instant.now();
        volatile String fase = "EXPANDIENDO";
        volatile int frasesHechas = 0;
        volatile int frasesTotal = 0;
        volatile String fraseActual = "";
        volatile int candidatos = 0;
        volatile int puntosGastados = 0;
        volatile List<OutlierRelevante> resultados = null;
        volatile ResumenFiltros resumen = null;
        volatile int descartadosIa = 0;
        volatile boolean sinPuntos = false;
        volatile boolean cuotaGoogleAgotada = false;
        volatile boolean limiteAlcanzado = false;
        volatile boolean iaFalloClasificando = false;
        volatile String error = null;

        Trabajo(Long usuarioId) { this.usuarioId = usuarioId; }

        boolean enCurso() { return !"TERMINADO".equals(fase) && !"ERROR".equals(fase); }

        EstadoIntensiva foto() {
            return new EstadoIntensiva(fase, frasesHechas, frasesTotal, fraseActual, candidatos, puntosGastados,
                    resultados, resumen, descartadosIa, sinPuntos, cuotaGoogleAgotada, limiteAlcanzado,
                    iaFalloClasificando, error);
        }
    }

    /** Arranca una búsqueda intensiva y devuelve su id. Si el usuario ya tiene una en curso, devuelve esa. */
    private static final int MAX_EN_COLA = 10;
    private static final int MAX_INICIOS_HORA = 5;
    private final Map<Long, java.util.Deque<Instant>> inicios = new java.util.HashMap<>();

    /** Lanza IllegalStateException con el motivo si no se puede empezar otra. */
    public synchronized String iniciar(FiltrosBusqueda filtros, Long usuarioId, boolean ingles) {
        limpiarAntiguos();
        for (Map.Entry<String, Trabajo> e : trabajos.entrySet()) {
            if (e.getValue().usuarioId.equals(usuarioId) && e.getValue().enCurso()) {
                return e.getKey();
            }
        }
        // Sin puntos no se llama a la IA.
        if (puntosService.puntosActuales(usuarioId) <= 0) {
            throw new IllegalStateException("No te quedan puntos hoy.");
        }
        if (trabajos.values().stream().filter(Trabajo::enCurso).count() >= MAX_EN_COLA) {
            throw new IllegalStateException("Hay demasiadas búsquedas intensivas en marcha. Prueba en unos minutos.");
        }
        java.util.Deque<Instant> mios = inicios.computeIfAbsent(usuarioId, k -> new java.util.ArrayDeque<>());
        Instant haceUnaHora = Instant.now().minusSeconds(3600);
        while (!mios.isEmpty() && mios.peekFirst().isBefore(haceUnaHora)) mios.pollFirst();
        if (mios.size() >= MAX_INICIOS_HORA) {
            throw new IllegalStateException("Máximo " + MAX_INICIOS_HORA + " búsquedas intensivas por hora.");
        }
        mios.addLast(Instant.now());

        String id = java.util.UUID.randomUUID().toString();
        Trabajo t = new Trabajo(usuarioId);
        trabajos.put(id, t);
        ejecutor.submit(() -> ejecutar(t, filtros, ingles));
        return id;
    }

    /** Id de la búsqueda intensiva más reciente del usuario (en curso o terminada), o null si no hay ninguna guardada. */
    /** Olvida los trabajos de una cuenta que se borra. */
    public void olvidar(Long usuarioId) {
        trabajos.values().stream().filter(t -> t.usuarioId.equals(usuarioId)).forEach(t -> t.cancelado = true);
        trabajos.values().removeIf(t -> t.cancelado && !t.enCurso());
    }

    public String idUltima(Long usuarioId) {
        String mejor = null;
        Instant mejorFecha = null;
        for (Map.Entry<String, Trabajo> e : trabajos.entrySet()) {
            if (!e.getValue().usuarioId.equals(usuarioId)) continue;
            if (mejorFecha == null || e.getValue().creado.isAfter(mejorFecha)) {
                mejor = e.getKey();
                mejorFecha = e.getValue().creado;
            }
        }
        return mejor;
    }

    /** Devuelve el estado, o null si no existe o no es de ese usuario. */
    public EstadoIntensiva estado(String id, Long usuarioId) {
        Trabajo t = trabajos.get(id);
        if (t == null || !t.usuarioId.equals(usuarioId)) return null;
        return t.foto();
    }

    private void limpiarAntiguos() {
        Instant limite = Instant.now().minusSeconds(HORAS_GUARDADO * 3600);
        trabajos.entrySet().removeIf(e -> !e.getValue().enCurso() && e.getValue().creado.isBefore(limite));
    }

    private void ejecutar(Trabajo t, FiltrosBusqueda filtros, boolean ingles) {
        Long uid = t.usuarioId;
        long inicio = System.currentTimeMillis();
        long marca = inicio;
        try {
            // 1) La IA inventa frases de búsqueda relacionadas.
            t.fase = "EXPANDIENDO";
            // El nicho puede ser una lista de conceptos separados por comas ("reacciones, famosos, CR7, fútbol").
            List<String> conceptos = separarConceptos(filtros.query());
            boolean varios = conceptos.size() > 1;

            // Frases a buscar y cuántas páginas se piden de cada una (en orden). Primero lo que el usuario escribió,
            // luego las frases que inventa la IA.
            Map<String, Integer> paginasPorFrase = new LinkedHashMap<>();
            Set<String> yaVistas = new LinkedHashSet<>();
            if (varios) {
                String unida = String.join(" ", conceptos);
                paginasPorFrase.put(unida, 2);
                yaVistas.add(unida.toLowerCase());
                for (String c : conceptos) {
                    if (yaVistas.add(c.toLowerCase())) paginasPorFrase.put(c, 1);
                }
            } else {
                String unico = conceptos.isEmpty() ? filtros.query().trim() : conceptos.get(0);
                paginasPorFrase.put(unico, PAGINAS_FRASE_ORIGINAL);
                yaVistas.add(unico.toLowerCase());
            }
            int cantidadIa = varios ? Math.min(30, numFrases + 2 * conceptos.size()) : numFrases;
            for (String f : iaBusquedaService.expandirNicho(conceptos, filtros.idioma(), cantidadIa)) {
                if (yaVistas.add(f.toLowerCase())) paginasPorFrase.put(f, 1);
            }
            List<String> frases = new ArrayList<>(paginasPorFrase.keySet());
            t.frasesTotal = frases.size();

            // 2) Se busca cada frase y se juntan los candidatos que pasan los filtros numéricos.
            log.info("[INTENSIVA usuario={}] paso 1/3 (frases) en {} ms: {} búsquedas previstas",
                    uid, System.currentTimeMillis() - marca, frases.size());
            marca = System.currentTimeMillis();
            t.fase = "BUSCANDO";
            int puntosInicio = puntosService.puntosActuales(uid);
            Map<String, OutlierResultado> acumulado = new LinkedHashMap<>();
            int[] suma = new int[8];
            for (int i = 0; i < frases.size(); i++) {
                if (t.cancelado) {
                    t.fase = "TERMINADO";
                    return;
                }
                int paginas = paginasPorFrase.get(frases.get(i));
                int gastados = puntosInicio - puntosService.puntosActuales(uid);
                t.puntosGastados = gastados;
                if (gastados + paginas > maxPuntos) {
                    t.limiteAlcanzado = true;
                    break;
                }
                t.fraseActual = frases.get(i);
                FiltrosBusqueda f = new FiltrosBusqueda(frases.get(i), filtros.ratioMinimo(), filtros.vistasMinimas(),
                        filtros.tipoContenido(), filtros.subsMinimo(), filtros.subsMaximo(),
                        filtros.canalCreadoDesde(), filtros.canalCreadoHasta(),
                        filtros.videoPublicadoDesde(), filtros.videoPublicadoHasta(), filtros.idioma());
                ResultadoBusqueda r = outlierSearchService.buscarOutliers(f, null, false, uid, paginas);
                for (OutlierResultado o : r.resultados()) {
                    acumulado.putIfAbsent(o.videoUrl(), o);
                }
                ResumenFiltros rs = r.resumen();
                if (rs != null) {
                    suma[0] += rs.revisados(); suma[1] += rs.sinDatos(); suma[2] += rs.porVistas();
                    suma[3] += rs.porSubs(); suma[4] += rs.porFechaCanal(); suma[5] += rs.porFechaVideo();
                    suma[6] += rs.porTipo(); suma[7] += rs.porRatio();
                }
                t.frasesHechas = i + 1;
                t.candidatos = acumulado.size();
                t.puntosGastados = puntosInicio - puntosService.puntosActuales(uid);
                if (r.sinPuntos()) { t.sinPuntos = true; break; }
                if (r.cuotaGoogleAgotada()) { t.cuotaGoogleAgotada = true; break; }
            }
            t.resumen = new ResumenFiltros(suma[0], suma[1], suma[2], suma[3], suma[4], suma[5], suma[6], suma[7]);

            // 3) La IA lee los candidatos y se queda con los que de verdad tratan del tema.
            log.info("[INTENSIVA usuario={}] paso 2/3 (YouTube) en {} ms: {} búsquedas hechas, {} candidatos, sinPuntos={}, cuotaAgotada={}, topeAlcanzado={}",
                    uid, System.currentTimeMillis() - marca, t.frasesHechas, acumulado.size(),
                    t.sinPuntos, t.cuotaGoogleAgotada, t.limiteAlcanzado);
            marca = System.currentTimeMillis();
            t.fase = "CLASIFICANDO";
            List<OutlierResultado> candidatos = new ArrayList<>(acumulado.values());
            candidatos.sort(Comparator.comparingDouble(OutlierResultado::ratio).reversed());
            if (candidatos.size() > MAX_CANDIDATOS_IA) {
                candidatos = new ArrayList<>(candidatos.subList(0, MAX_CANDIDATOS_IA));
            }

            List<OutlierRelevante> finales = new ArrayList<>();
            if (!candidatos.isEmpty()) {
                try {
                    Map<String, Map<String, Object>> snippets = youtubeApiService.getVideoSnippets(
                            candidatos.stream().map(o -> idDeUrl(o.videoUrl())).toList());
                    List<IaBusquedaService.CandidatoIa> paraIa = new ArrayList<>();
                    for (OutlierResultado o : candidatos) {
                        Map<String, Object> sn = snippets.getOrDefault(idDeUrl(o.videoUrl()), new HashMap<>());
                        String desc = sn.get("description") == null ? "" : sn.get("description").toString();
                        List<String> tags = new ArrayList<>();
                        if (sn.get("tags") instanceof List<?> lt) {
                            for (Object x : lt) tags.add(String.valueOf(x));
                        }
                        paraIa.add(new IaBusquedaService.CandidatoIa(o.titulo(), o.canal(), desc, tags));
                    }
                    log.info("[INTENSIVA usuario={}] descripciones de {} vídeos en {} ms",
                            uid, candidatos.size(), System.currentTimeMillis() - marca);
                    Map<Integer, IaBusquedaService.Veredicto> veredictos =
                            iaBusquedaService.clasificar(conceptos, paraIa, ingles);
                    int descartados = 0;
                    for (int i = 0; i < candidatos.size(); i++) {
                        IaBusquedaService.Veredicto v = veredictos.get(i);
                        if (v != null && v.relevante()) {
                            finales.add(OutlierRelevante.de(candidatos.get(i), v.motivo()));
                        } else if (v != null) {
                            descartados++;
                        } else {
                            // La IA no contestó sobre este vídeo: se muestra, pero sin motivo, para no perderlo.
                            finales.add(OutlierRelevante.de(candidatos.get(i), null));
                        }
                    }
                    t.descartadosIa = descartados;
                } catch (Exception e) {
                    // Si falla la IA, no se pierde el trabajo de búsqueda: se devuelven los candidatos sin clasificar.
                    t.iaFalloClasificando = true;
                    log.error("[INTENSIVA usuario={}] la IA no pudo clasificar: {}", uid, RegistroSeguro.describir(e));
                    finales.clear();
                    for (OutlierResultado o : candidatos) finales.add(OutlierRelevante.de(o, null));
                }
            }
            finales.sort(Comparator.comparingDouble(OutlierRelevante::ratio).reversed());
            t.puntosGastados = puntosInicio - puntosService.puntosActuales(uid);
            t.resultados = finales;
            t.fase = "TERMINADO";
            log.info("[INTENSIVA usuario={}] terminada: paso 3/3 en {} ms, total {} ms, {} resultados",
                    uid, System.currentTimeMillis() - marca, System.currentTimeMillis() - inicio, finales.size());
        } catch (Exception e) {
            log.error("[INTENSIVA usuario={}] ERROR en fase {} tras {} ms: {}",
                    uid, t.fase, System.currentTimeMillis() - inicio, RegistroSeguro.describir(e));
            t.error = mensajeAmigable(e);
            t.fase = "ERROR";
        }
    }

    /** Separa el nicho por comas, punto y coma o saltos de línea. Quita vacíos y repetidos y limita a 8 conceptos. */
    static List<String> separarConceptos(String nicho) {
        List<String> lista = new ArrayList<>();
        Set<String> vistos = new LinkedHashSet<>();
        if (nicho == null) return lista;
        for (String parte : nicho.split("[,;\\n]")) {
            String c = parte.trim();
            if (c.isEmpty()) continue;
            if (vistos.add(c.toLowerCase())) lista.add(c);
            if (lista.size() >= 8) break;
        }
        if (lista.isEmpty() && !nicho.isBlank()) lista.add(nicho.trim());
        return lista;
    }

    private static String idDeUrl(String url) {
        int i = url.indexOf("v=");
        return i >= 0 ? url.substring(i + 2) : url;
    }

    private static String mensajeAmigable(Exception e) {
        if (e instanceof IllegalStateException) return e.getMessage();
        // El detalle queda en el registro del servidor, no se le enseña al usuario.
        return "No se pudo completar la búsqueda. Prueba de nuevo en unos minutos.";
    }
}
