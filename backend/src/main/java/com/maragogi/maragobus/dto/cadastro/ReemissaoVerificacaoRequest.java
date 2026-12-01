package com.maragogi.maragobus.dto.cadastro;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ReemissaoVerificacaoRequest(
        @NotBlank(message = "Token de verificação é obrigatório.")
        @Size(max = 128, message = "Token de verificação inválido.")
        String token
) {
    @Override
    public String toString() {
        return "ReemissaoVerificacaoRequest[token=***]";
    }
}
