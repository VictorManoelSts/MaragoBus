package com.maragogi.maragobus.repository;

import com.maragogi.maragobus.entity.HistoricoDataSemFuncionamento;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.UUID;

public interface HistoricoDataSemFuncionamentoRepository extends JpaRepository<HistoricoDataSemFuncionamento, UUID> {
    @Query(value = "select h from HistoricoDataSemFuncionamento h join fetch h.autor "
            + "where h.dataSemFuncionamentoId = :dataId",
            countQuery = "select count(h) from HistoricoDataSemFuncionamento h where h.dataSemFuncionamentoId = :dataId")
    Page<HistoricoDataSemFuncionamento> findByDataSemFuncionamentoId(@Param("dataId") UUID dataId, Pageable pageable);
}
