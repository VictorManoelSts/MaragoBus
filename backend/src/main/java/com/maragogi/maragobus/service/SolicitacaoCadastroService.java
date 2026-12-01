package com.maragogi.maragobus.service;

import com.maragogi.maragobus.dto.cadastro.SolicitacaoCadastroAdminResponse;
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
import com.maragogi.maragobus.validation.ValidadorCpf;
import com.maragogi.maragobus.validation.ValidadorSenha;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.validation.annotation.Validated;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

@Service
@Validated
@RequiredArgsConstructor
public class SolicitacaoCadastroService {

    static final String TEMPLATE_VERIFICACAO_EMAIL = "VERIFICACAO_EMAIL_CADASTRO";

    private static final Duration VALIDADE_TOKEN_VERIFICACAO = Duration.ofHours(24);
    private static final Duration EXPIRACAO_SEM_VERIFICACAO = Duration.ofDays(30);
    /** Máximo de reemissões do código por solicitação (política anti-abuso; reemissão só após o código vencer). */
    static final int MAX_REEMISSOES_VERIFICACAO = 3;
    private static final String ASSUNTO_VERIFICACAO = "MaragoBus - Confirme seu e-mail";
    static final String MSG_TOKEN_EXPIRADO = "Token de verificação expirado (validade de 24 horas). Solicite um novo código.";
    static final String MSG_SOLICITACAO_EXPIRADA = "Solicitação expirada após 30 dias sem verificação.";
    private static final List<StatusSolicitacaoCadastro> STATUS_ABERTOS = List.of(
            StatusSolicitacaoCadastro.PENDENTE_VERIFICACAO_EMAIL,
            StatusSolicitacaoCadastro.AGUARDANDO_APROVACAO
    );

    private final SolicitacaoCadastroRepository solicitacaoRepository;
    private final UsuarioRepository usuarioRepository;
    private final UsuarioService usuarioService;
    private final CatalogoAcademicoCadastro catalogoAcademico;
    private final EmailOutboxService emailOutboxService;
    private final ProtecaoEmailAcaoConta protecaoEmail;
    private final AuditoriaAdministrativaService auditoriaService;
    private final TransactionTemplate transacao;
    private final Clock clock;

    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
    private final SecureRandom secureRandom = new SecureRandom();

    /**
     * Resultado de uma transação que deve ser confirmada mesmo quando a operação termina em erro de negócio.
     * A transição durável (ex.: EXPIRADA) é commitada; o erro só é lançado depois do commit, e por isso
     * não provoca rollback.
     */
    private record Desfecho<T>(T valor, RuntimeException erroAposCommit) {
        static <T> Desfecho<T> sucesso(T valor) {
            return new Desfecho<>(valor, null);
        }

        static <T> Desfecho<T> falha(RuntimeException erro) {
            return new Desfecho<>(null, erro);
        }
    }

    private <T> T commitarEDepoisFalhar(Supplier<Desfecho<T>> corpo) {
        Desfecho<T> desfecho = transacao.execute(status -> corpo.get());
        if (desfecho == null) {
            throw new IllegalStateException("Transação de cadastro sem resultado.");
        }
        if (desfecho.erroAposCommit() != null) {
            throw desfecho.erroAposCommit();
        }
        return desfecho.valor();
    }

