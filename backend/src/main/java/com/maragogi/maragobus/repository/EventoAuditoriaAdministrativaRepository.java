package com.maragogi.maragobus.repository;

import com.maragogi.maragobus.entity.EventoAuditoriaAdministrativa;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface EventoAuditoriaAdministrativaRepository extends JpaRepository<EventoAuditoriaAdministrativa, UUID> {

    List<EventoAuditoriaAdministrativa> findByEntidadeTipoAndEntidadeIdOrderByInstanteAsc(
            String entidadeTipo, UUID entidadeId);

    List<EventoAuditoriaAdministrativa> findByCorrelationIdOrderByInstanteAsc(String correlationId);
}