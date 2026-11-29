package com.maragogi.maragobus.controller;

import com.maragogi.maragobus.dto.suspensao.DefinicaoDuracaoSuspensaoRequest;
import com.maragogi.maragobus.dto.suspensao.SuspensaoResponse;
import com.maragogi.maragobus.exception.RecursoNaoEncontradoException;
import com.maragogi.maragobus.exception.RegraNegocioException;
import com.maragogi.maragobus.service.SuspensaoService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@RestController
@Profile("curso-local")
@RequestMapping("/api/suspensoes")
public class SuspensaoController {

    private final SuspensaoService suspensaoService;

    public SuspensaoController(SuspensaoService suspensaoService) {
        this.suspensaoService = suspensaoService;
    }

    @PostMapping("/{id}/duracao")
    public SuspensaoResponse definirDuracao(
            Authentication autenticacao,
            @PathVariable UUID id,
            @RequestBody DefinicaoDuracaoSuspensaoRequest dados) {
        return suspensaoService.definirDuracao(adminId(autenticacao), id, dados);
    }

    @GetMapping
    public PagedModel<SuspensaoResponse> consultarTodas(
            Authentication autenticacao,
            @RequestParam(defaultValue = "false") boolean apenasVigentes,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(50) int size) {
        Page<SuspensaoResponse> resultado = suspensaoService.consultarTodas(adminId(autenticacao), apenasVigentes, page, size);
        return new PagedModel<>(resultado);
    }

    @GetMapping("/alunos/{alunoId}")
    public PagedModel<SuspensaoResponse> consultarPorAluno(
            Authentication autenticacao,
            @PathVariable UUID alunoId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(50) int size) {
        Page<SuspensaoResponse> resultado = suspensaoService.consultarPorAluno(adminId(autenticacao), alunoId, page, size);
        return new PagedModel<>(resultado);
    }

    private UUID adminId(Authentication autenticacao) {
        if (autenticacao != null && autenticacao.isAuthenticated()
                && autenticacao.getAuthorities().stream().anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()))) {
            Object principal = autenticacao.getPrincipal();
            if (principal instanceof UUID uuid) {
                return uuid;
            }
            if (principal instanceof String texto) {
                try {
                    return UUID.fromString(texto);
                } catch (IllegalArgumentException ignored) {
                    // Cai no 403 abaixo caso o principal não seja um UUID válido.
                }
            }
        }
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Identidade de administrador exigida.");
    }

    @ExceptionHandler(RecursoNaoEncontradoException.class)
    public ProblemDetail tratarNaoEncontrado(RecursoNaoEncontradoException erro) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, erro.getMessage());
    }

    @ExceptionHandler(RegraNegocioException.class)
    public ProblemDetail tratarConflito(RegraNegocioException erro) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, erro.getMessage());
    }
}