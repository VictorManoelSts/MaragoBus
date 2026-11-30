package com.maragogi.maragobus.dto.cadastro;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record DecisaoSolicitacaoCadastroRequest(
        @NotBlank(message = "Motivo da decisão é obrigatório.")
        @Size(max = 500)
        String motivo
) {
}