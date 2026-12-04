package com.maragogi.maragobus.controller;

import com.maragogi.maragobus.dto.cadastro.DecisaoSolicitacaoCadastroRequest;
import com.maragogi.maragobus.dto.cadastro.ReemissaoVerificacaoRequest;
import com.maragogi.maragobus.dto.cadastro.SolicitacaoCadastroAdminResponse;
import com.maragogi.maragobus.dto.cadastro.SolicitacaoCadastroRequest;
import com.maragogi.maragobus.dto.cadastro.SolicitacaoCadastroResponse;
import com.maragogi.maragobus.enums.StatusSolicitacaoCadastro;
import com.maragogi.maragobus.exception.GlobalExceptionHandler;
import com.maragogi.maragobus.service.SolicitacaoCadastroService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

import static com.maragogi.maragobus.security.AdministradorAutenticado.adminId;

@Tag(name = "Solicitações de cadastro")
@RestController
@RequestMapping("/api/solicitacoes-cadastro")
@RequiredArgsConstructor
public class SolicitacaoCadastroController {

    private final SolicitacaoCadastroService service;

    @GetMapping
    public PagedModel<SolicitacaoCadastroAdminResponse> consultarFila(
            Authentication autenticacao,
            @RequestParam(defaultValue = "AGUARDANDO_APROVACAO") StatusSolicitacaoCadastro status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(50) int size) {
        if ((long) page * size > Integer.MAX_VALUE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A página solicitada excede o limite suportado.");
        }
        return new PagedModel<>(service.consultarFila(adminId(autenticacao), status, page, size));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SolicitacaoCadastroResponse solicitar(
            @Valid @RequestBody SolicitacaoCadastroRequest request,
            @RequestHeader(value = GlobalExceptionHandler.HEADER_CORRELATION_ID, required = false) String correlationId) {
        return service.solicitarCadastro(request, correlationId);
    }

    @PostMapping("/verificar-email")
    public SolicitacaoCadastroResponse verificarEmail(@RequestParam String token) {
        return service.verificarEmail(token);
    }

    /**
     * Reemite o código de verificação de uma solicitação cujo código de 24h expirou. A posse do código vencido
     * é a prova de titularidade; o novo código segue pela outbox (entrega por e-mail: card A1).
     */
    @PostMapping("/reemitir-verificacao")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public SolicitacaoCadastroResponse reemitirVerificacao(
            @Valid @RequestBody ReemissaoVerificacaoRequest request,
            @RequestHeader(value = GlobalExceptionHandler.HEADER_CORRELATION_ID, required = false) String correlationId) {
        return service.reemitirVerificacao(request.token(), correlationId);
    }

    @PostMapping("/{id}/aprovar")
    public SolicitacaoCadastroResponse aprovar(
            @PathVariable UUID id,
            Authentication autenticacao,
            @Valid @RequestBody DecisaoSolicitacaoCadastroRequest request,
            @RequestHeader(value = GlobalExceptionHandler.HEADER_CORRELATION_ID, required = false) String correlationId) {
        return service.aprovar(id, adminId(autenticacao), request.motivo(), correlationId);
    }

    @PostMapping("/{id}/rejeitar")
    public SolicitacaoCadastroResponse rejeitar(
            @PathVariable UUID id,
            Authentication autenticacao,
            @Valid @RequestBody DecisaoSolicitacaoCadastroRequest request,
            @RequestHeader(value = GlobalExceptionHandler.HEADER_CORRELATION_ID, required = false) String correlationId) {
        return service.rejeitar(id, adminId(autenticacao), request.motivo(), correlationId);
    }
}
