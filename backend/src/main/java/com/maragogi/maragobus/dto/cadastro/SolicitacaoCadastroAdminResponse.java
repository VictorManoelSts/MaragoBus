package com.maragogi.maragobus.dto.cadastro;

import com.maragogi.maragobus.enums.StatusSolicitacaoCadastro;

import java.time.Instant;
import java.util.UUID;

public record SolicitacaoCadastroAdminResponse(
        UUID id,
        String nome,
        String cpf,
        String email,
        Instant criadoEm,
        StatusSolicitacaoCadastro status,
        UUID cursoOfertadoId,
        Integer semestreAtual,
        UUID pontoEmbarquePadraoId
) {}
