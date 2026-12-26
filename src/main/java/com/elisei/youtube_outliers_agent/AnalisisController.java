package com.elisei.youtube_outliers_agent;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AnalisisController {

    private final IaAnalisisService iaAnalisisService;

    public AnalisisController(IaAnalisisService iaAnalisisService) {
        this.iaAnalisisService = iaAnalisisService;
    }

    @PostMapping("/api/outliers/analizar")
    public AnalisisRespuesta analizar(@RequestBody AnalisisSolicitud solicitud) {
        Validaciones.analisis(solicitud);
        String informe = iaAnalisisService.analizar(solicitud.videos(), solicitud.proveedor(), solicitud.claveCliente());
        return new AnalisisRespuesta(informe);
    }
}