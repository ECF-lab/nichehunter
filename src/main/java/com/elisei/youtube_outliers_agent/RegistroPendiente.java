package com.elisei.youtube_outliers_agent;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * Cuentas nuevas a la espera de confirmar el correo. El código de invitación se apunta pero no se
 * gasta hasta confirmar. Los topes viven en memoria: se borran al reiniciar.
 */
@Service
class RegistroPendiente {

    private static final int MAX_POR_CODIGO = 3;
    private static final int MAX_POR_EMAIL = 5;
    private static final long UN_DIA = 24 * 60 * 60_000L;
    private static final long UNA_HORA = 60 * 60_000L;

    private final UsuarioRepository usuarioRepository;
    private final EnlaceRecuperacion enlaces;
    private final CorreoService correo;
    private final String urlPublica;

    private final Map<String, Map<String, Long>> porCodigo = new HashMap<>();
    private final Map<String, Deque<Long>> porEmail = new HashMap<>();

    RegistroPendiente(UsuarioRepository usuarioRepository, EnlaceRecuperacion enlaces, CorreoService correo,
                      @Value("${app.url:https://nichehunter.fyi}") String urlPublica) {
        this.usuarioRepository = usuarioRepository;
        this.enlaces = enlaces;
        this.correo = correo;
        this.urlPublica = urlPublica;
    }

    /**
     * Apunta el intento y devuelve null si se admite, o el motivo del rechazo. Se cuenta igual
     * exista o no la cuenta: así el rechazo no delata quién la tiene.
     */
    synchronized String admitir(String codigo, String email) {
        long ahora = System.currentTimeMillis();
        Map<String, Long> correos = porCodigo.computeIfAbsent(codigo, k -> new HashMap<>());
        correos.values().removeIf(t -> t < ahora - UN_DIA);
        if (!correos.containsKey(email) && correos.size() >= MAX_POR_CODIGO) {
            return "Hay demasiados registros sin confirmar con este código. Confirma el correo o espera 24 horas.";
        }
        if (porEmail.size() > 10_000) porEmail.values().removeIf(d -> d.peekLast() < ahora - UNA_HORA);
        Deque<Long> envios = porEmail.computeIfAbsent(email, k -> new ArrayDeque<>());
        while (!envios.isEmpty() && envios.peekFirst() < ahora - UNA_HORA) envios.pollFirst();
        if (envios.size() >= MAX_POR_EMAIL) return "Demasiados intentos con ese email. Espera una hora.";
        envios.add(ahora);
        correos.put(email, ahora);
        return null;
    }

    /** Crea la cuenta pendiente, sustituyendo a otra pendiente del mismo email. Nunca toca una confirmada. */
    synchronized void registrar(String email, String huella, String codigo) {
        Usuario existente = usuarioRepository.findByEmail(email).orElse(null);
        if (existente != null && !existente.pendiente()) {
            correo.enviar(CorreoService.Tipo.AVISO, email, "Ya tienes cuenta en NicheHunter",
                    "Alguien ha intentado crear una cuenta con tu correo, pero ya tienes una. No ha cambiado nada.\n\n"
                            + "Entrar: " + urlPublica + "/login\n¿No recuerdas la contraseña? " + urlPublica + "/olvide");
            return;
        }
        usuarioRepository.borrarPendiente(email);
        Usuario nuevo = new Usuario(email, huella);
        nuevo.setConfirmacionPendiente(true);
        nuevo.setCodigoPendiente(codigo);
        try {
            enviarEnlace(CorreoService.Tipo.CONFIRMAR, usuarioRepository.save(nuevo));
        } catch (DataIntegrityViolationException e) {
            // Se confirmó o se registró a la vez: se queda lo que ya hay.
        }
    }

    void enviarEnlace(CorreoService.Tipo tipo, Usuario u) {
        correo.enviar(tipo, u.getEmail(), "Confirma tu correo en NicheHunter",
                "Para terminar de crear tu cuenta abre este enlace (caduca en " + EnlaceRecuperacion.HORAS_CONFIRMAR
                        + " horas) y escribe tu contraseña:\n\n" + urlPublica + "/confirmar?token="
                        + enlaces.crearConfirmacion(u)
                        + "\n\nSi no has creado ninguna cuenta, ignora este correo.");
    }

    synchronized void confirmado(String codigo, String email) {
        Map<String, Long> correos = porCodigo.get(codigo);
        if (correos != null) correos.remove(email);
    }

    /** Solo para las pruebas. */
    synchronized void olvidarLimites() {
        porCodigo.clear();
        porEmail.clear();
    }
}
