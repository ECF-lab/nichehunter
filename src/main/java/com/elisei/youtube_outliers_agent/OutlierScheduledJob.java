package com.elisei.youtube_outliers_agent;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

@Component
public class OutlierScheduledJob {

    private final BusquedaProgramadaRepository busquedaProgramadaRepository;
    private final SegundoPlanoService segundoPlanoService;
    private final VideoOutlierRepository videoOutlierRepository;

    public OutlierScheduledJob(BusquedaProgramadaRepository busquedaProgramadaRepository,
                               SegundoPlanoService segundoPlanoService,
                               VideoOutlierRepository videoOutlierRepository) {
        this.busquedaProgramadaRepository = busquedaProgramadaRepository;
        this.segundoPlanoService = segundoPlanoService;
        this.videoOutlierRepository = videoOutlierRepository;
    }

    /**
     * Cada minuto repasa TODAS las búsquedas programadas (una por usuario activo)
     * y ejecuta las que toquen por frecuencia y horario.
     */
    @Scheduled(cron = "0 * * * * *")
    public void tickSegundoPlano() {
        List<BusquedaProgramada> todas = busquedaProgramadaRepository.findAll();
        if (todas.isEmpty()) return;
        System.out.println("[SEGUNDO PLANO] tick: revisando " + todas.size() + " programacion(es)");
        for (BusquedaProgramada bp : todas) {
            try {
                procesar(bp);
            } catch (Exception e) {
                // Un error con un usuario no debe parar al resto.
                System.err.println("Fallo en segundo plano usuario " + bp.getUsuarioId() + ": " + e.getMessage());
            }
        }
    }

    private void procesar(BusquedaProgramada bp) {
        String prefijo = "[SEGUNDO PLANO usuario=" + bp.getUsuarioId() + "]";

        if (!bp.isActiva()) {
            System.out.println(prefijo + " skip: no está activo");
            return;
        }

        // Fechas y franja horaria se interpretan en la zona horaria del propio usuario (la que mandó su navegador).
        ZoneId zona = zonaDe(bp);
        LocalDate hoy = LocalDate.now(zona);
        if (bp.getFechaInicio() != null && hoy.isBefore(bp.getFechaInicio())) {
            System.out.println(prefijo + " skip: fecha inicio " + bp.getFechaInicio() + " aún no ha llegado");
            return;
        }
        if (bp.getFechaFin() != null && hoy.isAfter(bp.getFechaFin())) {
            System.out.println(prefijo + " skip: fecha fin " + bp.getFechaFin() + " ya pasó");
            return;
        }

        if (bp.getHoraInicio() != null && bp.getHoraFin() != null) {
            int horaActual = LocalDateTime.now(zona).getHour();
            int hi = bp.getHoraInicio();
            // Si el usuario eligió 12 AM (= 0) como fin, lo tratamos como "hasta medianoche",
            // es decir 24. Esto evita el bug de "de 23 a 0" que apagaba la ventana justo al llegar.
            int hf = bp.getHoraFin() == 0 ? 24 : bp.getHoraFin();
            boolean dentroDeHorario;
            if (hi < hf) {
                dentroDeHorario = horaActual >= hi && horaActual < hf;
            } else if (hi > hf) {
                // cruza medianoche: de hi a 23:59 ó de 0 a hf
                dentroDeHorario = horaActual >= hi || horaActual < hf;
            } else {
                // hi == hf: interpretado como "todo el día"
                dentroDeHorario = true;
            }
            if (!dentroDeHorario) {
                System.out.println(prefijo + " skip: fuera de horario " + hi + "h-" + hf + "h (ahora " + horaActual + "h en " + zona + ")");
                return;
            }
        }

        int frecuencia = bp.getFrecuenciaMinutos() != null ? bp.getFrecuenciaMinutos() : 60;
        if (bp.getUltimaEjecucion() != null) {
            long minutosPasados = Duration.between(bp.getUltimaEjecucion(), LocalDateTime.now()).toMinutes();
            if (minutosPasados < frecuencia) {
                System.out.println(prefijo + " skip: aún no toca, faltan " + (frecuencia - minutosPasados) + " min de " + frecuencia);
                return;
            }
        }

        System.out.println(prefijo + " EJECUTANDO búsqueda (nicho=" + bp.getNicho() + ")");
        FiltrosBusqueda filtros = segundoPlanoService.aFiltros(bp);
        segundoPlanoService.ejecutarYGuardar(filtros, bp.getUsuarioId());
        segundoPlanoService.marcarEjecutado(bp.getUsuarioId());
        System.out.println(prefijo + " búsqueda terminada");
    }

    /** Zona del usuario; si no consta o no es válida (programaciones antiguas), UTC. */
    private static ZoneId zonaDe(BusquedaProgramada bp) {
        try {
            if (bp.getZonaHoraria() != null && !bp.getZonaHoraria().isBlank()) return ZoneId.of(bp.getZonaHoraria());
        } catch (Exception ignorada) {
            // zona inválida: se usa UTC
        }
        return ZoneId.of("UTC");
    }

    @Scheduled(cron = "0 0 3 * * *")
    @org.springframework.transaction.annotation.Transactional
    public void limpiarDatosAntiguos() {
        LocalDateTime limite = LocalDateTime.now().minusDays(30);
        videoOutlierRepository.deleteByDetectedAtBefore(limite);
    }
}
