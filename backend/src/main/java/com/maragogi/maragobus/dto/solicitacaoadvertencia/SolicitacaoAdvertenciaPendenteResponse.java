package com.maragogi.maragobus.dto.solicitacaoadvertencia;

import com.maragogi.maragobus.enums.StatusSolicitacaoAdvertencia;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

public record SolicitacaoAdvertenciaPendenteResponse(
        UUID id,
        UUID alunoId,
        String alunoNome,
        UUID motoristaSolicitanteId,
        String motoristaSolicitanteNome,
        LocalDate dataFato,
        String descricao,
        LocalDateTime dataHoraSolicitacao,
        StatusSolicitacaoAdvertencia status
) {}