    @Transactional
    public SolicitacaoCadastroResponse solicitarCadastro(@Valid @NotNull SolicitacaoCadastroRequest request, String correlationId) {
        String cpfLimpo = limparDigitos(request.cpf());
        if (!ValidadorCpf.ehValido(cpfLimpo)) {
            throw new CpfInvalidoException();
        }
        ValidadorSenha.validar(request.senha());
        String emailNormalizado = EmailOutboxService.normalizarDestinatario(request.email());
        String telefoneLimpo = limparDigitos(request.telefone());

        Instant agora = agora();

        // Solicitações PENDENTE já vencidas (token 24h / prazo 30 dias) deixam de ocupar CPF/e-mail.
        // O UPDATE é condicional e atômico; não toca AGUARDANDO_APROVACAO, APROVADA nem REJEITADA.
        solicitacaoRepository.expirarPendentesVencidas(cpfLimpo, emailNormalizado, agora,
                StatusSolicitacaoCadastro.PENDENTE_VERIFICACAO_EMAIL, StatusSolicitacaoCadastro.EXPIRADA);

        // Unicidade inclusive contra usuários inativos e solicitações abertas
        if (usuarioRepository.existsByCpf(cpfLimpo)
                || solicitacaoRepository.existsByCpfAndStatusIn(cpfLimpo, STATUS_ABERTOS)) {
            throw new RegraNegocioException("Já existe cadastro ou solicitação em andamento para este CPF.");
        }
        if (usuarioRepository.existsByEmailIgnoreCase(emailNormalizado)
                || solicitacaoRepository.existsByEmailIgnoreCaseAndStatusIn(emailNormalizado, STATUS_ABERTOS)) {
            throw new RegraNegocioException("Já existe cadastro ou solicitação em andamento para este e-mail.");
        }

        catalogoAcademico.buscarOfertaAtiva(request.cursoOfertadoId());
        catalogoAcademico.buscarPontoAtivo(request.pontoEmbarquePadraoId());

        protecaoEmail.exigirConfiguracao();
        String tokenBruto = gerarTokenSeguro();
        String tokenHash = sha256Hex(tokenBruto);

        var solicitacao = SolicitacaoCadastro.builder()
                .nome(request.nome().trim())
                .cpf(cpfLimpo)
                .telefone(telefoneLimpo)
                .endereco(request.endereco().trim())
                .email(emailNormalizado)
                .senhaHash(passwordEncoder.encode(request.senha()))
                .cursoOfertadoId(request.cursoOfertadoId())
                .semestreAtual(request.semestreAtual())
                .pontoEmbarquePadraoId(request.pontoEmbarquePadraoId())
                .status(StatusSolicitacaoCadastro.PENDENTE_VERIFICACAO_EMAIL)
                .tokenVerificacaoHash(tokenHash)
                .tokenExpiraEm(agora.plus(VALIDADE_TOKEN_VERIFICACAO))
                .expiraEm(agora.plus(EXPIRACAO_SEM_VERIFICACAO))
                .criadoEm(agora)
                .build();

        var salva = solicitacaoRepository.saveAndFlush(solicitacao);

        enfileirarVerificacao(emailNormalizado, tokenBruto, correlationId);

        return SolicitacaoCadastroResponse.de(salva);
    }

    /**
     * Verifica o e-mail. A transição para EXPIRADA é persistida em transação própria que confirma (commit) antes
     * de o erro HTTP ser lançado; um rollback do erro não desfaz mais a marcação.
     */
    public SolicitacaoCadastroResponse verificarEmail(String tokenBruto) {
        if (tokenBruto == null || tokenBruto.isBlank()) {
            throw new RegraNegocioException("Token de verificação é obrigatório.");
        }
        String tokenHash = sha256Hex(tokenBruto.trim());

        return this.<SolicitacaoCadastroResponse>commitarEDepoisFalhar(() -> {
            var solicitacao = solicitacaoRepository.bloquearPorTokenHash(tokenHash)
                    .orElseThrow(() -> new RecursoNaoEncontradoException("Token de verificação inválido."));
            Instant agora = agora();

            if (solicitacao.getStatus() == StatusSolicitacaoCadastro.EXPIRADA) {
                return Desfecho.falha(registrarExpiracao(solicitacao, agora));
            }
            if (solicitacao.getStatus() != StatusSolicitacaoCadastro.PENDENTE_VERIFICACAO_EMAIL) {
                throw new RegraNegocioException("Esta solicitação não está pendente de verificação de e-mail.");
            }
            if (vencida(solicitacao, agora)) {
                return Desfecho.falha(registrarExpiracao(solicitacao, agora));
            }

            solicitacao.setStatus(StatusSolicitacaoCadastro.AGUARDANDO_APROVACAO);
            solicitacao.setEmailVerificadoEm(agora);
            solicitacao.setTokenVerificacaoHash(null);
            solicitacao.setTokenExpiraEm(null);
            return Desfecho.sucesso(SolicitacaoCadastroResponse.de(solicitacaoRepository.save(solicitacao)));
        });
    }

