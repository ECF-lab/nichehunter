package com.elisei.youtube_outliers_agent;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Service
public class CodigoAccesoService {

    private static final String ALFABETO = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"; // sin 0, O, 1, I para no confundir
    private final SecureRandom random = new SecureRandom();

    private final CodigoAccesoRepository codigoRepository;
    private final UsuarioRepository usuarioRepository;

    public CodigoAccesoService(CodigoAccesoRepository codigoRepository, UsuarioRepository usuarioRepository) {
        this.codigoRepository = codigoRepository;
        this.usuarioRepository = usuarioRepository;
    }

    /** Crea un código nuevo con el formato "REGALO-XXXXXX". Solo lo llama el admin. */
    public CodigoAcceso crearCodigo(int duracionDias, int maxUsos, String notas) {
        if (duracionDias <= 0) throw new IllegalArgumentException("Duración debe ser > 0 días");
        if (maxUsos <= 0) throw new IllegalArgumentException("maxUsos debe ser > 0");
        if (duracionDias > 365) throw new IllegalArgumentException("Duración máxima: 365 días");
        if (maxUsos > 100) throw new IllegalArgumentException("Usos máximos: 100");
        if (notas != null && notas.length() > 500) throw new IllegalArgumentException("Notas: máximo 500 caracteres");

        String codigo;
        do {
            codigo = "REGALO-" + aleatorio(10);
        } while (codigoRepository.findByCodigo(codigo).isPresent());

        CodigoAcceso c = new CodigoAcceso();
        c.setCodigo(codigo);
        c.setDuracionDias(duracionDias);
        c.setMaxUsos(maxUsos);
        c.setNotas(notas);
        return codigoRepository.save(c);
    }

    private String aleatorio(int longitud) {
        StringBuilder sb = new StringBuilder(longitud);
        for (int i = 0; i < longitud; i++) {
            sb.append(ALFABETO.charAt(random.nextInt(ALFABETO.length())));
        }
        return sb.toString();
    }

    /**
     * Canjea un código para el usuario dado. Reglas:
     *  - El código debe existir y quedarle al menos 1 uso.
     *  - El usuario no puede haber canjeado ya otro código.
     *  - Al canjear, al usuario se le pone accesoExpiraEn = ahora + duracionDias.
     * Devuelve la fecha de expiración resultante.
     */
    @Transactional
    public LocalDateTime canjear(Long usuarioId, String codigoTexto) {
        if (codigoTexto == null || codigoTexto.isBlank()) {
            throw new IllegalArgumentException("Introduce un código.");
        }
        String limpio = codigoTexto.trim().toUpperCase();
        CodigoAcceso c = codigoRepository.findByCodigo(limpio)
                .orElseThrow(() -> new IllegalArgumentException("Código no válido."));

        if (!c.esCanjeable()) {
            throw new IllegalArgumentException("Este código ya se ha usado el máximo de veces.");
        }

        Usuario u = usuarioRepository.findById(usuarioId)
                .orElseThrow(() -> new IllegalStateException("Usuario no encontrado"));

        if (u.getCodigoCanjeado() != null) {
            throw new IllegalArgumentException("Ya has canjeado un código antes.");
        }

        LocalDateTime expira = LocalDateTime.now().plusDays(c.getDuracionDias());
        // Las comprobaciones de arriba solo sirven para dar un mensaje claro. Las que mandan son estas
        // dos órdenes; si la segunda falla, la transacción deshace también la primera.
        if (codigoRepository.gastarUso(c.getId()) == 0) {
            throw new IllegalArgumentException("Este código ya se ha usado el máximo de veces.");
        }
        if (usuarioRepository.activarAcceso(usuarioId, expira, c.getCodigo()) == 0) {
            throw new IllegalArgumentException("Ya has canjeado un código antes.");
        }

        return expira;
    }

    /**
     * Confirma el correo y gasta el código en la misma transacción: si el código ya no sirve,
     * la cuenta se queda sin confirmar (IllegalArgumentException).
     */
    @Transactional
    public void confirmarYCanjear(Long usuarioId, String codigo) {
        if (usuarioRepository.confirmar(usuarioId) == 0) {
            throw new IllegalStateException("La cuenta ya no está pendiente");
        }
        canjear(usuarioId, codigo);
    }

    /** Devuelve el código si existe y le queda al menos un uso; si no, null. No lo consume. */
    public CodigoAcceso buscarCanjeable(String codigoTexto) {
        if (codigoTexto == null || codigoTexto.isBlank()) return null;
        return codigoRepository.findByCodigo(codigoTexto.trim().toUpperCase())
                .filter(CodigoAcceso::esCanjeable)
                .orElse(null);
    }

    /**
     * ¿El usuario tiene derecho a usar la aplicación ahora mismo?
     *  - ADMIN: siempre.
     *  - USER: si accesoExpiraEn > ahora.
     */
    public boolean tieneAccesoActivo(Usuario u) {
        if (u == null) return false;
        if ("ADMIN".equalsIgnoreCase(u.getRol())) return true;
        LocalDateTime expira = u.getAccesoExpiraEn();
        return expira != null && expira.isAfter(LocalDateTime.now());
    }

    /** Lista todos los códigos (solo admin). */
    public List<CodigoAcceso> listarTodos() {
        return codigoRepository.findAllByOrderByCreadoEnDesc();
    }

    /** Elimina un código para que nadie más lo pueda canjear (no afecta a quien ya lo canjeó). */
    public void eliminar(Long codigoId) {
        codigoRepository.deleteById(codigoId);
    }
}
