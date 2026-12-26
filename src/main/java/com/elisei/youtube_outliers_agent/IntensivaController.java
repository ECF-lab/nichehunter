package com.elisei.youtube_outliers_agent;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.Map;

@RestController
public class IntensivaController {

    private final BusquedaIntensivaService busquedaIntensivaService;
    private final UsuarioActual usuarioActual;

    public IntensivaController(BusquedaIntensivaService busquedaIntensivaService, UsuarioActual usuarioActual) {
        this.busquedaIntensivaService = busquedaIntensivaService;
        this.usuarioActual = usuarioActual;
    }

    @PostMapping("/api/outliers/intensiva")
    public ResponseEntity<Map<String, String>> iniciar(
            @RequestParam String nicho,
            @RequestParam(defaultValue = "20") double ratioMinimo,
            @RequestParam(defaultValue = "0") long vistasMinimas,
            @RequestParam(defaultValue = "TODOS") String tipo,
            @RequestParam(required = false) Long subsMinimo,
            @RequestParam(required = false) Long subsMaximo,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate canalDesde,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate canalHasta,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate videoDesde,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate videoHasta,
            @RequestParam(required = false) String idioma,
            @RequestParam(defaultValue = "es") String lang
    ) {
        if (!busquedaIntensivaService.iaConfigurada()) {
            return ResponseEntity.status(503).body(Map.of("error",
                    "La búsqueda intensiva todavía no está activada en el servidor (falta la clave de IA, GEMINI_API_KEY)."));
        }
        FiltrosBusqueda filtros = new FiltrosBusqueda(
                nicho, ratioMinimo, vistasMinimas, tipo,
                subsMinimo, subsMaximo, canalDesde, canalHasta, videoDesde, videoHasta, idioma
        );
        FiltrosBusqueda limpios = Validaciones.filtros(filtros);
        try {
            String id = busquedaIntensivaService.iniciar(limpios, usuarioActual.getId(), "en".equalsIgnoreCase(lang));
            return ResponseEntity.ok(Map.of("id", id));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(429).body(Map.of("error", e.getMessage()));
        }
    }

    /** Para recuperar la búsqueda intensiva al recargar la página: devuelve el id de la última del usuario, o 204 si no hay. */
    @GetMapping("/api/outliers/intensiva/ultima")
    public ResponseEntity<Map<String, String>> ultima() {
        String id = busquedaIntensivaService.idUltima(usuarioActual.getId());
        if (id == null) return ResponseEntity.noContent().build();
        return ResponseEntity.ok(Map.of("id", id));
    }

    @GetMapping("/api/outliers/intensiva/{id}")
    public ResponseEntity<EstadoIntensiva> estado(@PathVariable String id) {
        EstadoIntensiva e = busquedaIntensivaService.estado(id, usuarioActual.getId());
        if (e == null) return ResponseEntity.notFound().build();
        return ResponseEntity.ok(e);
    }
}
