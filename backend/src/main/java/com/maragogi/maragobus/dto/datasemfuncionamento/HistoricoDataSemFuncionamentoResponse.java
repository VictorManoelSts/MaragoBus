package com.maragogi.maragobus.dto.datasemfuncionamento;

import com.maragogi.maragobus.enums.EstadoDataSemFuncionamento;
import com.maragogi.maragobus.enums.TipoEventoDataSemFuncionamento;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

public record HistoricoDataSemFuncionamentoResponse(
        UUID id,
        UUID dataSemFuncionamentoId,
        LocalDate data,
        TipoEventoDataSemFuncionamento tipoEvento,
        EstadoDataSemFuncionamento estadoAnterior,
        EstadoDataSemFuncionamento estadoNovo,
        String motivo,
        String motivoAnterior,
        UUID autorId,
        String autorNome,
        LocalDateTime instante,
        long reservasCanceladas,
        long suspensoesEstendidas
) {}
