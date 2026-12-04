package com.maragogi.maragobus.controller;

import com.maragogi.maragobus.dto.usuario.AlteracaoSenhaRequest;
import com.maragogi.maragobus.dto.usuario.SessaoUsuarioResponse;
import com.maragogi.maragobus.security.AutenticacaoService;
import com.maragogi.maragobus.security.AutenticacaoService.IdentidadeSessao;
import com.maragogi.maragobus.security.AutenticacaoService.Tokens;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@Tag(name = "Autenticação e conta")
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {
    private final AutenticacaoService autenticacao;

    @GetMapping("/session")
    public ResponseEntity<SessaoUsuarioResponse> consultarSessao(Authentication autenticado) {
        var identidade = (IdentidadeSessao) autenticado.getDetails();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(autenticacao.consultarSessao(identidade));
    }

    @PostMapping(value = "/login", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Tokens> login(@RequestBody LoginRequest dados) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(autenticacao.login(dados.cpf(), dados.senha()));
    }

    @PostMapping(value = "/refresh", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Tokens> refresh(@RequestBody RefreshRequest dados) {
        var tokens = autenticacao.renovar(dados.refreshToken())
                .orElseThrow(() -> new BadCredentialsException("Credenciais invalidas."));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(tokens);
    }

    @PostMapping("/logout")
    @ApiResponse(responseCode = "204", description = "Operação concluída sem corpo de resposta")
    public ResponseEntity<Void> logout(Authentication autenticado) {
        var identidade = (IdentidadeSessao) autenticado.getDetails();
        autenticacao.logout(identidade.usuarioId(), identidade.sessaoId());
        return ResponseEntity.noContent().build();
    }

    @PostMapping(value = "/alterar-senha", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ApiResponse(responseCode = "204", description = "Operação concluída sem corpo de resposta")
    public ResponseEntity<Void> alterarSenha(Authentication autenticado, @Valid @RequestBody AlteracaoSenhaRequest dados) {
        autenticacao.alterarSenhaObrigatoria((IdentidadeSessao) autenticado.getDetails(), dados);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/logout-all")
    @ApiResponse(responseCode = "204", description = "Operação concluída sem corpo de resposta")
    public ResponseEntity<Void> logoutAll(Authentication autenticado) {
        var identidade = (IdentidadeSessao) autenticado.getDetails();
        autenticacao.logoutAll(identidade.usuarioId());
        return ResponseEntity.noContent().build();
    }

    public record LoginRequest(String cpf, String senha) {
        @Override
        public String toString() {
            return "LoginRequest[credenciais omitidas]";
        }
    }

    public record RefreshRequest(String refreshToken) {
        @Override
        public String toString() {
            return "RefreshRequest[credenciais omitidas]";
        }
    }
}
