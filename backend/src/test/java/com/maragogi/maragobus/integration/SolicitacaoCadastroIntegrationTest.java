package com.maragogi.maragobus.integration;

import com.maragogi.maragobus.dto.cadastro.SolicitacaoCadastroRequest;
import com.maragogi.maragobus.entity.SolicitacaoCadastro;
import com.maragogi.maragobus.entity.Usuario;
import com.maragogi.maragobus.enums.StatusSolicitacaoCadastro;
import com.maragogi.maragobus.enums.TipoAcaoAuditoriaAdministrativa;
import com.maragogi.maragobus.enums.TipoUsuario;
import com.maragogi.maragobus.exception.RegraNegocioException;
import com.maragogi.maragobus.repository.EmailOutboxRepository;
import com.maragogi.maragobus.repository.EventoAuditoriaAdministrativaRepository;
import com.maragogi.maragobus.repository.SolicitacaoCadastroRepository;
import com.maragogi.maragobus.repository.UsuarioRepository;
import com.maragogi.maragobus.service.EmailOutboxService;
import com.maragogi.maragobus.service.SolicitacaoCadastroService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Import(PostgresTestConfiguration.class)
class SolicitacaoCadastroIntegrationTest {

    @Autowired SolicitacaoCadastroService solicitacaoService;
    @Autowired EmailOutboxService emailOutboxService;
    @Autowired SolicitacaoCadastroRepository solicitacaoRepository;
    @Autowired EmailOutboxRepository emailOutboxRepository;
    @Autowired UsuarioRepository usuarioRepository;
    @Autowired EventoAuditoriaAdministrativaRepository auditoriaRepository;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired JdbcTemplate jdbc;

    private TransactionTemplate transacao;

    @BeforeEach
    void preparar() {
        transacao = new TransactionTemplate(transactionManager);
        transacao.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        limpar();
        garantirIndicesUnicosParciais();
    }

    @AfterEach
    void limparApos() {
        limpar();
    }

    private void limpar() {
        jdbc.execute("TRUNCATE TABLE eventos_auditoria_administrativa, email_outbox, solicitacoes_cadastro, usuarios CASCADE");
    }

    private void garantirIndicesUnicosParciais() {
        jdbc.execute("""
                CREATE UNIQUE INDEX IF NOT EXISTS uk_solicitacao_cadastro_cpf_aberta
                ON solicitacoes_cadastro (cpf)
                WHERE status IN ('PENDENTE_VERIFICACAO_EMAIL', 'AGUARDANDO_APROVACAO')
                """);
        jdbc.execute("""
                CREATE UNIQUE INDEX IF NOT EXISTS uk_solicitacao_cadastro_email_aberta
                ON solicitacoes_cadastro (LOWER(email))
                WHERE status IN ('PENDENTE_VERIFICACAO_EMAIL', 'AGUARDANDO_APROVACAO')
                """);
    }

    private UUID cadastrarAdmin() {
        return usuarioRepository.saveAndFlush(Usuario.builder()
                .nome("Admin ficticio").cpf("39053344705").telefone("82911111111")
                .endereco("Centro").email("admin@example.test").senha("hash-de-teste")
                .tipoUsuario(TipoUsuario.ADMIN).build()).getId();
    }

    private SolicitacaoCadastroRequest requestPadrao(String cpf, String email) {
        return new SolicitacaoCadastroRequest(
                "Maria Silva",
                cpf,
                "82999998888",
                "Rua das Flores, 100 - Maragogi",
                email,
                "SenhaForte@2026"
        );
    }

