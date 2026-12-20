package com.elisei.youtube_outliers_agent;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

/**
 * Gestiona los puntos diarios de cada usuario.
 * 1 punto = 1 llamada a search.list de YouTube (= 1 página de resultados).
 * Cada usuario arranca el día con PUNTOS_DIARIOS_POR_DEFECTO (25 de serie).
 * Se recargan automáticamente la primera vez que el usuario pide algo en un día nuevo.
 */
@Service
public class PuntosService {

    public static final int PUNTOS_DIARIOS_POR_DEFECTO = 25;

    private final UsuarioRepository usuarioRepository;

    public PuntosService(UsuarioRepository usuarioRepository) {
        this.usuarioRepository = usuarioRepository;
    }

    /**
     * Intenta descontar `cantidad` puntos. Devuelve true si pudo (había saldo),
     * false si no hay suficientes (en ese caso NO descuenta nada).
     * Hace la recarga diaria si hace falta antes de mirar el saldo.
     */
    @Transactional
    public boolean consumir(Long usuarioId, int cantidad) {
        Usuario u = usuarioRepository.findById(usuarioId)
                .orElseThrow(() -> new IllegalStateException("Usuario no encontrado: " + usuarioId));
        recargarSiToca(u);
        if (u.getPuntosRestantes() < cantidad) {
            return false;
        }
        u.setPuntosRestantes(u.getPuntosRestantes() - cantidad);
        usuarioRepository.save(u);
        return true;
    }

    /** Devuelve cuántos puntos le quedan hoy, haciendo la recarga diaria si toca. */
    @Transactional
    public int puntosActuales(Long usuarioId) {
        Usuario u = usuarioRepository.findById(usuarioId)
                .orElseThrow(() -> new IllegalStateException("Usuario no encontrado: " + usuarioId));
        if (recargarSiToca(u)) {
            usuarioRepository.save(u);
        }
        return u.getPuntosRestantes();
    }

    /** Si la última recarga fue en un día distinto al de hoy, rellena puntos. Devuelve true si tocó. */
    private boolean recargarSiToca(Usuario u) {
        LocalDate hoy = LocalDate.now();
        if (u.getUltimaRecargaPuntos() == null || !u.getUltimaRecargaPuntos().equals(hoy)) {
            u.setPuntosRestantes(PUNTOS_DIARIOS_POR_DEFECTO);
            u.setUltimaRecargaPuntos(hoy);
            return true;
        }
        return false;
    }
}
