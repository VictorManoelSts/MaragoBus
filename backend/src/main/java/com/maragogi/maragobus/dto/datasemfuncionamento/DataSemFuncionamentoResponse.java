package com.maragogi.maragobus.dto.datasemfuncionamento;

import com.maragogi.maragobus.enums.EstadoDataSemFuncionamento;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

public record DataSemFuncionamentoResponse(
        UUID id,
        LocalDate data,
        String motivo,
        UUID administradorResponsavelId,
        String administradorResponsavelNome,
        LocalDateTime dataHoraCadastro,
        EstadoDataSemFuncionamento estado,
        UUID reativadoPorId,
        LocalDateTime dataHoraReativacao,
        String motivoReativacao,
        Long versao,
        long reservasCanceladas,
        long suspensoesEstendidas
) {}