    /**
     * Reemite o código de verificação de uma solicitação cujo código de 24h venceu. A posse do código vencido
     * identifica a solicitação (não há enumeração por CPF/e-mail). Gera novo token (apenas o hash é gravado),
     * novo prazo de 24h e invalida o anterior ao trocar o hash. O prazo de 30 dias não é prorrogado.
     * Tudo (estado + outbox) é atômico: falha ao enfileirar desfaz a reemissão inteira.
     */
    public SolicitacaoCadastroResponse reemitirVerificacao(String tokenAntigoBruto, String correlationId) {
        if (tokenAntigoBruto == null || tokenAntigoBruto.isBlank()) {
            throw new RegraNegocioException("Token de verificação é obrigatório.");
        }
        String hashAntigo = sha256Hex(tokenAntigoBruto.trim());
        try {
            return this.<SolicitacaoCadastroResponse>commitarEDepoisFalhar(() -> {
                var solicitacao = solicitacaoRepository.bloquearPorTokenHash(hashAntigo)
                        .orElseThrow(() -> new RecursoNaoEncontradoException("Token de verificação inválido."));
                Instant agora = agora();

                StatusSolicitacaoCadastro status = solicitacao.getStatus();
                if (status != StatusSolicitacaoCadastro.EXPIRADA
                        && status != StatusSolicitacaoCadastro.PENDENTE_VERIFICACAO_EMAIL) {
                    throw new RegraNegocioException("Esta solicitação não permite reemissão do código.");
                }
                if (status == StatusSolicitacaoCadastro.PENDENTE_VERIFICACAO_EMAIL && !vencida(solicitacao, agora)) {
                    throw new RegraNegocioException("O código atual ainda é válido. Use-o ou aguarde o vencimento.");
                }
                if (agora.isAfter(solicitacao.getExpiraEm())) {
                    return Desfecho.falha(registrarExpiracao(solicitacao, agora));
                }
                if (solicitacao.getReemissoesVerificacao() >= MAX_REEMISSOES_VERIFICACAO) {
                    throw new RegraNegocioException(
                            "Limite de reemissões atingido. Faça uma nova solicitação de cadastro.");
                }
                // Conta já criada ou identificador tomado por outra solicitação aberta: não reocupa o índice.
                if (usuarioRepository.existsByCpf(solicitacao.getCpf())
                        || usuarioRepository.existsByEmailIgnoreCase(solicitacao.getEmail())) {
                    throw new RegraNegocioException("Já existe cadastro ou solicitação em andamento para este CPF ou e-mail.");
                }
                solicitacao.setStatus(StatusSolicitacaoCadastro.EXPIRADA); // fora do índice parcial durante a checagem
                if (solicitacaoRepository.existsByCpfAndStatusIn(solicitacao.getCpf(), STATUS_ABERTOS)
                        || solicitacaoRepository.existsByEmailIgnoreCaseAndStatusIn(solicitacao.getEmail(), STATUS_ABERTOS)) {
                    throw new RegraNegocioException("Já existe cadastro ou solicitação em andamento para este CPF ou e-mail.");
                }

                protecaoEmail.exigirConfiguracao();
                String tokenBruto = gerarTokenSeguro();
                solicitacao.setStatus(StatusSolicitacaoCadastro.PENDENTE_VERIFICACAO_EMAIL);
                solicitacao.setTokenVerificacaoHash(sha256Hex(tokenBruto));
                solicitacao.setTokenExpiraEm(agora.plus(VALIDADE_TOKEN_VERIFICACAO));
                solicitacao.setReemissoesVerificacao(solicitacao.getReemissoesVerificacao() + 1);
                var salva = solicitacaoRepository.saveAndFlush(solicitacao);

                enfileirarVerificacao(salva.getEmail(), tokenBruto, correlationId);
                return Desfecho.sucesso(SolicitacaoCadastroResponse.de(salva));
            });
        } catch (DataIntegrityViolationException e) {
            // Índice parcial único de CPF/e-mail abertos: outra solicitação ocupou o identificador entre a checagem e o flush.
            throw new RegraNegocioException("Já existe cadastro ou solicitação em andamento para este CPF ou e-mail.");
        }
    }

    private void enfileirarVerificacao(String email, String token, String correlationId) {
        String destinatario = EmailOutboxService.normalizarDestinatario(email);
        String correlacao = EmailOutboxService.normalizarCorrelacao(correlationId);
        emailOutboxService.enfileirar(destinatario, ASSUNTO_VERIFICACAO, TEMPLATE_VERIFICACAO_EMAIL,
                protecaoEmail.proteger(token, TEMPLATE_VERIFICACAO_EMAIL, destinatario, correlacao), correlacao);
    }

