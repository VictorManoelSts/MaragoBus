package com.maragogi.maragobus.dto.aviso;

import com.maragogi.maragobus.enums.EscopoAviso;

import java.time.LocalDateTime;
import java.util.UUID;

public record HistoricoVersaoAvisoResponse(
        UUID id,
        UUID avisoId,
        int numeroVersao,
        String titulo,
        String conteudo,
        EscopoAviso escopo,
        UUID faculdadeDestinoId,
        String faculdadeDestinoNome,
        LocalDateTime dataHoraExpiracao,
        UUID alteradoPorId,
        String alteradoPorNome,
        LocalDateTime dataHoraAlteracao
) {}