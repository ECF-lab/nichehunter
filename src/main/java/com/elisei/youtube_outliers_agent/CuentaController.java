package com.elisei.youtube_outliers_agent;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Borrado de cuenta por el propio usuario (requisito de las políticas de la API de YouTube:
 * el usuario debe poder pedir fácilmente la eliminación de sus datos).
 */
@RestController
public class CuentaController {

    private final UsuarioActual usuarioActual;
    private final UsuarioRepository usuarioRepository;
    private final VideoOutlierRepository videoOutlierRepository;
    private final BusquedaProgramadaRepository busquedaProgramadaRepository;

    public CuentaController(UsuarioActual usuarioActual,
                            UsuarioRepository usuarioRepository,
                            VideoOutlierRepository videoOutlierRepository,
                            BusquedaProgramadaRepository busquedaProgramadaRepository) {
        this.usuarioActual = usuarioActual;
        this.usuarioRepository = usuarioRepository;
        this.videoOutlierRepository = videoOutlierRepository;
        this.busquedaProgramadaRepository = busquedaProgramadaRepository;
    }

    @PostMapping("/api/cuenta/eliminar")
    @Transactional
    public ResponseEntity<?> eliminar(HttpServletRequest request, HttpServletResponse response) {
        Usuario u = usuarioActual.getUsuario();
        if ("ADMIN".equals(u.getRol())) {
            return ResponseEntity.status(403).body(Map.of("error",
                    "La cuenta de administrador no se puede eliminar desde la aplicación."));
        }
        Long id = u.getId();
        videoOutlierRepository.deleteByUsuarioId(id);
        busquedaProgramadaRepository.findByUsuarioId(id).ifPresent(busquedaProgramadaRepository::delete);
        usuarioRepository.deleteById(id);
        new SecurityContextLogoutHandler().logout(request, response, null);
        return ResponseEntity.ok(Map.of("ok", true));
    }
}
