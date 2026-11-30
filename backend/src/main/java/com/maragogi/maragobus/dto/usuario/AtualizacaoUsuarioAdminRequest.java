package com.maragogi.maragobus.dto.usuario;

import com.maragogi.maragobus.dto.perfilaluno.AtualizacaoPerfilAlunoRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

public record AtualizacaoUsuarioAdminRequest(
        @NotBlank @Size(max = 120) String nome,
        @NotBlank @Pattern(regexp = "\\d{11}") String cpf,
        @NotBlank @Pattern(regexp = "\\d{10,11}") String telefone,
        @NotBlank @Size(max = 256) String endereco,
        @Size(max = 500) String foto,
        @Email @Size(max = 256) String email,
        @Valid AtualizacaoPerfilAlunoRequest perfilAluno
) {}
