package com.maragogi.maragobus.service;

import com.maragogi.maragobus.dto.cadastro.SolicitacaoCadastroRequest;
import com.maragogi.maragobus.dto.cadastro.SolicitacaoCadastroResponse;
import com.maragogi.maragobus.entity.SolicitacaoCadastro;
import com.maragogi.maragobus.entity.Usuario;
import com.maragogi.maragobus.enums.StatusSolicitacaoCadastro;
import com.maragogi.maragobus.enums.TipoAcaoAuditoriaAdministrativa;
import com.maragogi.maragobus.enums.TipoUsuario;
import com.maragogi.maragobus.exception.CpfInvalidoException;
import com.maragogi.maragobus.exception.RecursoNaoEncontradoException;
import com.maragogi.maragobus.exception.RegraNegocioException;
import com.maragogi.maragobus.repository.SolicitacaoCadastroRepository;
import com.maragogi.maragobus.repository.UsuarioRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class SolicitacaoCadastroService {

    static final String TEMPLATE_VERIFICACAO_EMAIL = "VERIFICACAO_EMAIL_CADASTRO";

    private static final Duration VALIDADE_TOKEN_VERIFICACAO = Duration.ofHours(24);
    private static final Duration EXPIRACAO_SEM_VERIFICACAO = Duration.ofDays(30);
    private static final List<StatusSolicitacaoCadastro> STATUS_ABERTOS = List.of(
            StatusSolicitacaoCadastro.PENDENTE_VERIFICACAO_EMAIL,
            StatusSolicitacaoCadastro.AGUARDANDO_APROVACAO
    );

    private final SolicitacaoCadastroRepository solicitacaoRepository;
    private final UsuarioRepository usuarioRepository;
    private final EmailOutboxService emailOutboxService;
    private final ProtecaoEmailAcaoConta protecaoEmail;
    private final AuditoriaAdministrativaService auditoriaService;

    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
    private final SecureRandom secureRandom = new SecureRandom();

    @Transactional
    public SolicitacaoCadastroResponse solicitarCadastro(SolicitacaoCadastroRequest request, String correlationId) {
        String cpfLimpo = limparDigitos(request.cpf());
        if (cpfLimpo.length() != 11) {
            throw new CpfInvalidoException();
        }
        String emailNormalizado = EmailOutboxService.normalizarDestinatario(request.email());
        String telefoneLimpo = limparDigitos(request.telefone());

        // Unicidade inclusive contra usuários inativos e solicitações abertas
        if (usuarioRepository.existsByCpf(cpfLimpo)
                || solicitacaoRepository.existsByCpfAndStatusIn(cpfLimpo, STATUS_ABERTOS)) {
            throw new RegraNegocioException("Já existe cadastro ou solicitação em andamento para este CPF.");
        }
        if (usuarioRepository.existsByEmailIgnoreCase(emailNormalizado)
                || solicitacaoRepository.existsByEmailIgnoreCaseAndStatusIn(emailNormalizado, STATUS_ABERTOS)) {
            throw new RegraNegocioException("Já existe cadastro ou solicitação em andamento para este e-mail.");
        }

        protecaoEmail.exigirConfiguracao();
        Instant agora = Instant.now();
        String tokenBruto = gerarTokenSeguro();
        String tokenHash = sha256Hex(tokenBruto);

        var solicitacao = SolicitacaoCadastro.builder()
                .nome(request.nome().trim())
                .cpf(cpfLimpo)
                .telefone(telefoneLimpo)
                .endereco(request.endereco().trim())
                .email(emailNormalizado)
                .senhaHash(passwordEncoder.encode(request.senha()))
                .status(StatusSolicitacaoCadastro.PENDENTE_VERIFICACAO_EMAIL)
                .tokenVerificacaoHash(tokenHash)
                .tokenExpiraEm(agora.plus(VALIDADE_TOKEN_VERIFICACAO))
                .expiraEm(agora.plus(EXPIRACAO_SEM_VERIFICACAO))
                .criadoEm(agora)
                .build();

        var salva = solicitacaoRepository.saveAndFlush(solicitacao);

        String correlacao = EmailOutboxService.normalizarCorrelacao(correlationId);
        emailOutboxService.enfileirar(
                emailNormalizado,
                "MaragoBus - Confirme seu e-mail",
                TEMPLATE_VERIFICACAO_EMAIL,
                protecaoEmail.proteger(tokenBruto, TEMPLATE_VERIFICACAO_EMAIL, emailNormalizado, correlacao),
                correlacao
        );

        return SolicitacaoCadastroResponse.de(salva);
    }

    @Transactional
    public SolicitacaoCadastroResponse verificarEmail(String tokenBruto) {
        if (tokenBruto == null || tokenBruto.isBlank()) {
            throw new RegraNegocioException("Token de verificação é obrigatório.");
        }

        String tokenHash = sha256Hex(tokenBruto.trim());
        var solicitacao = solicitacaoRepository.findByTokenVerificacaoHash(tokenHash)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Token de verificação inválido."));

        Instant agora = Instant.now();

        if (solicitacao.getStatus() != StatusSolicitacaoCadastro.PENDENTE_VERIFICACAO_EMAIL) {
            throw new RegraNegocioException("Esta solicitação não está pendente de verificação de e-mail.");
        }
        if (agora.isAfter(solicitacao.getExpiraEm())) {
            solicitacao.setStatus(StatusSolicitacaoCadastro.EXPIRADA);
            solicitacao.setTokenVerificacaoHash(null);
            solicitacaoRepository.save(solicitacao);
            throw new RegraNegocioException("Solicitação expirada após 30 dias sem verificação.");
        }
        if (solicitacao.getTokenExpiraEm() == null || agora.isAfter(solicitacao.getTokenExpiraEm())) {
            throw new RegraNegocioException("Token de verificação expirado (validade de 24 horas).");
        }

        solicitacao.setStatus(StatusSolicitacaoCadastro.AGUARDANDO_APROVACAO);
        solicitacao.setEmailVerificadoEm(agora);
        solicitacao.setTokenVerificacaoHash(null);
        solicitacao.setTokenExpiraEm(null);

        return SolicitacaoCadastroResponse.de(solicitacaoRepository.save(solicitacao));
    }

    @Transactional
    public SolicitacaoCadastroResponse aprovar(UUID solicitacaoId, UUID adminId, String motivo, String correlationId) {
        exigirAdministrador(adminId);
        var solicitacao = buscarSolicitacaoOuFalhar(solicitacaoId);
        Instant agora = Instant.now();

        if (solicitacao.getStatus() == StatusSolicitacaoCadastro.PENDENTE_VERIFICACAO_EMAIL) {
            if (agora.isAfter(solicitacao.getExpiraEm())) {
                solicitacao.setStatus(StatusSolicitacaoCadastro.EXPIRADA);
                solicitacaoRepository.save(solicitacao);
            }
            throw new RegraNegocioException("Não é possível aprovar solicitação sem e-mail verificado.");
        }
        if (solicitacao.getStatus() != StatusSolicitacaoCadastro.AGUARDANDO_APROVACAO) {
            throw new RegraNegocioException("Apenas solicitações aguardando aprovação podem ser aprovadas.");
        }

        if (usuarioRepository.existsByCpf(solicitacao.getCpf())
                || usuarioRepository.existsByEmailIgnoreCase(solicitacao.getEmail())) {
            throw new RegraNegocioException("Já existe usuário cadastrado com este CPF ou e-mail.");
        }

        var novoUsuario = Usuario.builder()
                .nome(solicitacao.getNome())
                .cpf(solicitacao.getCpf())
                .telefone(solicitacao.getTelefone())
                .endereco(solicitacao.getEndereco())
                .email(solicitacao.getEmail())
                .emailVerificadoEm(solicitacao.getEmailVerificadoEm())
                .senha(solicitacao.getSenhaHash())
                .ativo(true)
                .tipoUsuario(TipoUsuario.ALUNO)
                .build();

        var usuarioSalvo = usuarioRepository.saveAndFlush(novoUsuario);

        solicitacao.setStatus(StatusSolicitacaoCadastro.APROVADA);
        solicitacao.setDecididoEm(agora);
        solicitacao.setDecididoPorAdminId(adminId);
        solicitacao.setMotivoDecisao(motivo.trim());
        solicitacao.setUsuarioCriadoId(usuarioSalvo.getId());
        var atualizada = solicitacaoRepository.save(solicitacao);

        auditoriaService.registrarAcaoAdmin(
                TipoAcaoAuditoriaAdministrativa.APROVACAO_SOLICITACAO_CADASTRO,
                "SolicitacaoCadastro",
                atualizada.getId(),
                adminId,
                motivo,
                "status: AGUARDANDO_APROVACAO -> APROVADA; usuarioId=" + usuarioSalvo.getId(),
                correlationId
        );

        emailOutboxService.enfileirar(
                atualizada.getEmail(),
                "MaragoBus - Cadastro aprovado",
                "CADASTRO_APROVADO",
                "solicitacaoId=" + atualizada.getId() + ";status=APROVADA",
                correlationId
        );

        return SolicitacaoCadastroResponse.de(atualizada);
    }

    @Transactional
    public SolicitacaoCadastroResponse rejeitar(UUID solicitacaoId, UUID adminId, String motivo, String correlationId) {
        exigirAdministrador(adminId);
        var solicitacao = buscarSolicitacaoOuFalhar(solicitacaoId);

        if (solicitacao.getStatus() != StatusSolicitacaoCadastro.AGUARDANDO_APROVACAO
                && solicitacao.getStatus() != StatusSolicitacaoCadastro.PENDENTE_VERIFICACAO_EMAIL) {
            throw new RegraNegocioException("Esta solicitação não pode mais ser rejeitada.");
        }

        StatusSolicitacaoCadastro statusAnterior = solicitacao.getStatus();
        solicitacao.setStatus(StatusSolicitacaoCadastro.REJEITADA);
        solicitacao.setDecididoEm(Instant.now());
        solicitacao.setDecididoPorAdminId(adminId);
        solicitacao.setMotivoDecisao(motivo.trim());
        solicitacao.setTokenVerificacaoHash(null);
        var atualizada = solicitacaoRepository.save(solicitacao);

        auditoriaService.registrarAcaoAdmin(
                TipoAcaoAuditoriaAdministrativa.REJEICAO_SOLICITACAO_CADASTRO,
                "SolicitacaoCadastro",
                atualizada.getId(),
                adminId,
                motivo,
                "status: " + statusAnterior + " -> REJEITADA",
                correlationId
        );

        emailOutboxService.enfileirar(
                atualizada.getEmail(),
                "MaragoBus - Solicitação de cadastro não aprovada",
                "CADASTRO_REJEITADO",
                "solicitacaoId=" + atualizada.getId() + ";status=REJEITADA",
                correlationId
        );

        return SolicitacaoCadastroResponse.de(atualizada);
    }

    private void exigirAdministrador(UUID id) {
        if (id == null || usuarioRepository.findById(id)
                .filter(u -> u.podeAutenticar() && u.getTipoUsuario() == TipoUsuario.ADMIN).isEmpty()) {
            throw new AccessDeniedException("Administrador indisponivel.");
        }
    }

    private SolicitacaoCadastro buscarSolicitacaoOuFalhar(UUID id) {
        return solicitacaoRepository.findById(id)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Solicitação de cadastro não encontrada."));
    }

    private String limparDigitos(String valor) {
        return valor == null ? "" : valor.replaceAll("\\D", "");
    }

    private String gerarTokenSeguro() {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String sha256Hex(String valor) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(valor.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Algoritmo SHA-256 indisponível.", e);
        }
    }
}
