package com.maragogi.maragobus.dto.cadastro;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SolicitacaoCadastroRequest(
        @NotBlank(message = "Nome é obrigatório.")
        @Size(max = 120)
        String nome,

        @NotBlank(message = "CPF é obrigatório.")
        String cpf,

        @NotBlank(message = "Telefone é obrigatório.")
        @Size(min = 10, max = 11, message = "Telefone deve ter 10 ou 11 dígitos.")
        String telefone,

        @NotBlank(message = "Endereço é obrigatório.")
        @Size(max = 256)
        String endereco,

        @NotBlank(message = "E-mail é obrigatório.")
        @Email(message = "E-mail inválido.")
        @Size(max = 256)
        String email,

        @NotBlank(message = "Senha é obrigatória.")
        @Size(min = 8, max = 72, message = "Senha deve ter entre 8 e 72 caracteres.")
        String senha
) {
}