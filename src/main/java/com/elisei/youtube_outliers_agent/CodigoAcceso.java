package com.elisei.youtube_outliers_agent;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Un código que Elisei genera manualmente para regalar acceso temporal a NicheHunter.
 * Ejemplo: código "REGALO-K7FQ3A", dura 7 días desde que alguien lo canjea, se puede usar 1 vez.
 */
@Entity
@Table(name = "codigos_acceso", uniqueConstraints = {
        @UniqueConstraint(name = "uk_codigos_acceso_codigo", columnNames = "codigo")
})
@Getter @Setter @NoArgsConstructor
public class CodigoAcceso {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Cadena pública que el usuario escribe. Única. */
    @Column(nullable = false)
    private String codigo;

    /** Días que dura el acceso desde que el usuario lo canjea. */
    @Column(name = "duracion_dias", nullable = false)
    private int duracionDias;

    /** Cuántas personas distintas pueden canjearlo. Por defecto 1. */
    @Column(name = "max_usos", nullable = false)
    private int maxUsos = 1;

    /** Cuántas personas ya lo han canjeado. */
    @Column(name = "usos_actuales", nullable = false)
    private int usosActuales = 0;

    /** Nota interna para Elisei. Ejemplo: "Primo Juan, cumpleaños". */
    @Column(length = 500)
    private String notas;

    @Column(name = "creado_en", nullable = false, updatable = false)
    private LocalDateTime creadoEn = LocalDateTime.now();

    public boolean esCanjeable() {
        return usosActuales < maxUsos;
    }
}
