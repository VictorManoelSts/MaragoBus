package com.maragogi.maragobus.dto.cadastro;

import com.maragogi.maragobus.validation.SenhaValida;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;

import java.util.UUID;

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

        @SenhaValida
        String senha,

        @NotNull UUID cursoOfertadoId,
        @NotNull @Positive
        @JsonDeserialize(using = SemestreInteiroDeserializer.class)
        Integer semestreAtual,
        @NotNull UUID pontoEmbarquePadraoId
) {
    static final class SemestreInteiroDeserializer extends ValueDeserializer<Integer> {
        @Override
        public Integer deserialize(JsonParser parser, DeserializationContext contexto) {
            if (!parser.hasToken(JsonToken.VALUE_NUMBER_INT)) {
                return contexto.reportInputMismatch(Integer.class, "O semestre atual deve ser um inteiro.");
            }
            return parser.getIntValue();
        }
    }
}
