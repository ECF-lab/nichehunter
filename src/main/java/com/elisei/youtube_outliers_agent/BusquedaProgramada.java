package com.elisei.youtube_outliers_agent;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "busqueda_programada", uniqueConstraints = {
        @UniqueConstraint(name = "uk_busqueda_programada_usuario", columnNames = "usuario_id")
})
@Getter
@Setter
@NoArgsConstructor
public class BusquedaProgramada {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Dueño de esta programación: cada usuario tiene la suya. */
    @Column(name = "usuario_id", nullable = false)
    private Long usuarioId;

    private boolean activa;

    private String nicho;

    // Ya no se usa (se quitó "Cantidad"). Se deja el campo porque la columna "cantidad"
    // existe en tu base de datos como NOT NULL y, si la entidad no la rellena, el guardado fallaría.
    private int cantidad;

    private double ratioMinimo;
    private long vistasMinimas;
    private String tipo;
    private Long subsMinimo;
    private Long subsMaximo;
    private LocalDate canalDesde;
    private LocalDate canalHasta;
    private LocalDate videoDesde;
    private LocalDate videoHasta;
    private String idioma;

    private Integer horaInicio;
    private Integer horaFin;

    private LocalDate fechaInicio;
    private LocalDate fechaFin;

    private Integer frecuenciaMinutos;

    /** Zona horaria del usuario (IANA, ej. Europe/Madrid). Las franjas horarias y fechas se interpretan en esta zona. */
    private String zonaHoraria;

    private LocalDateTime ultimaEjecucion;

    // Página de YouTube por la que seguirá la próxima ejecución en segundo plano.
    // null = empezar por la primera página.
    private String pageToken;
}
