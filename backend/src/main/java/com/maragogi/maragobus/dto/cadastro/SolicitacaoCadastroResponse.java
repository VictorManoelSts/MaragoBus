package com.maragogi.maragobus.dto.cadastro;

import com.maragogi.maragobus.entity.SolicitacaoCadastro;
import com.maragogi.maragobus.enums.StatusSolicitacaoCadastro;

import java.time.Instant;
import java.util.UUID;

public record SolicitacaoCadastroResponse(
        UUID id,
        String nome,
        String email,
        StatusSolicitacaoCadastro status,
        Instant criadoEm,
        Instant expiraEm,
        Instant emailVerificadoEm,
        Instant decididoEm,
        String motivoDecisao,
        UUID cursoOfertadoId,
        Integer semestreAtual,
        UUID pontoEmbarquePadraoId,
        UUID usuarioCriadoId
) {
    public static SolicitacaoCadastroResponse de(SolicitacaoCadastro s) {
        return new SolicitacaoCadastroResponse(
                s.getId(),
                s.getNome(),
                s.getEmail(),
                s.getStatus(),
                s.getCriadoEm(),
                s.getExpiraEm(),
                s.getEmailVerificadoEm(),
                s.getDecididoEm(),
                s.getMotivoDecisao(),
                s.getCursoOfertadoId(),
                s.getSemestreAtual(),
                s.getPontoEmbarquePadraoId(),
                s.getUsuarioCriadoId()
        );
    }
}