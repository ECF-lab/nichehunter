package com.elisei.youtube_outliers_agent;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** Confirmación del correo de una cuenta nueva. */
@Controller
public class ConfirmacionController {

    private final UsuarioRepository usuarioRepository;
    private final EnlaceRecuperacion enlaces;
    private final RegistroPendiente registros;
    private final CodigoAccesoService codigoAccesoService;
    private final PasswordEncoder passwordEncoder;

    public ConfirmacionController(UsuarioRepository usuarioRepository, EnlaceRecuperacion enlaces,
                                  RegistroPendiente registros, CodigoAccesoService codigoAccesoService,
                                  PasswordEncoder passwordEncoder) {
        this.usuarioRepository = usuarioRepository;
        this.enlaces = enlaces;
        this.registros = registros;
        this.codigoAccesoService = codigoAccesoService;
        this.passwordEncoder = passwordEncoder;
    }

    // Abrir el enlace no confirma nada: algunos correos abren los enlaces solos.
    @GetMapping("/confirmar")
    public String formulario(@RequestParam(defaultValue = "") String token, Model model) {
        model.addAttribute("valido", enlaces.comprobarConfirmacion(token).isPresent());
        model.addAttribute("token", token);
        return "confirmar";
    }

    @PostMapping("/confirmar")
    public String confirmar(@RequestParam String token, @RequestParam String password,
                            HttpServletRequest request, Model model) {
        Usuario u = enlaces.comprobarConfirmacion(token).orElse(null);
        // Pedir la contraseña evita activar una cuenta que otra persona creó con tu correo.
        boolean correcta = u != null && password.length() <= 200 && passwordEncoder.matches(password, u.getPasswordHash());
        if (!correcta) {
            model.addAttribute("valido", u != null);
            model.addAttribute("token", token);
            model.addAttribute("error", u == null ? null : "Esa no es la contraseña que pusiste al registrarte.");
            return "confirmar";
        }
        try {
            codigoAccesoService.confirmarYCanjear(u.getId(), u.getCodigoPendiente());
        } catch (IllegalArgumentException e) {
            return "redirect:/registro?sinCodigo";
        } catch (IllegalStateException e) {
            // Otra petición la confirmó o la sustituyó justo antes.
            return "redirect:/confirmar";
        }
        registros.confirmado(u.getCodigoPendiente(), u.getEmail());
        request.setAttribute(LimiteIntentosFilter.RECUPERADA, u.getEmail());
        return "redirect:/login?confirmada";
    }

    @GetMapping("/reenviar")
    public String pagina() {
        return "reenviar";
    }

    @PostMapping("/reenviar")
    public String reenviar(@RequestParam String email) {
        usuarioRepository.findByEmail(email.trim().toLowerCase())
                .filter(Usuario::pendiente)
                .ifPresent(u -> registros.enviarEnlace(CorreoService.Tipo.REENVIO, u));
        return "redirect:/reenviar?enviado";
    }
}
