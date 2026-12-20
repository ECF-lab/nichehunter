package com.elisei.youtube_outliers_agent;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface BusquedaProgramadaRepository extends JpaRepository<BusquedaProgramada, Long> {
    Optional<BusquedaProgramada> findByUsuarioId(Long usuarioId);
}
