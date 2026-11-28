package com.maragogi.maragobus.controller;

import com.maragogi.maragobus.dto.solicitacaoadvertencia.AprovacaoSolicitacaoAdvertenciaRequest;
import com.maragogi.maragobus.dto.solicitacaoadvertencia.AprovacaoSolicitacaoAdvertenciaResponse;
import com.maragogi.maragobus.dto.solicitacaoadvertencia.CriacaoSolicitacaoAdvertenciaRequest;
import com.maragogi.maragobus.dto.solicitacaoadvertencia.RecusaSolicitacaoAdvertenciaRequest;
import com.maragogi.maragobus.dto.solicitacaoadvertencia.RecusaSolicitacaoAdvertenciaResponse;
import com.maragogi.maragobus.dto.solicitacaoadvertencia.SolicitacaoAdvertenciaPendenteResponse;
import com.maragogi.maragobus.dto.solicitacaoadvertencia.SolicitacaoAdvertenciaResponse;
import com.maragogi.maragobus.exception.RecursoNaoEncontradoException;
import com.maragogi.maragobus.exception.RegraNegocioException;
import com.maragogi.maragobus.security.MotoristaAutenticado;
import com.maragogi.maragobus.service.AnaliseSolicitacaoAdvertenciaService;
import com.maragogi.maragobus.service.SolicitacaoAdvertenciaService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.context.annotation.Profile;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@RestController
@Validated
@Profile("curso-local")
@RequestMapping("/api/solicitacoes-advertencia")
public class SolicitacaoAdvertenciaController {

    private final SolicitacaoAdvertenciaService solicitacaoAdvertenciaService;
    private final AnaliseSolicitacaoAdvertenciaService analiseSolicitacaoAdvertenciaService;

    public SolicitacaoAdvertenciaController(
            SolicitacaoAdvertenciaService solicitacaoAdvertenciaService,
            AnaliseSolicitacaoAdvertenciaService analiseSolicitacaoAdvertenciaService) {
        this.solicitacaoAdvertenciaService = solicitacaoAdvertenciaService;
        this.analiseSolicitacaoAdvertenciaService = analiseSolicitacaoAdvertenciaService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SolicitacaoAdvertenciaResponse criar(
            Authentication autenticacao,
            @Valid @RequestBody CriacaoSolicitacaoAdvertenciaRequest dados) {
        return solicitacaoAdvertenciaService.solicitar(motoristaId(autenticacao), dados);
    }

    @GetMapping("/pendentes")
    public PagedModel<SolicitacaoAdvertenciaPendenteResponse> consultarPendentes(
            Authentication autenticacao,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(50) Integer size) {
        return new PagedModel<>(analiseSolicitacaoAdvertenciaService.consultarPendentes(adminId(autenticacao), page, size));
    }

    @PostMapping("/{id}/aprovar")
    public AprovacaoSolicitacaoAdvertenciaResponse aprovar(
            Authentication autenticacao,
            @PathVariable UUID id,
            @RequestBody(required = false) AprovacaoSolicitacaoAdvertenciaRequest dados) {
        var requisicao = dados != null ? dados : new AprovacaoSolicitacaoAdvertenciaRequest(null);
        return analiseSolicitacaoAdvertenciaService.aprovar(adminId(autenticacao), id, requisicao);
    }

    @PostMapping("/{id}/recusar")
    public RecusaSolicitacaoAdvertenciaResponse recusar(
            Authentication autenticacao,
            @PathVariable UUID id,
            @RequestBody RecusaSolicitacaoAdvertenciaRequest dados) {
        return analiseSolicitacaoAdvertenciaService.recusar(adminId(autenticacao), id, dados);
    }

    private UUID motoristaId(Authentication autenticacao) {
        if (autenticacao != null && autenticacao.isAuthenticated()
                && autenticacao.getAuthorities().stream().anyMatch(a -> "ROLE_MOTORISTA".equals(a.getAuthority()))) {
            Object principal = autenticacao.getPrincipal();
            if (principal instanceof MotoristaAutenticado motorista) {
                return motorista.id();
            }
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
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Identidade de motorista exigida.");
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