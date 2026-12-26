package com.elisei.youtube_outliers_agent;

import org.springframework.beans.factory.annotation.Value;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** "He olvidado mi contraseña". */
@Controller
public class RecuperacionController {

    private final UsuarioRepository usuarioRepository;
    private final EnlaceRecuperacion enlaces;
    private final CorreoService correo;
    private final PasswordEncoder passwordEncoder;
    // Fija, nunca sacada de la petición: así nadie puede hacer que el enlace apunte a otra web.
    private final String urlPublica;

    public RecuperacionController(UsuarioRepository usuarioRepository,
                                  EnlaceRecuperacion enlaces,
                                  CorreoService correo,
                                  PasswordEncoder passwordEncoder,
                                  @Value("${app.url:https://nichehunter.fyi}") String urlPublica) {
        this.usuarioRepository = usuarioRepository;
        this.enlaces = enlaces;
        this.correo = correo;
        this.passwordEncoder = passwordEncoder;
        this.urlPublica = urlPublica;
    }

    @GetMapping("/olvide")
    public String pagina(Model model) {
        model.addAttribute("activado", correo.activado());
        return "olvide";
    }

    @PostMapping("/olvide")
    public String pedir(@RequestParam String email) {
        if (!correo.activado()) return "redirect:/olvide";
        usuarioRepository.findByEmail(email.trim().toLowerCase()).filter(u -> !u.pendiente()).ifPresent(u -> correo.enviar(
                CorreoService.Tipo.RECUPERAR,
                u.getEmail(),
                "Cambia tu contraseña de NicheHunter",
                "Has pedido cambiar tu contraseña. Abre este enlace (caduca en "
                        + EnlaceRecuperacion.MINUTOS + " minutos y sirve una sola vez):\n\n"
                        + urlPublica + "/restablecer?token=" + enlaces.crear(u)
                        + "\n\nSi no lo has pedido tú, ignora este correo: tu contraseña sigue igual."));
        return "redirect:/olvide?enviado";
    }

    @GetMapping("/restablecer")
    public String formulario(@RequestParam(defaultValue = "") String token, Model model) {
        model.addAttribute("valido", enlaces.comprobar(token).isPresent());
        model.addAttribute("token", token);
        return "restablecer";
    }

    @PostMapping("/restablecer")
    @Transactional
    public String cambiar(@RequestParam String token, @RequestParam String nueva,
                          HttpServletRequest request, Model model) {
        Usuario u = enlaces.comprobar(token).orElse(null);
        String error = u == null ? null : Validaciones.errorContrasena(nueva);
        if (u == null || error != null) {
            model.addAttribute("valido", u != null);
            model.addAttribute("token", token);
            model.addAttribute("error", error);
            return "restablecer";
        }
        usuarioRepository.cambiarContrasena(u.getId(), passwordEncoder.encode(nueva));
        request.setAttribute(LimiteIntentosFilter.RECUPERADA, u.getEmail());
        return "redirect:/login?cambiada";
    }
}
