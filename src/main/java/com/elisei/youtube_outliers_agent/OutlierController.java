package com.elisei.youtube_outliers_agent;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
public class OutlierController {

    private final OutlierSearchService outlierSearchService;
    private final SegundoPlanoService segundoPlanoService;
    private final UsuarioActual usuarioActual;

    public OutlierController(OutlierSearchService outlierSearchService,
                             SegundoPlanoService segundoPlanoService,
                             UsuarioActual usuarioActual) {
        this.outlierSearchService = outlierSearchService;
        this.segundoPlanoService = segundoPlanoService;
        this.usuarioActual = usuarioActual;
    }

    // POST porque gasta puntos: así la protección CSRF también la cubre.
    @PostMapping("/api/outliers/buscar")
    public ResultadoBusqueda buscar(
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
            @RequestParam(required = false) String pageToken
    ) {
        FiltrosBusqueda filtros = new FiltrosBusqueda(
                nicho, ratioMinimo, vistasMinimas, tipo,
                subsMinimo, subsMaximo, canalDesde, canalHasta, videoDesde, videoHasta, idioma
        );
        String token = (pageToken == null || pageToken.isBlank()) ? null : pageToken;
        return outlierSearchService.buscarOutliers(filtros, token, false, usuarioActual.getId());
    }

    @GetMapping("/api/outliers/historial")
    public List<HistorialItem> historial() {
        return segundoPlanoService.obtenerHistorial(usuarioActual.getId());
    }

    @PostMapping("/api/outliers/historial/borrar")
    public void borrarHistorial(@RequestBody List<Long> ids) {
        segundoPlanoService.borrarHistorial(ids, usuarioActual.getId());
    }

    @GetMapping("/api/outliers/mis-busquedas")
    public List<HistorialItem> misBusquedas() {
        return segundoPlanoService.obtenerMisBusquedas(usuarioActual.getId());
    }

    @PostMapping("/api/outliers/mis-busquedas/borrar")
    public void borrarMisBusquedas(@RequestBody List<Long> ids) {
        segundoPlanoService.borrarMisBusquedas(ids, usuarioActual.getId());
    }
}
