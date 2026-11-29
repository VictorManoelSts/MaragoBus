package com.maragogi.maragobus.repository;

import com.maragogi.maragobus.entity.HistoricoVersaoAvisoAdministrativo;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface HistoricoVersaoAvisoAdministrativoRepository
        extends JpaRepository<HistoricoVersaoAvisoAdministrativo, UUID> {

    @EntityGraph(attributePaths = {"faculdadeDestino", "alteradoPor"})
    List<HistoricoVersaoAvisoAdministrativo> findByAvisoIdOrderByNumeroVersaoAsc(UUID avisoId);

    long countByAvisoId(UUID avisoId);
}