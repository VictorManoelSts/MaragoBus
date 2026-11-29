package com.maragogi.maragobus.controller;

import com.maragogi.maragobus.dto.aviso.*;
import com.maragogi.maragobus.exception.RecursoNaoEncontradoException;
import com.maragogi.maragobus.exception.RegraNegocioException;
import com.maragogi.maragobus.security.AlunoAutenticado;
import com.maragogi.maragobus.service.AvisoAdministrativoService;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

@RestController
@Validated
@Profile("curso-local")
@RequestMapping("/api/avisos")
public class AvisoAdministrativoController {

    private final AvisoAdministrativoService avisoAdministrativoService;

    public AvisoAdministrativoController(AvisoAdministrativoService avisoAdministrativoService) {
        this.avisoAdministrativoService = avisoAdministrativoService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AvisoAdministrativoResponse publicar(
            Authentication autenticacao,
            @RequestBody @Valid CriacaoAvisoAdministrativoRequest dados) {
        return avisoAdministrativoService.publicar(
                usuarioIdComRole(autenticacao, "ROLE_ADMIN", "Identidade de administrador exigida."),
                dados);
    }

    @PutMapping("/{id}")
    public AvisoAdministrativoResponse editar(
            Authentication autenticacao,
            @PathVariable UUID id,
            @RequestBody @Valid EdicaoAvisoAdministrativoRequest dados) {
        return avisoAdministrativoService.editar(
                usuarioIdComRole(autenticacao, "ROLE_ADMIN", "Identidade de administrador exigida."),
                id,
                dados);
    }

    @GetMapping("/{id}/historico")
    public List<HistoricoVersaoAvisoResponse> consultarHistorico(
            Authentication autenticacao,
            @PathVariable UUID id) {
        return avisoAdministrativoService.consultarHistorico(
                usuarioIdComRole(autenticacao, "ROLE_ADMIN", "Identidade de administrador exigida."),
                id);
    }

    @GetMapping
    public PagedModel<AvisoAdministrativoResponse> consultarParaAdministracao(
            Authentication autenticacao,
            @RequestParam(defaultValue = "false") boolean incluirArquivados,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(required = false) Integer size) {
        Page<AvisoAdministrativoResponse> resultado = avisoAdministrativoService.consultarParaAdministracao(
                usuarioIdComRole(autenticacao, "ROLE_ADMIN", "Identidade de administrador exigida."),
                incluirArquivados,
                page,
                size);
        return new PagedModel<>(resultado);
    }

    @PostMapping("/{id}/arquivar")
    public AvisoAdministrativoResponse arquivar(
            Authentication autenticacao,
            @PathVariable UUID id) {
        return avisoAdministrativoService.arquivar(
                usuarioIdComRole(autenticacao, "ROLE_ADMIN", "Identidade de administrador exigida."),
                id);
    }

    @GetMapping("/aluno")
    public PagedModel<AvisoAlunoResponse> consultarParaAluno(
            Authentication autenticacao,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(required = false) Integer size) {
        Page<AvisoAlunoResponse> resultado = avisoAdministrativoService.consultarParaAluno(
                usuarioIdComRole(autenticacao, "ROLE_ALUNO", "Identidade de aluno exigida."),
                page,
                size);
        return new PagedModel<>(resultado);
    }

    @PostMapping("/{id}/leitura")
    public AvisoAlunoResponse marcarComoLido(
            Authentication autenticacao,
            @PathVariable UUID id) {
        return avisoAdministrativoService.marcarComoLido(
                usuarioIdComRole(autenticacao, "ROLE_ALUNO", "Identidade de aluno exigida."),
                id);
    }

    private UUID usuarioIdComRole(Authentication autenticacao, String roleEsperada, String mensagemErro) {
        if (autenticacao != null && autenticacao.isAuthenticated()
                && autenticacao.getAuthorities().stream().anyMatch(a -> roleEsperada.equals(a.getAuthority()))) {
            Object principal = autenticacao.getPrincipal();
            if (principal instanceof UUID uuid) {
                return uuid;
            }
            if (principal instanceof AlunoAutenticado aluno) {
                return aluno.id();
            }
            if (principal instanceof String texto) {
                try {
                    return UUID.fromString(texto);
                } catch (IllegalArgumentException ignored) {
                    // Cai no 403 abaixo caso o principal nao seja um UUID valido.
                }
            }
        }
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, mensagemErro);
    }

    @ExceptionHandler(RecursoNaoEncontradoException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ProblemDetail tratarNaoEncontrado(RecursoNaoEncontradoException erro) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, erro.getMessage());
    }

    @ExceptionHandler(RegraNegocioException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ProblemDetail tratarConflito(RegraNegocioException erro) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, erro.getMessage());
    }
}