    @Test
    void naoDeveCriarContaAutenticavelAntesDaVerificacaoEAprovacaoAdmin() {
        UUID adminId = cadastrarAdmin();
        var resultado = solicitacaoService.solicitarCadastro(
                requestPadrao("12345678901", "maria@aluno.edu.br"), "corr-fluxo-1");

        assertEquals(StatusSolicitacaoCadastro.PENDENTE_VERIFICACAO_EMAIL, resultado.solicitacao().status());
        assertEquals(1, usuarioRepository.count());

        // Não pode aprovar antes da verificação de e-mail
        assertThrows(RegraNegocioException.class, () ->
                solicitacaoService.aprovar(resultado.solicitacao().id(), adminId, "Tentativa precoce", "corr-1"));
        assertEquals(1, usuarioRepository.count());

        // Verifica e-mail com token válido -> ainda não cria conta autenticável
        var verificada = solicitacaoService.verificarEmail(resultado.tokenVerificacaoBruto());
        assertEquals(StatusSolicitacaoCadastro.AGUARDANDO_APROVACAO, verificada.status());
        assertNotNull(verificada.emailVerificadoEm());
        assertEquals(1, usuarioRepository.count());

        // Aprovação pelo ADMIN cria usuário ativo, grava auditoria e enfileira outbox sem vazar senha
        var aprovada = solicitacaoService.aprovar(verificada.id(), adminId, "Documentação conferida", "corr-aprov");
        assertEquals(StatusSolicitacaoCadastro.APROVADA, aprovada.status());
        assertNotNull(aprovada.usuarioCriadoId());
        assertEquals(2, usuarioRepository.count());

        var usuario = usuarioRepository.findById(aprovada.usuarioCriadoId()).orElseThrow();
        assertTrue(usuario.isAtivo());
        assertEquals(TipoUsuario.ALUNO, usuario.getTipoUsuario());

        var auditorias = auditoriaRepository.findByEntidadeTipoAndEntidadeIdOrderByInstanteAsc(
                "SolicitacaoCadastro", aprovada.id());
        assertEquals(1, auditorias.size());
        assertEquals(TipoAcaoAuditoriaAdministrativa.APROVACAO_SOLICITACAO_CADASTRO, auditorias.getFirst().getTipoAcao());
        assertEquals(adminId, auditorias.getFirst().getAutorId());

        var emails = emailOutboxRepository.findByDestinatarioIgnoreCaseOrderByCriadoEmAsc("maria@aluno.edu.br");
        assertEquals(2, emails.size());
        emails.forEach(e -> {
            assertFalse(e.getPayloadSeguro().contains("SenhaForte@2026"));
            assertFalse(e.getPayloadSeguro().contains("$2a$"));
        });
    }

    @Test
    void deveBloquearCpfEEmailDuplicadosInclusiveParaUsuarioInativo() {
        usuarioRepository.saveAndFlush(Usuario.builder()
                .nome("Aluno Inativo")
                .cpf("11122233344")
                .telefone("82988887777")
                .endereco("Centro")
                .email("inativo@aluno.edu.br")
                .senha("$2a$10$hashFakeValidoApenasParaTeste12345678901234567890")
                .ativo(false)
                .tipoUsuario(TipoUsuario.ALUNO)
                .build());

        assertThrows(RegraNegocioException.class, () -> solicitacaoService.solicitarCadastro(
                requestPadrao("11122233344", "novo@aluno.edu.br"), "corr-dup-cpf"));

        assertThrows(RegraNegocioException.class, () -> solicitacaoService.solicitarCadastro(
                requestPadrao("55566677788", "INATIVO@ALUNO.EDU.BR"), "corr-dup-email"));

        assertEquals(0, solicitacaoRepository.count());
        assertEquals(0, emailOutboxRepository.count());
    }

    @Test
    void deveRejeitarTokenExpirado24hESolicitacaoExpirada30Dias() {
        var r1 = solicitacaoService.solicitarCadastro(
                requestPadrao("22233344455", "tokenexp@aluno.edu.br"), "corr-exp-24h");

        var s1 = solicitacaoRepository.findById(r1.solicitacao().id()).orElseThrow();
        s1.setTokenExpiraEm(Instant.now().minus(Duration.ofMinutes(1)));
        solicitacaoRepository.saveAndFlush(s1);

        assertThrows(RegraNegocioException.class, () ->
                solicitacaoService.verificarEmail(r1.tokenVerificacaoBruto()));
        // Regressão A3: a marcação EXPIRADA não pode ser desfeita pelo rollback do erro.
        assertEquals(StatusSolicitacaoCadastro.EXPIRADA,
                solicitacaoRepository.findById(r1.solicitacao().id()).orElseThrow().getStatus());

        var r2 = solicitacaoService.solicitarCadastro(
                requestPadrao("33344455566", "solexp@aluno.edu.br"), "corr-exp-30d");

        var s2 = solicitacaoRepository.findById(r2.solicitacao().id()).orElseThrow();
        s2.setExpiraEm(Instant.now().minus(Duration.ofDays(1)));
        solicitacaoRepository.saveAndFlush(s2);

        assertThrows(RegraNegocioException.class, () ->
                solicitacaoService.verificarEmail(r2.tokenVerificacaoBruto()));
        var expirada30d = solicitacaoRepository.findById(r2.solicitacao().id()).orElseThrow();
        assertEquals(StatusSolicitacaoCadastro.EXPIRADA, expirada30d.getStatus());
        assertNull(expirada30d.getTokenVerificacaoHash());
    }

