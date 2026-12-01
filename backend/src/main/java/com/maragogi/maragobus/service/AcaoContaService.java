package com.maragogi.maragobus.service;

import com.maragogi.maragobus.dto.usuario.CadastroUsuarioComAtivacaoRequest;
import com.maragogi.maragobus.dto.usuario.UsuarioDetalheResponse;
import com.maragogi.maragobus.entity.Usuario;
import com.maragogi.maragobus.enums.TipoAcaoAuditoriaAdministrativa;
import com.maragogi.maragobus.exception.RegraNegocioException;
import com.maragogi.maragobus.repository.AcaoContaRepository;
import com.maragogi.maragobus.repository.SessaoAutenticadaRepository;
import com.maragogi.maragobus.repository.SuspensaoRepository;
import com.maragogi.maragobus.repository.UsuarioRepository;
import com.maragogi.maragobus.security.AutenticacaoService;
import com.maragogi.maragobus.security.AutenticacaoService.IdentidadeSessao;
import com.maragogi.maragobus.validation.ValidadorCpf;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import static com.maragogi.maragobus.enums.TipoAcaoAuditoriaAdministrativa.*;
import static com.maragogi.maragobus.service.AcaoContaService.Finalidade.*;

@Service
@RequiredArgsConstructor
public class AcaoContaService {
    private final AcaoContaRepository tokens;
    private final UsuarioRepository usuarios;
    private final UsuarioService cadastro;
    private final GestaoUsuariosService gestao;
    private final AutenticacaoService autenticacao;
    private final SessaoAutenticadaRepository sessoes;
    private final SuspensaoRepository suspensoes;
    private final EmailOutboxService outbox;
    private final ProtecaoEmailAcaoConta protecao;
    private final AuditoriaAdministrativaService auditoria;
    private final TransactionTemplate transacao;
    private final Clock clock;
    private final SecureRandom aleatorio = new SecureRandom();

    public void solicitarRecuperacao(String identificador, String ip) {
        protecao.exigirConfiguracao();
        String normalizado = identificador == null ? "" : normalizarEmail(identificador);
        boolean email = normalizado.contains("@");
        if (!email) {
            normalizado = normalizado.replace(".", "").replace("-", "");
        }
        String chave = normalizado.length() <= 256 ? normalizado : "";
        if (!tokens.admitirRecuperacao(protecao.chaveLimite("identificador", chave), protecao.chaveLimite("ip", ip))) {
            return;
        }
        transacao.executeWithoutResult(status -> {
            Optional<Usuario> titular = email && !chave.isEmpty()
                    ? usuarios.buscarIdPorEmailNormalizado(chave).flatMap(usuarios::bloquearParaAutenticacao)
                    .filter(usuario -> normalizarEmail(usuario.getEmail()).equals(chave))
                    : ValidadorCpf.ehValido(chave) ? usuarios.bloquearPorCpf(chave) : Optional.empty();
            titular.filter(Usuario::podeAutenticar).ifPresent(usuario -> {
                Instant agora = agora();
                if (tokens.contarRecuperacoes(usuario.getId(), agora.minus(Duration.ofHours(1))) < 3) {
                    emitir(usuario, RECUPERACAO_SENHA, normalizarEmail(usuario.getEmail()), agora);
                }
            });
        });
    }

    @Transactional
    public void redefinirSenha(String token, String senha) {
        byte[] hash = hashValido(token);
        Usuario usuario = titular(hash, RECUPERACAO_SENHA);
        exigirContaDisponivel(usuario);
        Instant agora = agora();
        consumir(hash, usuario, RECUPERACAO_SENHA, agora);
        cadastro.substituirSenha(usuario, senha);
        usuario.setAlteracaoSenhaObrigatoria(false);
        usuarios.flush();
        sessoes.revogarTodas(usuario.getId(), agora, "RECUPERACAO_SENHA");
        auditar(RECUPERACAO_SENHA_USUARIO, usuario, "Redefinição confirmada.");
    }

