package com.maragogi.maragobus.dto.erro;

import java.time.Instant;
import java.util.List;

public record ErroApiResponse(
        String codigo,
        String mensagem,
        Instant instante,
        String correlationId,
        List<DetalheErroCampo> detalhes
) {
}