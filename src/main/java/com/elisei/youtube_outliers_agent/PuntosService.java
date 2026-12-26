package com.elisei.youtube_outliers_agent;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

/**
 * Gestiona los puntos diarios de cada usuario.
 * 1 punto = 1 llamada a search.list de YouTube (= 1 página de resultados).
 * Cada usuario arranca el día con "puntos.diarios" (application.properties / variable PUNTOS_DIARIOS en Railway).
 * Se recargan automáticamente la primera vez que el usuario pide algo en un día nuevo.
 */
@Service
public class PuntosService {

    /** Puntos que se dan cada día. Se cambia con la variable de entorno PUNTOS_DIARIOS, sin tocar código. */
    @Value("${puntos.diarios:25}")
    private int puntosDiarios;

    /**
     * Puntos que recibe el ADMIN cada día (por defecto 1000). Se cambia con la variable PUNTOS_ADMIN.
     * El admin sigue gastando puntos como todos (así el tope de la búsqueda intensiva sigue funcionando),
     * pero con un saldo tan grande que en la práctica no se queda sin ellos.
     */
    @Value("${puntos.admin:1000}")
    private int puntosAdmin;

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
        recargarSiToca(usuarioId);
        return usuarioRepository.descontarPuntos(usuarioId, cantidad) == 1;
    }

    /** Devuelve puntos al usuario (por ejemplo si Google rechazó la llamada y no llegó a gastarse). */
    @Transactional
    public void devolver(Long usuarioId, int cantidad) {
        usuarioRepository.sumarPuntos(usuarioId, cantidad);
    }

    /** Devuelve cuántos puntos le quedan hoy, haciendo la recarga diaria si toca. */
    @Transactional
    public int puntosActuales(Long usuarioId) {
        recargarSiToca(usuarioId);
        return buscar(usuarioId).getPuntosRestantes();
    }

    private Usuario buscar(Long usuarioId) {
        return usuarioRepository.findById(usuarioId)
                .orElseThrow(() -> new IllegalStateException("Usuario no encontrado: " + usuarioId));
    }

    /** Rellena los puntos si la última recarga fue otro día. */
    private void recargarSiToca(Long usuarioId) {
        boolean esAdmin = "ADMIN".equalsIgnoreCase(buscar(usuarioId).getRol());
        // El admin también se rellena si su saldo cae por debajo de los puntos de un usuario normal
        // (así no se queda corto aunque ya hubiera gastado hoy con el saldo antiguo).
        usuarioRepository.recargarPuntos(usuarioId, esAdmin ? puntosAdmin : puntosDiarios,
                LocalDate.now(), esAdmin ? puntosDiarios : 0);
    }
}
