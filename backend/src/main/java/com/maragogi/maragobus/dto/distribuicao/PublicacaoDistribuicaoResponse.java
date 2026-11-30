package com.maragogi.maragobus.dto.distribuicao;

import com.maragogi.maragobus.enums.EstadoOperacionalDistribuicao;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public record PublicacaoDistribuicaoResponse(
        int numeroVersao,
        UUID autorId,
        String autorNome,
        LocalDateTime publicadaEm,
        List<ItemDistribuicaoResponse> atribuicoes,
        EstadoOperacionalDistribuicao estadoOperacional
) {
    public PublicacaoDistribuicaoResponse {
        atribuicoes = List.copyOf(atribuicoes);
    }
}
