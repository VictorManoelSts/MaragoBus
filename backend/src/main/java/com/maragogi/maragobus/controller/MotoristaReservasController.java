package com.maragogi.maragobus.controller;

import com.maragogi.maragobus.dto.reserva.PassageiroConfirmadoResponse;
import com.maragogi.maragobus.dto.reserva.ResumoReservasMotoristaResponse;
import com.maragogi.maragobus.exception.RecursoNaoEncontradoException;
import com.maragogi.maragobus.exception.RegraNegocioException;
import com.maragogi.maragobus.security.MotoristaAutenticado;
import com.maragogi.maragobus.service.ConsultaReservasMotoristaService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.context.annotation.Profile;
import org.springframework.data.web.PagedModel;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.UUID;

@RestController
@Validated
@Profile("curso-local")
@RequestMapping("/api/motorista/reservas")
public class MotoristaReservasController {

    private final ConsultaReservasMotoristaService consultaService;

    public MotoristaReservasController(ConsultaReservasMotoristaService consultaService) {
        this.consultaService = consultaService;
    }

    @GetMapping("/resumo")
    public ResumoReservasMotoristaResponse consultarResumo(
            Authentication autenticacao,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate data) {
        return consultaService.consultarResumo(motoristaId(autenticacao), data);
    }

    @GetMapping("/passageiros")
    public PagedModel<PassageiroConfirmadoResponse> consultarPassageiros(
            Authentication autenticacao,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate data,
            @RequestParam(required = false) UUID faculdadeId,
            @RequestParam(required = false) UUID pontoEmbarqueId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(50) int size) {
        return new PagedModel<>(consultaService.consultarPassageirosConfirmados(
                motoristaId(autenticacao), data, faculdadeId, pontoEmbarqueId, page, size));
    }

    private UUID motoristaId(Authentication autenticacao) {
        if (autenticacao != null && autenticacao.isAuthenticated()
                && autenticacao.getPrincipal() instanceof MotoristaAutenticado motorista
                && autenticacao.getAuthorities().stream().anyMatch(a -> "ROLE_MOTORISTA".equals(a.getAuthority()))) {
            return motorista.id();
        }
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Identidade de motorista exigida.");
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