    private boolean vencida(SolicitacaoCadastro s, Instant agora) {
        return agora.isAfter(s.getExpiraEm())
                || s.getTokenExpiraEm() == null || agora.isAfter(s.getTokenExpiraEm());
    }

    /**
     * Garante EXPIRADA (idempotente) e devolve o erro apropriado, para lançar após o commit. Vencida pelos 30 dias,
     * descarta o hash do token (não há reemissão possível); vencida só pelo token de 24h, mantém o hash para o
     * pedido de novo código.
     */
    private RegraNegocioException registrarExpiracao(SolicitacaoCadastro s, Instant agora) {
        boolean prazoTotalVencido = agora.isAfter(s.getExpiraEm());
        if (s.getStatus() != StatusSolicitacaoCadastro.EXPIRADA) {
            s.setStatus(StatusSolicitacaoCadastro.EXPIRADA);
        }
        if (prazoTotalVencido) {
            s.setTokenVerificacaoHash(null);
            s.setTokenExpiraEm(null);
        }
        solicitacaoRepository.saveAndFlush(s);
        return new RegraNegocioException(prazoTotalVencido ? MSG_SOLICITACAO_EXPIRADA : MSG_TOKEN_EXPIRADO);
    }

    private Instant agora() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    @Transactional(readOnly = true)
    public Page<SolicitacaoCadastroAdminResponse> consultarFila(
            UUID administradorId, StatusSolicitacaoCadastro status, int pagina, int tamanho) {
        exigirAdministrador(administradorId);
        return solicitacaoRepository.findByStatusOrderByCriadoEmAscIdAsc(status, PageRequest.of(pagina, tamanho));
    }

    public SolicitacaoCadastroResponse aprovar(UUID solicitacaoId, UUID adminId, String motivo, String correlationId) {
        return this.<SolicitacaoCadastroResponse>commitarEDepoisFalhar(() -> aprovarNaTransacao(solicitacaoId, adminId, motivo, correlationId));
    }

    private Desfecho<SolicitacaoCadastroResponse> aprovarNaTransacao(
            UUID solicitacaoId, UUID adminId, String motivo, String correlationId) {
        exigirAdministrador(adminId);
        var solicitacao = bloquearSolicitacaoOuFalhar(solicitacaoId);
        Instant agora = agora();

        if (solicitacao.getStatus() == StatusSolicitacaoCadastro.PENDENTE_VERIFICACAO_EMAIL) {
            if (vencida(solicitacao, agora)) {
                registrarExpiracao(solicitacao, agora); // persistido e commitado; o erro abaixo é lançado após o commit
            }
            return Desfecho.falha(new RegraNegocioException("Não é possível aprovar solicitação sem e-mail verificado."));
        }
        if (solicitacao.getStatus() != StatusSolicitacaoCadastro.AGUARDANDO_APROVACAO) {
            throw new RegraNegocioException("Apenas solicitações aguardando aprovação podem ser aprovadas.");
        }

        if (solicitacao.getEmailVerificadoEm() == null) {
            throw new RegraNegocioException("Não é possível aprovar solicitação sem e-mail verificado.");
        }
        if (solicitacao.getCursoOfertadoId() == null || solicitacao.getSemestreAtual() == null
                || solicitacao.getPontoEmbarquePadraoId() == null) {
            throw new RegraNegocioException("A solicitação precisa de dados acadêmicos completos para ser aprovada.");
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

        var usuarioSalvo = usuarioService.salvarAlunoComPerfil(novoUsuario,
                solicitacao.getCursoOfertadoId(), solicitacao.getSemestreAtual(), solicitacao.getPontoEmbarquePadraoId());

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

        return Desfecho.sucesso(SolicitacaoCadastroResponse.de(atualizada));
    }

    @Transactional
    public SolicitacaoCadastroResponse rejeitar(UUID solicitacaoId, UUID adminId, String motivo, String correlationId) {
        exigirAdministrador(adminId);
        var solicitacao = bloquearSolicitacaoOuFalhar(solicitacaoId);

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

    private SolicitacaoCadastro bloquearSolicitacaoOuFalhar(UUID id) {
        return solicitacaoRepository.bloquearPorId(id)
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
