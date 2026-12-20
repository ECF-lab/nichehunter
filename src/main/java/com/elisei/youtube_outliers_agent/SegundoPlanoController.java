package com.elisei.youtube_outliers_agent;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/outliers/segundo-plano")
public class SegundoPlanoController {

    private final SegundoPlanoService segundoPlanoService;
    private final UsuarioActual usuarioActual;

    public SegundoPlanoController(SegundoPlanoService segundoPlanoService, UsuarioActual usuarioActual) {
        this.segundoPlanoService = segundoPlanoService;
        this.usuarioActual = usuarioActual;
    }

    @PostMapping
    public SegundoPlanoEstado activar(@RequestBody SegundoPlanoSolicitud solicitud) {
        return segundoPlanoService.activar(solicitud, usuarioActual.getId());
    }

    @PostMapping("/detener")
    public void detener() {
        segundoPlanoService.detener(usuarioActual.getId());
    }

    @GetMapping
    public SegundoPlanoEstado estado() {
        return segundoPlanoService.obtenerEstado(usuarioActual.getId());
    }
}
