package com.elisei.youtube_outliers_agent;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface CodigoAccesoRepository extends JpaRepository<CodigoAcceso, Long> {
    Optional<CodigoAcceso> findByCodigo(String codigo);
    List<CodigoAcceso> findAllByOrderByCreadoEnDesc();

    /** Gasta un uso solo si queda alguno. Devuelve 1 si pudo, 0 si no. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update CodigoAcceso c set c.usosActuales = c.usosActuales + 1 "
            + "where c.id = :id and c.usosActuales < c.maxUsos")
    int gastarUso(@Param("id") Long id);
}
