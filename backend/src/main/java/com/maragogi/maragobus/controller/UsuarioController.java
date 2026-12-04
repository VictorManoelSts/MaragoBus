package com.maragogi.maragobus.controller;

import com.maragogi.maragobus.dto.perfilaluno.AutoedicaoPerfilAlunoRequest;
import com.maragogi.maragobus.dto.usuario.*;
import com.maragogi.maragobus.exception.CpfInvalidoException;
import com.maragogi.maragobus.exception.RecursoNaoEncontradoException;
import com.maragogi.maragobus.exception.RegraNegocioException;
import com.maragogi.maragobus.security.AlunoAutenticado;
import com.maragogi.maragobus.service.GestaoUsuariosService;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.sql.SQLException;
import java.util.UUID;

import static com.maragogi.maragobus.security.AdministradorAutenticado.adminId;

@Tag(name = "Usuários")
@RestController
@RequestMapping("/api")
public class UsuarioController {
    private final GestaoUsuariosService gestao;

    public UsuarioController(GestaoUsuariosService gestao) {
        this.gestao = gestao;
    }

    @PostMapping("/usuarios")
    @ApiResponse(responseCode = "201", description = "Recurso criado", useReturnTypeSchema = true,
            headers = @Header(name = "Location", description = "URI do recurso criado"))
    public ResponseEntity<UsuarioDetalheResponse> cadastrar(Authentication autenticacao,
                                                            @Valid @RequestBody CadastroUsuarioAdminRequest dados) {
        var usuario = gestao.cadastrar(adminId(autenticacao), dados);
        var localizacao = ServletUriComponentsBuilder.fromCurrentRequestUri()
                .path("/{id}").buildAndExpand(usuario.id()).toUri();
        return ResponseEntity.created(localizacao).body(usuario);
    }

    @GetMapping("/usuarios")
    public PagedModel<UsuarioResponse> listar(Authentication autenticacao,
                                              @RequestParam(defaultValue = "0") @Min(0) int page,
                                              @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        var pagina = PageRequest.of(page, size, Sort.by("nome", "id"));
        return new PagedModel<>(gestao.listar(adminId(autenticacao), pagina));
    }

    @GetMapping("/usuarios/{id}")
    public UsuarioDetalheResponse consultar(Authentication autenticacao, @PathVariable UUID id) {
        return gestao.consultar(adminId(autenticacao), id);
    }

    @PutMapping("/usuarios/{id}")
    public UsuarioDetalheResponse atualizar(Authentication autenticacao, @PathVariable UUID id,
                                             @Valid @RequestBody AtualizacaoUsuarioAdminRequest dados) {
        return gestao.atualizar(adminId(autenticacao), id, dados);
    }

    @DeleteMapping("/usuarios/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void desativar(Authentication autenticacao, @PathVariable UUID id) {
        gestao.desativar(adminId(autenticacao), id);
    }

    @PutMapping("/usuarios/{id}/reativacao")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reativar(Authentication autenticacao, @PathVariable UUID id) {
        gestao.reativar(adminId(autenticacao), id);
    }

    @GetMapping("/alunos/me/perfil")
    public UsuarioDetalheResponse consultarPerfil(Authentication autenticacao) {
        return gestao.consultarPerfil(alunoId(autenticacao));
    }

    @PutMapping("/alunos/me/perfil")
    public UsuarioDetalheResponse atualizarPerfil(Authentication autenticacao,
                                                  @Valid @RequestBody AutoedicaoPerfilAlunoRequest dados) {
        return gestao.atualizarPerfil(alunoId(autenticacao), dados);
    }

    private UUID alunoId(Authentication autenticacao) {
        if (autenticacao != null && autenticacao.isAuthenticated()
                && autenticacao.getPrincipal() instanceof AlunoAutenticado aluno
                && autenticacao.getAuthorities().stream().anyMatch(a -> "ROLE_ALUNO".equals(a.getAuthority()))) {
            return aluno.id();
        }
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Identidade de aluno exigida.");
    }

    @ExceptionHandler(RecursoNaoEncontradoException.class)
    public ProblemDetail tratarNaoEncontrado(RecursoNaoEncontradoException erro) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, erro.getMessage());
    }

    @ExceptionHandler(RegraNegocioException.class)
    public ProblemDetail tratarConflito(RegraNegocioException erro) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, erro.getMessage());
    }

    @ExceptionHandler(CpfInvalidoException.class)
    public ProblemDetail tratarCpfInvalido(CpfInvalidoException erro) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, erro.getMessage());
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ProblemDetail tratarViolacaoDeUnicidade(DataIntegrityViolationException erro) {
        if (erro.getMostSpecificCause() instanceof SQLException sql && "23505".equals(sql.getSQLState())) {
            return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "CPF ou e-mail já cadastrado.");
        }
        throw erro;
    }
}
