package com.elisei.youtube_outliers_agent;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "usuarios", uniqueConstraints = {
        @UniqueConstraint(name = "uk_usuarios_email", columnNames = "email")
})
@Getter
@Setter
@NoArgsConstructor
// Al guardar solo se escriben las columnas cambiadas, para no pisar puntos o accesos con datos viejos.
@org.hibernate.annotations.DynamicUpdate
public class Usuario {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Email del cliente, en minúsculas. Hace de nombre de usuario para Spring Security. */
    @Column(nullable = false)
    private String email;

    /** Hash BCrypt de la contraseña. Nunca se guarda la contraseña en claro. */
    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    /** "USER" o "ADMIN". Por defecto USER. */
    @Column(nullable = false)
    private String rol = "USER";

    /** Puntos que le quedan hoy para hacer búsquedas (1 punto = 1 página de YouTube). */
    @Column(name = "puntos_restantes", nullable = false)
    private int puntosRestantes = 25;

    /** Último día en que se le recargaron los puntos, para saber cuándo tocar reset diario. */
    @Column(name = "ultima_recarga_puntos")
    private java.time.LocalDate ultimaRecargaPuntos;

    /**
     * Fecha y hora en que su acceso gratuito expira. null = aún no ha canjeado código.
     * Cuando pasa esta fecha, no puede usar la aplicación (salvo que sea ADMIN).
     * Cuando se integre con Whop, una suscripción activa pondrá aquí una fecha muy lejana o se usará otro campo.
     */
    @Column(name = "acceso_expira_en")
    private LocalDateTime accesoExpiraEn;

    /** Código canjeado (si lo hay). Solo se permite canjear uno por usuario. */
    @Column(name = "codigo_canjeado")
    private String codigoCanjeado;

    @Column(name = "fecha_registro", nullable = false, updatable = false)
    private LocalDateTime fechaRegistro = LocalDateTime.now();

    /** true = falta confirmar el correo. Vacío en las cuentas confirmadas y en las anteriores a la confirmación. */
    @Column(name = "confirmacion_pendiente")
    private Boolean confirmacionPendiente;

    /** Código de invitación apuntado pero sin gastar hasta que se confirme el correo. */
    @Column(name = "codigo_pendiente")
    private String codigoPendiente;

    public boolean pendiente() {
        return Boolean.TRUE.equals(confirmacionPendiente);
    }

    public Usuario(String email, String passwordHash) {
        this.email = email;
        this.passwordHash = passwordHash;
    }
}
