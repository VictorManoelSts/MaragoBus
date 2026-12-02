package com.maragogi.maragobus.dto.datasemfuncionamento;

import jakarta.validation.constraints.Size;

/** Corpo opcional da reativação; sem motivo, o serviço registra um motivo padrão. */
public record ReativacaoDataSemFuncionamentoRequest(
        @Size(max = 500, message = "O motivo deve ter no máximo 500 caracteres.")
        String motivo
) {}
