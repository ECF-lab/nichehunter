package com.elisei.youtube_outliers_agent;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "video_outliers")
@Getter
@Setter
@NoArgsConstructor
public class VideoOutlier {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Dueño del registro: el usuario que lo descubrió. null en filas antiguas, previas al login. */
    @Column(name = "usuario_id")
    private Long usuarioId;

    private String videoId;
    private String videoUrl;
    private String title;
    private String channelId;
    private String channelName;
    private LocalDate channelCreatedAt;
    private Long subscriberCount;
    private Long viewCount;
    private Long likeCount;
    private Long commentCount;
    private String niche;
    private LocalDateTime publishedAt;
    private LocalDateTime detectedAt;

    private String thumbnailUrl;
    private Double ratio;
    private Boolean esShort;

    // Marcas de origen. Un mismo vídeo puede estar en las dos listas a la vez.
    // Boolean (no boolean) para que las filas antiguas, que no tienen valor, sigan cargando.
    private Boolean deSegundoPlano;   // aparece en "Ver historial"
    private Boolean guardadoManual;   // aparece en "Mis búsquedas"

    /** Las filas antiguas (ambas marcas sin valor) se siguen viendo en el historial, como antes. */
    public boolean estaEnHistorial() {
        return Boolean.TRUE.equals(deSegundoPlano) || (deSegundoPlano == null && guardadoManual == null);
    }

    public boolean estaEnMisBusquedas() {
        return Boolean.TRUE.equals(guardadoManual);
    }
}
