package com.maragogi.maragobus.security;

import com.maragogi.maragobus.config.JwtConfig;
import com.maragogi.maragobus.entity.Usuario;
import com.maragogi.maragobus.repository.UsuarioRepository;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

@Service
public class AutenticacaoService {
    private final UsuarioRepository usuarios;
    private final PasswordEncoder senhas;
    private final JwtEncoder encoder;
    private final String hashAusente;

    public AutenticacaoService(UsuarioRepository usuarios, PasswordEncoder senhas, JwtEncoder encoder) {
        this.usuarios = usuarios;
        this.senhas = senhas;
        this.encoder = encoder;
        this.hashAusente = senhas.encode(UUID.randomUUID().toString());
    }

    public String login(String cpf, String senha) {
        String normalizado = cpf == null ? "" : cpf.strip().replace(".", "").replace("-", "");
        if (senha == null || senha.isEmpty() || senha.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw credenciaisInvalidas();
        }
        Usuario usuario = normalizado.matches("[0-9]{11}") ? usuarios.findByCpf(normalizado).orElse(null) : null;
        String hash = usuario == null ? hashAusente : usuario.getSenha();
        if (!senhas.matches(senha, hash) || usuario == null || !usuario.podeAutenticar()) {
            throw credenciaisInvalidas();
        }

        Instant agora = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        var claims = JwtClaimsSet.builder().issuer(JwtConfig.EMISSOR)
                .subject(usuario.getId().toString()).issuedAt(agora)
                .expiresAt(agora.plus(JwtConfig.VALIDADE)).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }

    public UsernamePasswordAuthenticationToken autenticar(Jwt jwt) {
        UUID id;
        try {
            id = UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException ex) {
            throw credenciaisInvalidas();
        }
        if (!id.toString().equals(jwt.getSubject())) {
            throw credenciaisInvalidas();
        }
        Usuario usuario = usuarios.findById(id).filter(Usuario::podeAutenticar)
                .orElseThrow(AutenticacaoService::credenciaisInvalidas);
        Object principal = switch (usuario.getTipoUsuario()) {
            case ALUNO -> new AlunoAutenticado(id);
            case MOTORISTA -> new MotoristaAutenticado(id);
            case ADMIN -> new AdministradorAutenticado(id);
        };
        return UsernamePasswordAuthenticationToken.authenticated(principal, null,
                List.of(new SimpleGrantedAuthority("ROLE_" + usuario.getTipoUsuario().name())));
    }

    private static BadCredentialsException credenciaisInvalidas() {
        return new BadCredentialsException("Credenciais invalidas.");
    }
}
