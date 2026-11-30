package com.maragogi.maragobus.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;

@Configuration(proxyBeanMethods = false)
public class JwtConfig {
    public static final Duration VALIDADE = Duration.ofMinutes(15);
    public static final String EMISSOR = "maragobus";

    @Bean
    SecretKey jwtSecretKey(@Value("${maragobus.jwt.secret-base64:}") String configuracao) {
        byte[] chave;
        try {
            chave = Base64.getDecoder().decode(configuracao);
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("JWT_SECRET_BASE64 deve conter uma chave Base64 valida.");
        }
        if (chave.length < 32) {
            throw new IllegalStateException("JWT_SECRET_BASE64 exige pelo menos 32 bytes aleatorios.");
        }
        return new SecretKeySpec(chave, "HmacSHA256");
    }

    @Bean
    JwtEncoder jwtEncoder(SecretKey jwtSecretKey) {
        return NimbusJwtEncoder.withSecretKey(jwtSecretKey).build();
    }

    @Bean
    JwtDecoder jwtDecoder(SecretKey jwtSecretKey) {
        var decoder = NimbusJwtDecoder.withSecretKey(jwtSecretKey).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(jwt -> {
            Instant agora = Instant.now();
            Instant emissao = jwt.getIssuedAt();
            Instant expiracao = jwt.getExpiresAt();
            if (EMISSOR.equals(jwt.getClaimAsString("iss")) && emissao != null && expiracao != null
                    && !emissao.isAfter(agora) && expiracao.isAfter(agora)
                    && expiracao.isAfter(emissao) && !expiracao.isAfter(emissao.plus(VALIDADE))
                    && (jwt.getNotBefore() == null || !jwt.getNotBefore().isAfter(agora))) {
                return OAuth2TokenValidatorResult.success();
            }
            return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"));
        });
        return decoder;
    }
}
