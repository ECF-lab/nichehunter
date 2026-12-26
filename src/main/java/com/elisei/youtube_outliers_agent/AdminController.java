package com.elisei.youtube_outliers_agent;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * Endpoints que solo Elisei (ADMIN) puede usar.
 * Para marcar un usuario como ADMIN, de momento se hace a mano en pgAdmin:
 *   UPDATE usuarios SET rol = 'ADMIN' WHERE email = 'tu@email.com';
 */
// Vista HTML del panel admin, separada del REST
@org.springframework.stereotype.Controller
@PreAuthorize("hasRole('ADMIN')")
class AdminVistaController {
    @GetMapping("/admin/codigos")
    public String panelCodigos() { return "admin-codigos"; }
}

@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasRole('ADMIN')")
public class AdminController {

    private final CodigoAccesoService codigoAccesoService;

    public AdminController(CodigoAccesoService codigoAccesoService) {
        this.codigoAccesoService = codigoAccesoService;
    }

    /** Lista todos los códigos creados, los más nuevos primero. */
    @GetMapping("/codigos")
    public List<CodigoAcceso> listarCodigos() {
        return codigoAccesoService.listarTodos();
    }

    /**
     * Crea un código nuevo. Body JSON:
     *   { "duracionDias": 7, "maxUsos": 1, "notas": "regalo primo Juan" }
     */
    @PostMapping("/codigos")
    public CodigoAcceso crearCodigo(@RequestBody Map<String, Object> body) {
        int duracion = body.get("duracionDias") instanceof Number n ? n.intValue() : 7;
        int maxUsos = body.get("maxUsos") instanceof Number n ? n.intValue() : 1;
        String notas = body.get("notas") instanceof String s ? s : null;
        try {
            return codigoAccesoService.crearCodigo(duracion, maxUsos, notas);
        } catch (IllegalArgumentException e) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    /** Elimina un código (no se podrá canjear más). */
    @DeleteMapping("/codigos/{id}")
    public void eliminar(@PathVariable Long id) {
        codigoAccesoService.eliminar(id);
    }
}
