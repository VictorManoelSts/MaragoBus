package com.maragogi.maragobus.dto.usuario;

import com.maragogi.maragobus.enums.TipoUsuario;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.util.UUID;

public record CadastroUsuarioComAtivacaoRequest(
        @NotNull TipoUsuario tipoUsuario,
        @NotNull @Valid CadastroUsuarioSemSenhaRequest dadosPessoais,
        UUID cursoOfertadoId,
        @Positive Integer semestreAtual,
        UUID pontoEmbarquePadraoId
) {
    @AssertTrue(message = "Informe curso, semestre e ponto padrão exclusivamente para ALUNO.")
    public boolean isPerfilCompativel() {
        if (tipoUsuario == TipoUsuario.ALUNO) {
            return cursoOfertadoId != null && semestreAtual != null && pontoEmbarquePadraoId != null;
        }
        return cursoOfertadoId == null && semestreAtual == null && pontoEmbarquePadraoId == null;
    }
}