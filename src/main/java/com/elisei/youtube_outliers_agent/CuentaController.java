package com.elisei.youtube_outliers_agent;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** Cambiar la contraseña y eliminar la cuenta. Las dos cosas piden la contraseña actual. */
@Controller
public class CuentaController {

    private final UsuarioActual usuarioActual;
    private final UsuarioRepository usuarioRepository;
    private final VideoOutlierRepository videoOutlierRepository;
    private final BusquedaProgramadaRepository busquedaProgramadaRepository;
    private final PasswordEncoder passwordEncoder;
    private final BusquedaIntensivaService busquedaIntensivaService;

    public CuentaController(UsuarioActual usuarioActual,
                            UsuarioRepository usuarioRepository,
                            VideoOutlierRepository videoOutlierRepository,
                            BusquedaProgramadaRepository busquedaProgramadaRepository,
                            PasswordEncoder passwordEncoder,
                            BusquedaIntensivaService busquedaIntensivaService) {
        this.usuarioActual = usuarioActual;
        this.usuarioRepository = usuarioRepository;
        this.videoOutlierRepository = videoOutlierRepository;
        this.busquedaProgramadaRepository = busquedaProgramadaRepository;
        this.passwordEncoder = passwordEncoder;
        this.busquedaIntensivaService = busquedaIntensivaService;
    }

    @GetMapping("/cuenta")
    public String pagina() {
        return "cuenta";
    }

    @PostMapping("/cuenta/contrasena")
    @Transactional
    public String cambiarContrasena(@RequestParam String actual, @RequestParam String nueva,
                                    HttpServletRequest request, HttpServletResponse response, Model model) {
        Usuario u = usuarioActual.getUsuario();
        String error = !passwordEncoder.matches(actual, u.getPasswordHash())
                ? "La contraseña actual no es correcta."
                : Validaciones.errorContrasena(nueva);
        if (error != null) {
            model.addAttribute("error", error);
            return "cuenta";
        }
        usuarioRepository.cambiarContrasena(u.getId(), passwordEncoder.encode(nueva));
        // Al cambiar la huella, las demás sesiones y las cookies de "recordarme" dejan de valer.
        new SecurityContextLogoutHandler().logout(request, response, SecurityContextHolder.getContext().getAuthentication());
        return "redirect:/login?cambiada";
    }

    @PostMapping("/cuenta/eliminar")
    @Transactional
    public String eliminar(@RequestParam String password,
                           HttpServletRequest request, HttpServletResponse response, Model model) {
        Usuario u = usuarioActual.getUsuario();
        if ("ADMIN".equals(u.getRol())) {
            model.addAttribute("error", "La cuenta de administrador no se puede eliminar desde la aplicación.");
            return "cuenta";
        }
        if (!passwordEncoder.matches(password, u.getPasswordHash())) {
            model.addAttribute("error", "La contraseña no es correcta.");
            return "cuenta";
        }
        Long id = u.getId();
        videoOutlierRepository.deleteByUsuarioId(id);
        busquedaProgramadaRepository.findByUsuarioId(id).ifPresent(busquedaProgramadaRepository::delete);
        usuarioRepository.deleteById(id);
        busquedaIntensivaService.olvidar(id);
        new SecurityContextLogoutHandler().logout(request, response, SecurityContextHolder.getContext().getAuthentication());
        return "redirect:/login?logout";
    }
}
