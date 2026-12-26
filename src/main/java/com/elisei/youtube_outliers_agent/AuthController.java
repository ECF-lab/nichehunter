package com.elisei.youtube_outliers_agent;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

@Controller
public class AuthController {

    private static final String REGISTRO_FALLIDO =
            "No se ha podido crear la cuenta. Revisa el código de invitación; si ya tienes cuenta, inicia sesión.";

    @org.springframework.beans.factory.annotation.Value("${admin.email:}")
    private String emailAdmin;

    @org.springframework.beans.factory.annotation.Value("${admin.permitir-registro:false}")
    private boolean permitirRegistroAdmin;

    private final UsuarioRepository usuarioRepository;
    private final PasswordEncoder passwordEncoder;
    private final UsuarioActual usuarioActual;
    private final PuntosService puntosService;
    private final CodigoAccesoService codigoAccesoService;
    private final CorreoService correo;
    private final RegistroPendiente registros;

    public AuthController(UsuarioRepository usuarioRepository,
                          PasswordEncoder passwordEncoder,
                          UsuarioActual usuarioActual,
                          PuntosService puntosService,
                          CodigoAccesoService codigoAccesoService,
                          CorreoService correo,
                          RegistroPendiente registros) {
        this.usuarioRepository = usuarioRepository;
        this.passwordEncoder = passwordEncoder;
        this.usuarioActual = usuarioActual;
        this.puntosService = puntosService;
        this.codigoAccesoService = codigoAccesoService;
        this.correo = correo;
        this.registros = registros;
    }

    @GetMapping("/login")
    public String loginPage() {
        return "login";
    }

    @GetMapping("/registro")
    public String registroPage() {
        return "registro";
    }

    @GetMapping("/api/auth/yo")
    @ResponseBody
    public java.util.Map<String, Object> yo(org.springframework.security.core.Authentication auth) {
        Long id = usuarioActual.getId();
        Usuario u = usuarioActual.getUsuario();
        java.util.Map<String, Object> resp = new java.util.HashMap<>();
        resp.put("email", auth.getName());
        resp.put("puntos", puntosService.puntosActuales(id));
        resp.put("rol", u.getRol());
        resp.put("accesoActivo", codigoAccesoService.tieneAccesoActivo(u));
        resp.put("accesoExpiraEn", u.getAccesoExpiraEn() != null ? u.getAccesoExpiraEn().toString() : null);
        return resp;
    }

    @GetMapping("/api/auth/puntos")
    @ResponseBody
    public java.util.Map<String, Object> puntos() {
        return java.util.Map.of("puntos", puntosService.puntosActuales(usuarioActual.getId()));
    }

    @PostMapping("/api/auth/registro")
    public String registrar(@RequestParam String email,
                            @RequestParam String password,
                            @RequestParam(required = false, defaultValue = "") String codigo,
                            Model model) {
        // Sin correo no se podría confirmar la cuenta.
        if (!correo.activado()) {
            model.addAttribute("error", "El registro está cerrado temporalmente.");
            return "registro";
        }
        String emailLimpio = email == null ? "" : email.trim().toLowerCase();
        if (emailLimpio.isEmpty() || !emailLimpio.contains("@")) {
            model.addAttribute("error", "Email no válido.");
            return "registro";
        }
        String errorContrasena = Validaciones.errorContrasena(password);
        if (errorContrasena != null) {
            model.addAttribute("error", errorContrasena);
            return "registro";
        }
        // Beta cerrada: solo se puede crear cuenta con un código de invitación válido.
        if (codigo == null || codigo.isBlank()) {
            model.addAttribute("error", "Necesitas un código de invitación para crear una cuenta.");
            return "registro";
        }
        CodigoAcceso codigoValido = codigoAccesoService.buscarCanjeable(codigo);
        if (codigoValido == null) {
            model.addAttribute("error", REGISTRO_FALLIDO);
            return "registro";
        }
        String rechazo = registros.admitir(codigoValido.getCodigo(), emailLimpio);
        if (rechazo != null) {
            model.addAttribute("error", rechazo);
            return "registro";
        }
        // Desde aquí la respuesta es la misma exista o no la cuenta; la diferencia solo va al correo.
        String huella = passwordEncoder.encode(password);
        // El email del administrador está reservado: registrarlo daría permisos de admin al reiniciar.
        boolean reservado = !permitirRegistroAdmin && emailLimpio.equalsIgnoreCase(emailAdmin.trim());
        if (!reservado) registros.registrar(emailLimpio, huella, codigoValido.getCodigo());
        return "redirect:/registro?enviado";
    }
    /** Canjear un código de regalo. Devuelve la nueva fecha de expiración. */
    @PostMapping("/api/auth/canjear-codigo")
    @ResponseBody
    public java.util.Map<String, Object> canjearCodigo(@RequestParam String codigo) {
        try {
            java.time.LocalDateTime expira = codigoAccesoService.canjear(usuarioActual.getId(), codigo);
            return java.util.Map.of("ok", true, "accesoExpiraEn", expira.toString());
        } catch (IllegalArgumentException e) {
            return java.util.Map.of("ok", false, "error", e.getMessage());
        }
    }

}
