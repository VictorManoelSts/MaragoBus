package com.maragogi.maragobus.controller;

import com.maragogi.maragobus.dto.usuario.CadastroUsuarioComAtivacaoRequest;
import com.maragogi.maragobus.dto.usuario.UsuarioDetalheResponse;
import com.maragogi.maragobus.security.AutenticacaoService.IdentidadeSessao;
import com.maragogi.maragobus.service.AcaoContaService;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.UUID;

import static com.maragogi.maragobus.security.AdministradorAutenticado.adminId;
import static org.springframework.http.MediaType.APPLICATION_JSON_VALUE;

@Tag(name = "Autenticação e conta")
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class AcaoContaController {
    private final AcaoContaService acoes;

    @PostMapping(value = "/auth/recuperacao-senha", consumes = APPLICATION_JSON_VALUE)
    @ApiResponse(responseCode = "202", description = "Solicitação aceita")
    public ResponseEntity<Void> solicitarRecuperacao(@RequestBody Identificador dados, HttpServletRequest request) {
        acoes.solicitarRecuperacao(dados.identificador(), request.getRemoteAddr());
        return aceita();
    }

    @PostMapping(value = "/auth/recuperacao-senha/confirmacao", consumes = APPLICATION_JSON_VALUE)
    @ApiResponse(responseCode = "204", description = "Operação concluída sem corpo de resposta")
    public ResponseEntity<Void> redefinirSenha(@RequestBody Redefinicao dados) {
        acoes.redefinirSenha(dados.token(), dados.novaSenha());
        return confirmada();
    }

    @PostMapping("/auth/verificacao-email")
    @ApiResponse(responseCode = "202", description = "Solicitação aceita")
    public ResponseEntity<Void> solicitarVerificacao(Authentication autenticacao) {
        acoes.solicitarVerificacao(identidade(autenticacao));
        return aceita();
    }

    @PostMapping(value = "/auth/verificacao-email/confirmacao", consumes = APPLICATION_JSON_VALUE)
    @ApiResponse(responseCode = "204", description = "Operação concluída sem corpo de resposta")
    public ResponseEntity<Void> confirmarVerificacao(@RequestBody Confirmacao dados) {
        acoes.confirmarEmail(dados.token(), false);
        return confirmada();
    }

    @PostMapping(value = "/auth/alteracao-email", consumes = APPLICATION_JSON_VALUE)
    @ApiResponse(responseCode = "202", description = "Solicitação aceita")
    public ResponseEntity<Void> solicitarAlteracao(Authentication autenticacao, @Valid @RequestBody Endereco dados) {
        acoes.solicitarAlteracaoEmail(identidade(autenticacao), dados.email());
        return aceita();
    }

    @PostMapping(value = "/auth/alteracao-email/confirmacao", consumes = APPLICATION_JSON_VALUE)
    @ApiResponse(responseCode = "204", description = "Operação concluída sem corpo de resposta")
    public ResponseEntity<Void> confirmarAlteracao(@RequestBody Confirmacao dados) {
        acoes.confirmarEmail(dados.token(), true);
        return confirmada();
    }

    @PostMapping(value = "/usuarios/com-ativacao", consumes = APPLICATION_JSON_VALUE)
    @ApiResponse(responseCode = "201", description = "Recurso criado", useReturnTypeSchema = true,
            headers = @Header(name = "Location", description = "URI do recurso criado"))
    public ResponseEntity<UsuarioDetalheResponse> cadastrarComAtivacao(Authentication autenticacao,
                                                                       @Valid @RequestBody CadastroUsuarioComAtivacaoRequest dados) {
        var usuario = acoes.cadastrarComAtivacao(adminId(autenticacao), dados);
        var localizacao = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/api/usuarios/{id}").buildAndExpand(usuario.id()).toUri();
        return ResponseEntity.created(localizacao).cacheControl(CacheControl.noStore()).body(usuario);
    }

    @PostMapping("/usuarios/{id}/ativacao")
    @ApiResponse(responseCode = "202", description = "Solicitação aceita")
    public ResponseEntity<Void> reenviarAtivacao(Authentication autenticacao, @PathVariable UUID id) {
        acoes.reenviarAtivacao(adminId(autenticacao), id);
        return aceita();
    }

    @PostMapping(value = "/auth/ativacao/confirmacao", consumes = APPLICATION_JSON_VALUE)
    @ApiResponse(responseCode = "204", description = "Operação concluída sem corpo de resposta")
    public ResponseEntity<Void> confirmarAtivacao(@RequestBody Redefinicao dados) {
        acoes.confirmarAtivacao(dados.token(), dados.novaSenha());
        return confirmada();
    }

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<ProblemDetail> falhaPersistencia(DataAccessException erro) {
        HttpStatus status = erro instanceof DataIntegrityViolationException
                ? HttpStatus.CONFLICT : HttpStatus.SERVICE_UNAVAILABLE;
        String mensagem = status == HttpStatus.CONFLICT
                ? "Conflito ao salvar a solicitação." : "Serviço temporariamente indisponível.";
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .body(ProblemDetail.forStatusAndDetail(status, mensagem));
    }

    private static IdentidadeSessao identidade(Authentication autenticacao) {
        if (autenticacao == null || !(autenticacao.getDetails() instanceof IdentidadeSessao identidade)) {
            throw new AccessDeniedException("Sessão exigida.");
        }
        return identidade;
    }

    private static ResponseEntity<Void> aceita() {
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).build();
    }

    private static ResponseEntity<Void> confirmada() {
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    public record Identificador(String identificador) {
        @Override public String toString() { return "Identificador[omitido]"; }
    }

    public record Redefinicao(String token, String novaSenha) {
        @Override public String toString() { return "Redefinicao[credenciais omitidas]"; }
    }

    public record Confirmacao(String token) {
        @Override public String toString() { return "Confirmacao[credencial omitida]"; }
    }

    public record Endereco(@NotBlank @Email @Size(max = 256) String email) {
        public Endereco {
            email = email == null ? null : AcaoContaService.normalizarEmail(email);
        }

        @Override public String toString() { return "Endereco[omitido]"; }
    }
}