    @Transactional
    public void solicitarVerificacao(IdentidadeSessao identidade) {
        Usuario usuario = titularDaSessao(identidade);
        Instant agora = agora();
        tokens.revogar(usuario.getId(), VERIFICACAO_EMAIL.name(), agora);
        emitir(usuario, VERIFICACAO_EMAIL, normalizarEmail(usuario.getEmail()), agora);
    }

    @Transactional
    public void solicitarAlteracaoEmail(IdentidadeSessao identidade, String email) {
        Usuario usuario = titularDaSessao(identidade);
        tokens.bloquearDestino(email);
        Instant agora = agora();
        if (normalizarEmail(usuario.getEmail()).equals(email)
                || usuarios.buscarIdPorEmailNormalizado(email).isPresent()
                || tokens.destinoReservado(email, usuario.getId(), agora)) {
            throw conflitoEmail();
        }
        tokens.revogar(usuario.getId(), ALTERACAO_EMAIL.name(), agora);
        emitir(usuario, ALTERACAO_EMAIL, email, agora);
    }

    @Transactional
    public void confirmarEmail(String token, boolean alteracao) {
        Finalidade finalidade = alteracao ? ALTERACAO_EMAIL : VERIFICACAO_EMAIL;
        byte[] hash = hashValido(token);
        Usuario usuario = titular(hash, finalidade);
        exigirContaDisponivel(usuario);
        Instant agora = agora();
        String destino = consumir(hash, usuario, finalidade, agora);
        if (!alteracao && !normalizarEmail(usuario.getEmail()).equals(destino)) {
            throw tokenInvalido();
        }
        if (alteracao) {
            if (!tokens.confirmarEmail(usuario.getId(), destino, agora)) {
                throw conflitoEmail();
            }
        } else {
            usuario.setEmailVerificadoEm(agora);
        }
        auditar(alteracao ? ALTERACAO_EMAIL_USUARIO : VERIFICACAO_EMAIL_USUARIO, usuario,
                alteracao ? "Alteração de endereço confirmada." : "Endereço verificado.");
    }

    @Transactional
    public UsuarioDetalheResponse cadastrarComAtivacao(UUID admin, CadastroUsuarioComAtivacaoRequest dados) {
        protecao.exigirConfiguracao();
        var resposta = gestao.cadastrarComAtivacao(admin, dados);
        var usuario = usuarios.bloquearParaAutenticacao(resposta.id()).orElseThrow();
        emitirAtivacao(admin, usuario);
        return resposta;
    }

    @Transactional
    public void reenviarAtivacao(UUID admin, UUID id) {
        gestao.consultar(admin, id);
        Usuario usuario = usuarios.bloquearParaAutenticacao(id).orElseThrow();
        exigirAtivacaoAprovada(usuario);
        emitirAtivacao(admin, usuario);
    }

    @Transactional
    public void confirmarAtivacao(String token, String novaSenha) {
        byte[] hash = hashValido(token);
        Usuario usuario = titular(hash, ATIVACAO_ADMINISTRATIVA);
        exigirAtivacaoAprovada(usuario);
        Instant agora = agora();
        String destino = consumir(hash, usuario, ATIVACAO_ADMINISTRATIVA, agora);
        if (!normalizarEmail(usuario.getEmail()).equals(destino)) {
            throw tokenInvalido();
        }
        cadastro.definirSenhaInicial(usuario, novaSenha);
        usuario.setAtivacaoPendente(false);
        usuario.setAlteracaoSenhaObrigatoria(false);
        usuario.setEmailVerificadoEm(agora);
        usuarios.flush();
        sessoes.revogarTodas(usuario.getId(), agora, "ATIVACAO_CONTA");
        auditar(ATIVACAO_USUARIO, usuario, "Ativação administrativa confirmada.");
    }

