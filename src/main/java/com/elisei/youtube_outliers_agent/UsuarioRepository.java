package com.elisei.youtube_outliers_agent;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;

import java.util.Optional;

public interface UsuarioRepository extends JpaRepository<Usuario, Long> {
    Optional<Usuario> findByEmail(String email);
    boolean existsByEmail(String email);

    /** Cambia solo la contraseña, sin reescribir puntos ni accesos con datos antiguos. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Usuario u set u.passwordHash = :huella where u.id = :id")
    int cambiarContrasena(@Param("id") Long id, @Param("huella") String huella);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Transactional
    @Query("update Usuario u set u.confirmacionPendiente = null, u.codigoPendiente = null "
            + "where u.id = :id and u.confirmacionPendiente = true")
    int confirmar(@Param("id") Long id);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Transactional
    @Query("delete from Usuario u where u.email = :email and u.confirmacionPendiente = true")
    int borrarPendiente(@Param("email") String email);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Transactional
    @Query("delete from Usuario u where u.confirmacionPendiente = true and u.fechaRegistro < :limite")
    int borrarPendientesAnterioresA(@Param("limite") LocalDateTime limite);

    // Cada cambio va en una sola orden SQL: así dos peticiones a la vez no pueden gastar lo mismo.

    /** Resta puntos solo si hay saldo. Devuelve 1 si pudo, 0 si no. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Usuario u set u.puntosRestantes = u.puntosRestantes - :cantidad "
            + "where u.id = :id and u.puntosRestantes >= :cantidad")
    int descontarPuntos(@Param("id") Long id, @Param("cantidad") int cantidad);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Usuario u set u.puntosRestantes = u.puntosRestantes + :cantidad where u.id = :id")
    int sumarPuntos(@Param("id") Long id, @Param("cantidad") int cantidad);

    /** Rellena los puntos si es un día nuevo o si el saldo está por debajo de "minimo". */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Usuario u set u.puntosRestantes = :objetivo, u.ultimaRecargaPuntos = :hoy "
            + "where u.id = :id and (u.ultimaRecargaPuntos is null or u.ultimaRecargaPuntos <> :hoy "
            + "or u.puntosRestantes < :minimo)")
    int recargarPuntos(@Param("id") Long id, @Param("objetivo") int objetivo,
                       @Param("hoy") LocalDate hoy, @Param("minimo") int minimo);

    /** Da el acceso solo si el usuario no había canjeado ya un código. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Usuario u set u.accesoExpiraEn = :expira, u.codigoCanjeado = :codigo "
            + "where u.id = :id and u.codigoCanjeado is null")
    int activarAcceso(@Param("id") Long id, @Param("expira") LocalDateTime expira, @Param("codigo") String codigo);
}
