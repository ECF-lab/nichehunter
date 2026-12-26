package com.elisei.youtube_outliers_agent;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AnalisisController {

    private final IaAnalisisService iaAnalisisService;

    private final UsuarioActual usuarioActual;
    // Cada análisis puede tardar minutos: sin tope, unos pocos bloquearían el servidor.
    private final java.util.Set<Long> enCurso = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final java.util.concurrent.Semaphore plazas = new java.util.concurrent.Semaphore(5);

    public AnalisisController(IaAnalisisService iaAnalisisService, UsuarioActual usuarioActual) {
        this.iaAnalisisService = iaAnalisisService;
        this.usuarioActual = usuarioActual;
    }

    @PostMapping("/api/outliers/analizar")
    public AnalisisRespuesta analizar(@RequestBody AnalisisSolicitud solicitud) {
        Validaciones.analisis(solicitud);
        Long id = usuarioActual.getId();
        if (!enCurso.add(id)) throw ocupado("Ya tienes un análisis en marcha.");
        try {
            if (!plazas.tryAcquire()) throw ocupado("Hay muchos análisis en marcha. Prueba en unos minutos.");
            try {
                return new AnalisisRespuesta(iaAnalisisService.analizar(
                        solicitud.videos(), solicitud.proveedor(), solicitud.claveCliente()));
            } finally {
                plazas.release();
            }
        } finally {
            enCurso.remove(id);
        }
    }

    private static org.springframework.web.server.ResponseStatusException ocupado(String motivo) {
        return new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.TOO_MANY_REQUESTS, motivo);
    }
}