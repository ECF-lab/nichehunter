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
        String codigo = u == null ? null : u.getCodigoPendiente();
        if (!correcta || usuarioRepository.confirmar(u.getId()) == 0) {
            model.addAttribute("valido", u != null && !correcta);
            model.addAttribute("token", token);
            model.addAttribute("error", u != null && !correcta ? "Esa no es la contraseña que pusiste al registrarte." : null);
            return "confirmar";
        }
        registros.confirmado(codigo, u.getEmail());
        request.setAttribute(LimiteIntentosFilter.RECUPERADA, u.getEmail());
        try {
            codigoAccesoService.canjear(u.getId(), codigo);
        } catch (IllegalArgumentException e) {
            // El código se agotó mientras tanto: la cuenta vale y puede canjear otro.
            return "redirect:/login?sinCodigo";
        }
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
                .ifPresent(registros::enviarEnlace);
        return "redirect:/reenviar?enviado";
    }
}
