package com.maragogi.maragobus.controller;

import com.maragogi.maragobus.dto.cadastro.DecisaoSolicitacaoCadastroRequest;
import com.maragogi.maragobus.dto.cadastro.ReemissaoVerificacaoRequest;
import com.maragogi.maragobus.dto.cadastro.SolicitacaoCadastroRequest;
import com.maragogi.maragobus.dto.cadastro.SolicitacaoCadastroResponse;
import com.maragogi.maragobus.exception.GlobalExceptionHandler;
import com.maragogi.maragobus.service.SolicitacaoCadastroService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

import static com.maragogi.maragobus.security.AdministradorAutenticado.adminId;

@RestController
@RequestMapping("/api/solicitacoes-cadastro")
@RequiredArgsConstructor
public class SolicitacaoCadastroController {

    private final SolicitacaoCadastroService service;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SolicitacaoCadastroResponse solicitar(
            @Valid @RequestBody SolicitacaoCadastroRequest request,
            @RequestHeader(value = GlobalExceptionHandler.HEADER_CORRELATION_ID, required = false) String correlationId) {
        return service.solicitarCadastro(request, correlationId).solicitacao();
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
        return service.reemitirVerificacao(request.token(), correlationId).solicitacao();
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