    @Test
    void deveRejeitarSolicitacaoComAuditoriaESemCriarUsuario() {
        var resultado = solicitacaoService.solicitarCadastro(
                requestPadrao("44455566677", "rejeitado@aluno.edu.br"), "corr-rej-1");
        solicitacaoService.verificarEmail(resultado.tokenVerificacaoBruto());

        UUID adminId = cadastrarAdmin();
        var rejeitada = solicitacaoService.rejeitar(
                resultado.solicitacao().id(), adminId, "Comprovante divergente", "corr-rej-2");

        assertEquals(StatusSolicitacaoCadastro.REJEITADA, rejeitada.status());
        assertNull(rejeitada.usuarioCriadoId());
        assertEquals(1, usuarioRepository.count());

        var auditorias = auditoriaRepository.findByEntidadeTipoAndEntidadeIdOrderByInstanteAsc(
                "SolicitacaoCadastro", rejeitada.id());
        assertEquals(1, auditorias.size());
        assertEquals(TipoAcaoAuditoriaAdministrativa.REJEICAO_SOLICITACAO_CADASTRO, auditorias.getFirst().getTipoAcao());
    }

    @Test
    void deveEvitarDuplicataConcorrenteNoPostgres() throws Exception {
        int threads = 6;
        var executor = Executors.newFixedThreadPool(threads);
        var inicio = new CountDownLatch(1);
        var sucessos = new AtomicInteger(0);
        var falhas = new AtomicInteger(0);
        var futuros = new ArrayList<Future<?>>();

        for (int i = 0; i < threads; i++) {
            final int idx = i;
            futuros.add(executor.submit(() -> {
                inicio.await();
                try {
                    solicitacaoService.solicitarCadastro(
                            requestPadrao("99988877766", "concorrente@aluno.edu.br"),
                            "corr-conc-" + idx);
                    sucessos.incrementAndGet();
                } catch (Exception e) {
                    falhas.incrementAndGet();
                }
                return null;
            }));
        }

        inicio.countDown();
        for (var futuro : futuros) {
            futuro.get();
        }
        executor.shutdown();

        assertEquals(1, sucessos.get());
        assertEquals(threads - 1, falhas.get());
        assertEquals(1, solicitacaoRepository.count());
    }

    @Test
    void deveFazerRollbackCompletoQuandoOutboxFalharNaMesmaTransacao() {
        assertThrows(RegraNegocioException.class, () -> transacao.executeWithoutResult(status -> {
            solicitacaoRepository.saveAndFlush(SolicitacaoCadastro.builder()
                    .nome("Teste Rollback")
                    .cpf("77788899900")
                    .telefone("82999990000")
                    .endereco("Centro")
                    .email("rollback@aluno.edu.br")
                    .senhaHash("$2a$10$hashFakeValidoApenasParaTeste12345678901234567890")
                    .status(StatusSolicitacaoCadastro.PENDENTE_VERIFICACAO_EMAIL)
                    .expiraEm(Instant.now().plus(Duration.ofDays(30)))
                    .criadoEm(Instant.now())
                    .build());

            // Outbox bloqueia envio de senha em texto ou hash e força rollback da transação inteira
            emailOutboxService.enfileirar(
                    "rollback@aluno.edu.br",
                    "Assunto proibido",
                    "TESTE_ROLLBACK",
                    "senha=12345678",
                    "corr-rollback-outbox"
            );
        }));

        assertEquals(0, solicitacaoRepository.count());
        assertEquals(0, emailOutboxRepository.count());
    }
}