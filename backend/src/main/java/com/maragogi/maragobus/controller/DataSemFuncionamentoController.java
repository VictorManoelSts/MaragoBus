package com.maragogi.maragobus.controller;

import com.maragogi.maragobus.dto.datasemfuncionamento.CadastroDataSemFuncionamentoRequest;
import com.maragogi.maragobus.dto.datasemfuncionamento.DataSemFuncionamentoResponse;
import com.maragogi.maragobus.dto.datasemfuncionamento.HistoricoDataSemFuncionamentoResponse;
import com.maragogi.maragobus.dto.datasemfuncionamento.ReativacaoDataSemFuncionamentoRequest;
import com.maragogi.maragobus.enums.EstadoDataSemFuncionamento;
import com.maragogi.maragobus.exception.RecursoNaoEncontradoException;
import com.maragogi.maragobus.exception.RegraNegocioException;
import com.maragogi.maragobus.service.DataSemFuncionamentoService;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.UUID;

import static com.maragogi.maragobus.security.AdministradorAutenticado.adminId;

@Tag(name = "Calendário")
@RestController
@RequestMapping(DataSemFuncionamentoController.ROTA)
public class DataSemFuncionamentoController {

    static final String ROTA = "/api/datas-sem-funcionamento";

    private final DataSemFuncionamentoService service;

    public DataSemFuncionamentoController(DataSemFuncionamentoService service) {
        this.service = service;
    }

    @PostMapping
    @ApiResponse(responseCode = "201", description = "Recurso criado", useReturnTypeSchema = true,
            headers = @Header(name = "Location", description = "URI do recurso criado"))
    public ResponseEntity<DataSemFuncionamentoResponse> cadastrar(
            Authentication autenticacao,
            @Valid @RequestBody CadastroDataSemFuncionamentoRequest dados) {
        var resposta = service.cadastrar(adminId(autenticacao), dados);
        return ResponseEntity.created(URI.create(ROTA + "/" + resposta.id())).body(resposta);
    }

    @GetMapping
    public PagedModel<DataSemFuncionamentoResponse> consultarTodas(
            Authentication autenticacao,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(50) int size,
            @RequestParam(required = false) EstadoDataSemFuncionamento estado) {
        return new PagedModel<>(service.consultarTodas(adminId(autenticacao), page, size, estado));
    }

    @GetMapping("/{id}")
    public DataSemFuncionamentoResponse consultarPorId(Authentication autenticacao, @PathVariable UUID id) {
        return service.consultarPorId(adminId(autenticacao), id);
    }

    @GetMapping("/{id}/historico")
    public PagedModel<HistoricoDataSemFuncionamentoResponse> consultarHistorico(
            Authentication autenticacao,
            @PathVariable UUID id,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(50) int size) {
        return new PagedModel<>(service.consultarHistorico(adminId(autenticacao), id, page, size));
    }

    @PutMapping("/{id}/reativacao")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reativar(
            Authentication autenticacao,
            @PathVariable UUID id,
            @Valid @RequestBody(required = false) ReativacaoDataSemFuncionamentoRequest dados) {
        service.reativar(adminId(autenticacao), id, dados == null ? null : dados.motivo());
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ProblemDetail tratarAcessoNegado(AccessDeniedException erro) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, erro.getMessage());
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
