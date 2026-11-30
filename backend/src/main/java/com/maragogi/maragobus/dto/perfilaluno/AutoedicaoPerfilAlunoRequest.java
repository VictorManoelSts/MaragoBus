package com.maragogi.maragobus.dto.perfilaluno;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record AutoedicaoPerfilAlunoRequest(
        @NotBlank @Pattern(regexp = "\\d{10,11}") String telefone,
        @NotBlank @Size(max = 256) String endereco,
        @NotNull UUID pontoEmbarquePadraoId
) {
    @JsonAnySetter
    public void rejeitarCampo(String campo, Object valor) {
        throw new IllegalArgumentException("Campo não permitido na autoedição do perfil.");
    }
}