    private void emitirAtivacao(UUID admin, Usuario usuario) {
        Instant agora = agora();
        tokens.revogar(usuario.getId(), ATIVACAO_ADMINISTRATIVA.name(), agora);
        emitir(usuario, ATIVACAO_ADMINISTRATIVA, normalizarEmail(usuario.getEmail()), agora);
        auditoria.registrarAcaoAdmin(SOLICITACAO_ATIVACAO_USUARIO, "USUARIO", usuario.getId(), admin,
                "Ativação por e-mail autorizada.", null, null);
    }

    private void emitir(Usuario usuario, Finalidade finalidade, String destino, Instant agora) {
        protecao.exigirConfiguracao();
        byte[] bytes = new byte[32];
        aleatorio.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        UUID id = UUID.randomUUID();
        String correlacao = id.toString();
        String template = finalidade.name();
        tokens.emitir(id, hash(token), usuario.getId(), template, destino, agora, finalidade.validade);
        outbox.enfileirar(destino, finalidade.assunto, template,
                protecao.proteger(token, template, destino, correlacao), correlacao);
    }

    private Usuario titularDaSessao(IdentidadeSessao identidade) {
        if (identidade == null) {
            throw new AccessDeniedException("Sessão exigida.");
        }
        Usuario usuario = usuarios.bloquearParaAutenticacao(identidade.usuarioId())
                .filter(Usuario::podeAutenticar).orElseThrow(() -> new AccessDeniedException("Conta indisponível."));
        autenticacao.validarSessao(identidade.sessaoId(), usuario.getId());
        return usuario;
    }

    private Usuario titular(byte[] hash, Finalidade finalidade) {
        return tokens.titular(hash, finalidade.name()).flatMap(usuarios::bloquearParaAutenticacao)
                .orElseThrow(AcaoContaService::tokenInvalido);
    }

    private String consumir(byte[] hash, Usuario usuario, Finalidade finalidade, Instant agora) {
        return tokens.consumir(hash, usuario.getId(), finalidade.name(), agora)
                .orElseThrow(AcaoContaService::tokenInvalido);
    }

    private void exigirContaDisponivel(Usuario usuario) {
        if (!usuario.podeAutenticar()) {
            throw tokenInvalido();
        }
    }

    private void exigirAtivacaoAprovada(Usuario usuario) {
        if (!usuario.isAtivacaoPendente() || !usuario.isAtivo() || !usuario.isHabilitado() || usuario.isBloqueado()
                || suspensoes.existsSuspensaoVigenteParaData(usuario.getId(), LocalDate.now(clock))) {
            throw tokenInvalido();
        }
    }

    private void auditar(TipoAcaoAuditoriaAdministrativa acao, Usuario usuario, String motivo) {
        auditoria.registrarAcaoSistema(acao, "USUARIO", usuario.getId(), motivo, null, null);
    }

    public static String normalizarEmail(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    private Instant agora() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static byte[] hashValido(String token) {
        if (token == null || !token.matches("[A-Za-z0-9_-]{43}")) {
            throw tokenInvalido();
        }
        return hash(token);
    }

    private static byte[] hash(String token) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 indisponível.", ex);
        }
    }

    private static ResponseStatusException tokenInvalido() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Solicitação inválida ou expirada.");
    }

    private static RegraNegocioException conflitoEmail() {
        return new RegraNegocioException("Endereço de e-mail indisponível.");
    }

    enum Finalidade {
        RECUPERACAO_SENHA(Duration.ofMinutes(30), "Recuperação de senha"),
        VERIFICACAO_EMAIL(Duration.ofHours(24), "Verificação de e-mail"),
        ALTERACAO_EMAIL(Duration.ofHours(24), "Confirmação de novo e-mail"),
        ATIVACAO_ADMINISTRATIVA(Duration.ofHours(24), "Ativação de conta");

        private final Duration validade;
        private final String assunto;

        Finalidade(Duration validade, String assunto) {
            this.validade = validade;
            this.assunto = assunto;
        }
    }
}