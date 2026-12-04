package com.maragogi.maragobus.controller;

import com.maragogi.maragobus.dto.distribuicao.DistribuicaoAlunoResponse;
import com.maragogi.maragobus.security.AlunoAutenticado;
import com.maragogi.maragobus.service.DistribuicaoTransporteService;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

/** Consulta do ALUNO à última distribuição publicada. Aluno e data são derivados da sessão e do servidor. */
@Tag(name = "Distribuição de transporte")
@RestController
@RequestMapping("/api/alunos/distribuicao")
@RequiredArgsConstructor
public class DistribuicaoAlunoController {
    private final DistribuicaoTransporteService distribuicoes;

    @GetMapping
    public DistribuicaoAlunoResponse consultar(Authentication autenticacao) {
        return distribuicoes.consultarParaAluno(alunoId(autenticacao));
    }

    private UUID alunoId(Authentication autenticacao) {
        if (autenticacao != null && autenticacao.isAuthenticated()
                && autenticacao.getPrincipal() instanceof AlunoAutenticado aluno
                && autenticacao.getAuthorities().stream().anyMatch(a -> "ROLE_ALUNO".equals(a.getAuthority()))) {
            return aluno.id();
        }
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Identidade de aluno exigida.");
    }
}
