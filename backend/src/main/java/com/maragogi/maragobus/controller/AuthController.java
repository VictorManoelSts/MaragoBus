package com.maragogi.maragobus.controller;

import com.maragogi.maragobus.config.JwtConfig;
import com.maragogi.maragobus.security.AutenticacaoService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {
    private final AutenticacaoService autenticacao;

    @PostMapping("/login")
    public ResponseEntity<LoginResponse> login(@RequestBody LoginRequest dados) {
        String token = autenticacao.login(dados.cpf(), dados.senha());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new LoginResponse(token, "Bearer", JwtConfig.VALIDADE.toSeconds()));
    }

    public record LoginRequest(String cpf, String senha) {}
    public record LoginResponse(String accessToken, String tokenType, long expiresIn) {}
}
