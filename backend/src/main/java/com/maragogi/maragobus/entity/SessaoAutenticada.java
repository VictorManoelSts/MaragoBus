package com.maragogi.maragobus.entity;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

public record SessaoAutenticada(UUID id, UUID usuarioId, Instant emitidaEm, Instant expiraEm, Instant revogadaEm) {
    public static final Duration VALIDADE = Duration.ofDays(7);

    public boolean validaEm(Instant instante) {
        return revogadaEm == null && expiraEm.isAfter(instante);
    }
}
