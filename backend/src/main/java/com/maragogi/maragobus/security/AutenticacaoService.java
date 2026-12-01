package com.maragogi.maragobus.security;

import com.maragogi.maragobus.config.JwtConfig;
import com.maragogi.maragobus.dto.usuario.AlteracaoSenhaRequest;
import com.maragogi.maragobus.dto.usuario.SessaoUsuarioResponse;
import com.maragogi.maragobus.entity.Usuario;
import com.maragogi.maragobus.entity.SessaoAutenticada;
import com.maragogi.maragobus.exception.RegraNegocioException;
import com.maragogi.maragobus.repository.SessaoAutenticadaRepository;
import com.maragogi.maragobus.repository.UsuarioRepository;
import com.maragogi.maragobus.service.UsuarioService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class AutenticacaoService {
    public static final String TROCA_SENHA_OBRIGATORIA = "TROCA_SENHA_OBRIGATORIA";

    private final UsuarioRepository usuarios;
    private final UsuarioService cadastro;
    private final SessaoAutenticadaRepository sessoes;
    private final PasswordEncoder senhas;
    private final JwtEncoder encoder;
    private final String hashAusente;
    private final SecureRandom aleatorio = new SecureRandom();

    public AutenticacaoService(UsuarioRepository usuarios, SessaoAutenticadaRepository sessoes,
                               PasswordEncoder senhas, JwtEncoder encoder, UsuarioService cadastro) {
        this.usuarios = usuarios;
        this.cadastro = cadastro;
        this.sessoes = sessoes;
        this.senhas = senhas;
        this.encoder = encoder;
        this.hashAusente = senhas.encode(UUID.randomUUID().toString());
    }

    @Transactional
    public Tokens login(String cpf, String senha) {
        String normalizado = cpf == null ? "" : cpf.strip().replace(".", "").replace("-", "");
        if (senha == null || senha.isEmpty() || excedeLimiteBCrypt(senha)) {
            throw credenciaisInvalidas();
        }
        var hash = normalizado.matches("[0-9]{11}") ? usuarios.buscarHashPorCpf(normalizado) : Optional.<String>empty();
        if (!senhas.matches(senha, hash.orElse(hashAusente)) || hash.isEmpty()) {
            throw credenciaisInvalidas();
        }
        Usuario usuario = usuarios.bloquearPorCpf(normalizado)
                .filter(conta -> conta.podeAutenticar() && hash.get().equals(conta.getSenha()))
                .orElseThrow(AutenticacaoService::credenciaisInvalidas);

        Instant agora = Instant.now();
        var sessao = new SessaoAutenticada(UUID.randomUUID(), usuario.getId(), agora,
                agora.plus(SessaoAutenticada.VALIDADE), null);
        sessoes.criar(sessao);
        return emitir(sessao, agora);
    }

    // Retorna vazio para que a transação confirme a revogação antes do HTTP 401.
    @Transactional
    public Optional<Tokens> renovar(String refreshToken) {
        if (refreshToken == null || !refreshToken.matches("[A-Za-z0-9_-]{43}")) {
            return Optional.empty();
        }
        byte[] hash = hash(refreshToken);
        var usuario = sessoes.usuarioDoToken(hash).flatMap(usuarios::bloquearParaAutenticacao);
        if (usuario.isEmpty() || !usuario.get().podeAutenticar()) {
            return Optional.empty();
        }
        var token = sessoes.buscarToken(hash);
        var sessao = token.sessao();
        Instant agora = Instant.now();
        if (!sessao.validaEm(agora)) {
            return Optional.empty();
        }
        if (token.consumidoEm() != null) {
            sessoes.revogar(sessao.id(), sessao.usuarioId(), agora, "REPLAY");
            return Optional.empty();
        }
        sessoes.consumir(hash, agora);
        return Optional.of(emitir(sessao, agora));
    }

    @Transactional
    public void logout(UUID usuarioId, UUID sessaoId) {
        if (usuarios.bloquearParaAutenticacao(usuarioId).isPresent()) {
            sessoes.revogar(sessaoId, usuarioId, Instant.now(), "LOGOUT");
        }
    }

    @Transactional
    public void logoutAll(UUID usuarioId) {
        if (usuarios.bloquearParaAutenticacao(usuarioId).isPresent()) {
            sessoes.revogarTodas(usuarioId, Instant.now());
        }
    }

    @Transactional
    public void alterarSenhaObrigatoria(IdentidadeSessao identidade, AlteracaoSenhaRequest dados) {
        Usuario usuario = usuarios.bloquearParaAutenticacao(identidade.usuarioId())
                .filter(Usuario::podeAutenticar)
                .orElseThrow(AutenticacaoService::credenciaisInvalidas);
        validarSessao(identidade.sessaoId(), usuario.getId());
        if (!usuario.isAlteracaoSenhaObrigatoria()) {
            throw new AccessDeniedException("Acesso negado.");
        }
        if (excedeLimiteBCrypt(dados.senhaAtual())) {
            throw new RegraNegocioException("A senha atual está incorreta.");
        }

        cadastro.alterarSenha(usuario.getId(), dados);
        usuario.setAlteracaoSenhaObrigatoria(false);
        usuarios.flush();
        sessoes.revogarTodas(usuario.getId(), Instant.now(), "ALTERACAO_SENHA");
    }

    private Tokens emitir(SessaoAutenticada sessao, Instant agora) {
        byte[] bytes = new byte[32];
        aleatorio.nextBytes(bytes);
        String refreshToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        sessoes.emitir(hash(refreshToken), sessao.id(), agora);

        Instant emissao = agora.truncatedTo(ChronoUnit.SECONDS);
        var claims = JwtClaimsSet.builder().issuer(JwtConfig.EMISSOR)
                .subject(sessao.usuarioId().toString()).claim("sid", sessao.id().toString())
                .id(UUID.randomUUID().toString()).issuedAt(emissao)
                .expiresAt(emissao.plus(JwtConfig.VALIDADE)).build();
        String accessToken = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
        return new Tokens(accessToken, refreshToken, "Bearer", JwtConfig.VALIDADE.toSeconds());
    }

    private static byte[] hash(String token) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 indisponivel.", ex);
        }
    }

    private static boolean excedeLimiteBCrypt(String senha) {
        return senha.getBytes(StandardCharsets.UTF_8).length > 72;
    }

    public UsernamePasswordAuthenticationToken autenticar(Jwt jwt) {
        UUID id = uuid(jwt.getSubject());
        UUID sessaoId = uuid(jwt.getClaimAsString("sid"));
        Usuario usuario = usuarios.findById(id).filter(Usuario::podeAutenticar)
                .orElseThrow(AutenticacaoService::credenciaisInvalidas);
        // Le a sessao depois do usuario para detectar revogacoes da troca de senha concorrente.
        validarSessao(sessaoId, id);
        Object principal = switch (usuario.getTipoUsuario()) {
            case ALUNO -> new AlunoAutenticado(id);
            case MOTORISTA -> new MotoristaAutenticado(id);
            case ADMIN -> new AdministradorAutenticado(id);
        };
        String autoridade = usuario.isAlteracaoSenhaObrigatoria()
                ? TROCA_SENHA_OBRIGATORIA : "ROLE_" + usuario.getTipoUsuario().name();
        var autenticado = UsernamePasswordAuthenticationToken.authenticated(principal, null,
                List.of(new SimpleGrantedAuthority(autoridade)));
        autenticado.setDetails(new IdentidadeSessao(id, sessaoId));
        return autenticado;
    }

    @Transactional(readOnly = true)
    public SessaoUsuarioResponse consultarSessao(IdentidadeSessao identidade) {
        var usuario = usuarios.findById(identidade.usuarioId()).filter(Usuario::podeAutenticar)
                .orElseThrow(AutenticacaoService::credenciaisInvalidas);
        validarSessao(identidade.sessaoId(), usuario.getId());
        return new SessaoUsuarioResponse(usuario.getId(), usuario.getNome(), usuario.getTipoUsuario(),
                usuario.isAlteracaoSenhaObrigatoria());
    }

    public void validarSessao(UUID sessaoId, UUID usuarioId) {
        sessoes.buscar(sessaoId, usuarioId).filter(sessao -> sessao.validaEm(Instant.now()))
                .orElseThrow(AutenticacaoService::credenciaisInvalidas);
    }

    private static UUID uuid(String valor) {
        try {
            UUID id = UUID.fromString(valor);
            if (id.toString().equals(valor)) {
                return id;
            }
        } catch (IllegalArgumentException | NullPointerException ex) {
            throw credenciaisInvalidas();
        }
        throw credenciaisInvalidas();
    }

    public record IdentidadeSessao(UUID usuarioId, UUID sessaoId) {}

    public record Tokens(String accessToken, String refreshToken, String tokenType, long expiresIn) {
        @Override
        public String toString() {
            return "Tokens[credenciais omitidas]";
        }
    }

    private static BadCredentialsException credenciaisInvalidas() {
        return new BadCredentialsException("Credenciais invalidas.");
    }
}
