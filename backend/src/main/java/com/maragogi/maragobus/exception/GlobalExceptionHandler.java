package com.maragogi.maragobus.exception;

import com.maragogi.maragobus.dto.erro.DetalheErroCampo;
import com.maragogi.maragobus.dto.erro.ErroApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private static final Pattern UUID_CANONICO =
            Pattern.compile("[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}");
    private static final Pattern SQL_STATE = Pattern.compile("[0-9A-Z]{5}");
    public static final String HEADER_CORRELATION_ID = "X-Correlation-Id";

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErroApiResponse> tratarValidacaoCorpo(
            MethodArgumentNotValidException ex, HttpServletRequest request) {
        List<DetalheErroCampo> detalhes = ex.getBindingResult().getFieldErrors().stream()
                .map(err -> new DetalheErroCampo(err.getField(), err.getDefaultMessage()))
                .toList();
        return responder(HttpStatus.BAD_REQUEST, "VALIDACAO_INVALIDA",
                "Um ou mais campos da requisição são inválidos.", detalhes, request);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ErroApiResponse> tratarValidacaoParametros(
            HandlerMethodValidationException ex, HttpServletRequest request) {
        List<DetalheErroCampo> detalhes = ex.getParameterValidationResults().stream()
                .flatMap(res -> res.getResolvableErrors().stream()
                        .map(err -> new DetalheErroCampo(
                                res.getMethodParameter().getParameterName(),
                                err.getDefaultMessage())))
                .toList();
        return responder(HttpStatus.BAD_REQUEST, "VALIDACAO_INVALIDA",
                "Um ou mais parâmetros da requisição são inválidos.", detalhes, request);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ErroApiResponse> tratarConstraintViolation(
            ConstraintViolationException ex, HttpServletRequest request) {
        List<DetalheErroCampo> detalhes = ex.getConstraintViolations().stream()
                .map(v -> new DetalheErroCampo(v.getPropertyPath().toString(), v.getMessage()))
                .toList();
        return responder(HttpStatus.BAD_REQUEST, "VALIDACAO_INVALIDA",
                "Um ou mais dados informados são inválidos.", detalhes, request);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErroApiResponse> tratarPayloadInvalido(
            HttpMessageNotReadableException ex, HttpServletRequest request) {
        return responder(HttpStatus.BAD_REQUEST, "PAYLOAD_INVALIDO",
                "Corpo da requisição inválido ou malformado.", List.of(), request);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ErroApiResponse> tratarTipoDeMidiaInvalido(HttpServletRequest request) {
        return responder(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "TIPO_DE_MIDIA_NAO_SUPORTADO",
                "Tipo de mídia da requisição não suportado.", List.of(), request);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErroApiResponse> tratarTipoParametroInvalido(
            MethodArgumentTypeMismatchException ex, HttpServletRequest request) {
        String campo = ex.getName();
        List<DetalheErroCampo> detalhes = List.of(
                new DetalheErroCampo(campo, "Valor inválido para o parâmetro informado."));
        return responder(HttpStatus.BAD_REQUEST, "PARAMETRO_INVALIDO",
                "Parâmetro da requisição com formato inválido.", detalhes, request);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ErroApiResponse> tratarParametroAusente(
            MissingServletRequestParameterException ex, HttpServletRequest request) {
        List<DetalheErroCampo> detalhes = List.of(
                new DetalheErroCampo(ex.getParameterName(), "Parâmetro obrigatório ausente."));
        return responder(HttpStatus.BAD_REQUEST, "PARAMETRO_OBRIGATORIO",
                "Parâmetro obrigatório não informado.", detalhes, request);
    }

    @ExceptionHandler(CpfInvalidoException.class)
    public ResponseEntity<ErroApiResponse> tratarCpfInvalido(
            CpfInvalidoException ex, HttpServletRequest request) {
        return responder(HttpStatus.BAD_REQUEST, "CPF_INVALIDO",
                ex.getMessage(), List.of(), request);
    }

    @ExceptionHandler(RecursoNaoEncontradoException.class)
    public ResponseEntity<ErroApiResponse> tratarNaoEncontrado(
            RecursoNaoEncontradoException ex, HttpServletRequest request) {
        return responder(HttpStatus.NOT_FOUND, "RECURSO_NAO_ENCONTRADO",
                ex.getMessage(), List.of(), request);
    }

    @ExceptionHandler(ReservaDeOutroAlunoException.class)
    public ResponseEntity<ErroApiResponse> tratarReservaDeOutroAluno(
            ReservaDeOutroAlunoException ex, HttpServletRequest request) {
        return responder(HttpStatus.NOT_FOUND, "RECURSO_NAO_ENCONTRADO",
                "Reserva não encontrada.", List.of(), request);
    }

    @ExceptionHandler(RegraNegocioException.class)
    public ResponseEntity<ErroApiResponse> tratarRegraNegocio(
            RegraNegocioException ex, HttpServletRequest request) {
        return responder(HttpStatus.CONFLICT, "CONFLITO_NEGOCIO",
                ex.getMessage(), List.of(), request);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ErroApiResponse> tratarConflitoIntegridade(
            DataIntegrityViolationException ex, HttpServletRequest request) {
        String correlationId = resolverCorrelationId(request);
        log.warn("Conflito de integridade [correlationId={}] tipo={} sqlState={}",
                correlationIdParaLog(correlationId), ex.getClass().getSimpleName(), sqlStateParaLog(ex));
        return responderComCorrelationId(HttpStatus.CONFLICT, "CONFLITO_INTEGRIDADE",
                "Conflito de integridade ou registro duplicado.", List.of(), correlationId);
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<ErroApiResponse> tratarConflitoVersao(
            OptimisticLockingFailureException ex, HttpServletRequest request) {
        return responder(HttpStatus.CONFLICT, "CONFLITO_VERSAO",
                "O registro foi alterado concorrentemente. Atualize os dados e tente novamente.", List.of(), request);
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ErroApiResponse> tratarNaoAutenticado(
            AuthenticationException ex, HttpServletRequest request) {
        return responder(HttpStatus.UNAUTHORIZED, "NAO_AUTENTICADO",
                "Autenticação necessária para acessar este recurso.", List.of(), request);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ErroApiResponse> tratarAcessoNegado(
            AccessDeniedException ex, HttpServletRequest request) {
        return responder(HttpStatus.FORBIDDEN, "ACESSO_NEGADO",
                "Você não tem permissão para executar esta operação.", List.of(), request);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ErroApiResponse> tratarResponseStatus(
            ResponseStatusException ex, HttpServletRequest request) {
        HttpStatus status = HttpStatus.resolve(ex.getStatusCode().value());
        HttpStatus statusFinal = status != null ? status : HttpStatus.INTERNAL_SERVER_ERROR;
        String mensagem = ex.getReason() != null && !ex.getReason().isBlank()
                ? ex.getReason()
                : "Não foi possível processar a requisição.";
        return responder(statusFinal, "ERRO_HTTP_" + statusFinal.value(), mensagem, List.of(), request);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErroApiResponse> tratarErroInesperado(
            Exception ex, HttpServletRequest request) {
        String correlationId = resolverCorrelationId(request);
        log.error("Erro interno inesperado [correlationId={}] tipo={} sqlState={}",
                correlationIdParaLog(correlationId), ex.getClass().getSimpleName(), sqlStateParaLog(ex));
        return responderComCorrelationId(HttpStatus.INTERNAL_SERVER_ERROR, "ERRO_INTERNO",
                "Ocorreu um erro interno inesperado. Utilize o correlationId para suporte.", List.of(), correlationId);
    }

    private ResponseEntity<ErroApiResponse> responder(
            HttpStatus status, String codigo, String mensagem,
            List<DetalheErroCampo> detalhes, HttpServletRequest request) {
        return responderComCorrelationId(status, codigo, mensagem, detalhes, resolverCorrelationId(request));
    }

    private ResponseEntity<ErroApiResponse> responderComCorrelationId(
            HttpStatus status, String codigo, String mensagem,
            List<DetalheErroCampo> detalhes, String correlationId) {
        ErroApiResponse body = new ErroApiResponse(
                codigo,
                mensagem,
                Instant.now(),
                correlationId,
                detalhes
        );
        return ResponseEntity.status(status)
                .header(HEADER_CORRELATION_ID, correlationId)
                .body(body);
    }

    private static String correlationIdParaLog(String correlationId) {
        return UUID_CANONICO.matcher(correlationId).matches() ? correlationId : "omitido";
    }

    private static String sqlStateParaLog(Exception ex) {
        if (NestedExceptionUtils.getMostSpecificCause(ex) instanceof SQLException causa) {
            String estado = causa.getSQLState();
            if (estado != null && SQL_STATE.matcher(estado).matches()) {
                return estado;
            }
        }
        return "-";
    }

    private String resolverCorrelationId(HttpServletRequest request) {
        String header = request != null ? request.getHeader(HEADER_CORRELATION_ID) : null;
        if (header != null && !header.isBlank() && header.length() <= 64) {
            return header.trim();
        }
        return UUID.randomUUID().toString();
    }
}
