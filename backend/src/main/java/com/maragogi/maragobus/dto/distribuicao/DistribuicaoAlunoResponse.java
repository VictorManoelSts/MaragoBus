package com.maragogi.maragobus.dto.distribuicao;

import com.maragogi.maragobus.enums.EstadoOperacionalDistribuicao;

public record DistribuicaoAlunoResponse(
        EstadoOperacionalDistribuicao estadoOperacional,
        Integer numeroVersao,
        ItemDistribuicaoResponse atribuicaoAtual
) {}
