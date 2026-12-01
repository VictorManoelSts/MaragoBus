package com.maragogi.maragobus.integration;

import com.jayway.jsonpath.JsonPath;
import com.maragogi.maragobus.entity.Usuario;
import com.maragogi.maragobus.enums.TipoUsuario;
import com.maragogi.maragobus.repository.UsuarioRepository;
import com.maragogi.maragobus.service.EmailOutboxService;
import com.maragogi.maragobus.service.EmailOutboxWorker;
import com.maragogi.maragobus.service.ProtecaoEmailAcaoConta;
import jakarta.mail.MessagingException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"spring.flyway.enabled=true", "spring.jpa.hibernate.ddl-auto=validate",
        "maragobus.acoes-conta.chave-base64=AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8="})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Import({PostgresTestConfiguration.class, AcaoContaIntegrationTest.TempoControlado.class})
@ExtendWith(OutputCaptureExtension.class)
class AcaoContaIntegrationTest {
    private static final String CPF = "52998224725";
    private static final String EMAIL = "conta@example.test";
    private static final String SENHA = "SenhaFicticia89!";
    private static final String NOVA_SENHA = "OutraFicticia72!";
    private static final String RECUPERACAO = "RECUPERACAO_SENHA";
    private static final String VERIFICACAO = "VERIFICACAO_EMAIL";
    private static final String ALTERACAO = "ALTERACAO_EMAIL";
    private static final String ATIVACAO = "ATIVACAO_ADMINISTRATIVA";
    private static final Instant INICIO = Instant.parse("2026-11-30T12:00:00Z");

    @Autowired DataSource dataSource;
    @Autowired PlatformTransactionManager transacoes;
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired UsuarioRepository usuarios;
    @Autowired PasswordEncoder senhas;
    @Autowired ProtecaoEmailAcaoConta protecao;
    @Autowired Relogio relogio;
    @MockitoSpyBean EmailOutboxService outbox;

    @BeforeEach
    void preparar() {
        jdbc.execute("truncate usuarios, email_outbox, tentativas_recuperacao_conta cascade");
        relogio.atual = INICIO;
    }

    @Test
    void recuperacaoNeutraLimitaTresEmissoesPorContaNaJanelaMovel() throws Exception {
        criar(CPF, EMAIL, TipoUsuario.MOTORISTA);
        solicitar("ausente@example.test", "192.0.2.1");
        solicitar("11144477735", "192.0.2.1");
        for (String identificador : List.of(CPF, "529.982.247-25", " CONTA@EXAMPLE.TEST ", EMAIL)) {
            solicitar(identificador, "192.0.2.1");
        }
        assertThat(contar(RECUPERACAO)).isEqualTo(3);
        relogio.atual = INICIO.plusSeconds(3600).minusNanos(1000);
        solicitar(EMAIL, "192.0.2.2");
        assertThat(contar(RECUPERACAO)).isEqualTo(3);
        relogio.atual = INICIO.plusSeconds(3600);
        solicitar(CPF, "192.0.2.2");
        assertThat(contar(RECUPERACAO)).isEqualTo(4);
    }

    @Test
    void limitaIdentificadorEmIpsDistintosEIpEmIdentificadoresDistintos() throws Exception {
        for (int i = 1; i <= 6; i++) {
            solicitar(CPF, "192.0.2." + i);
        }
        criar(CPF, EMAIL, TipoUsuario.MOTORISTA);
        solicitar("529.982.247-25", "192.0.2.7");
        assertThat(contar(RECUPERACAO)).isZero();
        for (int i = 0; i < 20; i++) {
            solicitar("desconhecido" + i + "@example.test", "198.51.100.10");
        }
        solicitar(EMAIL, "198.51.100.10");
        assertThat(contar(RECUPERACAO)).isZero();
        solicitar(EMAIL, "198.51.100.11");
        assertThat(contar(RECUPERACAO)).isEqualTo(1);
    }

    @Test
    void recuperacaoRejeitaSenhaInvalidaEReusoERevogaTodasAsSessoes(CapturedOutput logs) throws Exception {
        criar(CPF, EMAIL, TipoUsuario.ADMIN);
        String primeiro = entrar(CPF);
        String segundo = entrar(CPF);
        solicitar(CPF, "192.0.2.1");
        String token = token(RECUPERACAO, EMAIL);
        confirmar("/verificacao-email", token, 400);
        redefinir(token, "curta", 409);
        redefinir(token, SENHA, 409);
        redefinir(token, NOVA_SENHA, 204);
        redefinir(token, "TerceiraFicticia66!", 400);
        for (String acesso : List.of(primeiro, segundo)) {
            mvc.perform(get("/api/usuarios").header("Authorization", "Bearer " + acesso))
                    .andExpect(status().isUnauthorized());
        }
        assertThat(jdbc.queryForObject("""
                select count(*) from sessoes_autenticadas where motivo_revogacao = 'RECUPERACAO_SENHA'
                """, Integer.class)).isEqualTo(2);
        mvc.perform(login(CPF, NOVA_SENHA)).andExpect(status().isOk());
        assertThat(logs.getAll()).doesNotContain(token, SENHA, NOVA_SENHA);
    }

    @Test
    void fronteiraDeTrintaMinutos() throws Exception {
        criar(CPF, EMAIL, TipoUsuario.MOTORISTA);
        solicitar(CPF, "192.0.2.1");
        String primeiro = token(RECUPERACAO, EMAIL);
        relogio.atual = INICIO.plusNanos(1000);
        solicitar(CPF, "192.0.2.1");
        String segundo = token(RECUPERACAO, EMAIL);
        relogio.atual = INICIO.plus(Duration.ofMinutes(30));
        redefinir(primeiro, NOVA_SENHA, 400);
        redefinir(segundo, NOVA_SENHA, 204);
    }

    @Test
    void somenteUmConsumoSimultaneoConfirmaSenha() throws Exception {
        criar(CPF, EMAIL, TipoUsuario.MOTORISTA);
        solicitar(CPF, "192.0.2.1");
        String token = token(RECUPERACAO, EMAIL);
        assertThat(concorrer(() -> codigoRedefinicao(token, NOVA_SENHA),
                () -> codigoRedefinicao(token, "TerceiraFicticia66!"))).containsExactlyInAnyOrder(204, 400);
    }

    @Test
    void contaDesativadaRevogaTokenESolicitacaoPermaneceNeutra() throws Exception {
        var usuario = criar(CPF, EMAIL, TipoUsuario.MOTORISTA);
        solicitar(CPF, "192.0.2.1");
        String token = token(RECUPERACAO, EMAIL);
        jdbc.update("update usuarios set ativo = false where id = ?", usuario.getId());
        solicitar(CPF, "192.0.2.1");
        redefinir(token, NOVA_SENHA, 400);
        assertThat(usuarios.findById(usuario.getId()).orElseThrow().isAtivo()).isFalse();
        assertThat(contar(RECUPERACAO)).isEqualTo(1);
    }

    @Test
    void verificacaoExpiraEmVinteEQuatroHoras() throws Exception {
        var usuario = criar(CPF, EMAIL, TipoUsuario.MOTORISTA);
        String acesso = entrar(CPF);
        solicitarVerificacao(acesso);
        String primeiro = token(VERIFICACAO, EMAIL);
        relogio.atual = INICIO.plus(Duration.ofHours(24));
        confirmar("/verificacao-email", primeiro, 400);
        solicitarVerificacao(acesso);
        String segundo = token(VERIFICACAO, EMAIL);
        relogio.atual = relogio.atual.plus(Duration.ofHours(24)).minusNanos(1000);
        confirmar("/verificacao-email", segundo, 204);
        assertThat(usuarios.findById(usuario.getId()).orElseThrow().getEmailVerificadoEm()).isEqualTo(relogio.atual);
    }

    @Test
    void preservaEmailAteConfirmacaoERevogaPedidoSubstituido() throws Exception {
        var usuario = criar(CPF, EMAIL, TipoUsuario.ADMIN);
        String acesso = entrar(CPF);
        mvc.perform(json("/api/auth/alteracao-email", "{\"email\":\"novo@example.test\"}"))
                .andExpect(status().isUnauthorized());
        alterar(acesso, "primeiro@example.test", 202);
        String primeiro = token(ALTERACAO, "primeiro@example.test");
        alterar(acesso, " NOVO@Example.Test ", 202);
        String segundo = token(ALTERACAO, "novo@example.test");
        assertThat(usuarios.findById(usuario.getId()).orElseThrow().getEmail()).isEqualTo(EMAIL);
        confirmar("/alteracao-email", primeiro, 400);
        confirmar("/verificacao-email", segundo, 400);
        confirmar("/alteracao-email", segundo, 204);
        assertThat(usuarios.findById(usuario.getId()).orElseThrow().getEmail()).isEqualTo("novo@example.test");
        mvc.perform(get("/api/usuarios").header("Authorization", "Bearer " + acesso)).andExpect(status().isOk());
    }

    @Test
    void pedidosConcorrentesReservamDestinoEColisaoNaConfirmacaoFazRollback() throws Exception {
        criar(CPF, EMAIL, TipoUsuario.MOTORISTA);
        criar("12345678909", "segunda@example.test", TipoUsuario.MOTORISTA);
        String acessoA = entrar(CPF);
        String acessoB = entrar("12345678909");
        alterar(acessoA, " SEGUNDA@EXAMPLE.TEST ", 409);
        String destino = "destino@example.test";
        assertThat(concorrer(() -> codigoAlteracao(acessoA, destino), () -> codigoAlteracao(acessoB, destino)))
                .containsExactlyInAnyOrder(202, 409);
        String token = token(ALTERACAO, destino);
        criar("11144477735", destino, TipoUsuario.MOTORISTA);
        confirmar("/alteracao-email", token, 409);
        assertThat(jdbc.queryForObject("""
                select count(*) from tokens_acao_conta where finalidade = 'ALTERACAO_EMAIL' and consumido_em is not null
                """, Integer.class)).isZero();
    }

    @Test
    void ativacaoExigeAdminMarcadorDeAprovacaoESenhaDefinidaPeloTitular(CapturedOutput logs) throws Exception {
        var admin = criar(CPF, EMAIL, TipoUsuario.ADMIN);
        var motorista = criar("12345678909", "motorista@example.test", TipoUsuario.MOTORISTA);
        String acesso = entrar(CPF);
        mvc.perform(post("/api/usuarios/{id}/ativacao", motorista.getId())
                .header("Authorization", "Bearer " + acesso)).andExpect(status().isBadRequest());
        mvc.perform(post("/api/usuarios/{id}/ativacao", admin.getId())
                        .header("Authorization", "Bearer " + entrar(motorista.getCpf())))
                .andExpect(status().isForbidden());

        String respostaCadastro = mvc.perform(json("/api/usuarios/com-ativacao", """
                        {"tipoUsuario":"MOTORISTA","dadosPessoais":{"nome":"Motorista ficticio","cpf":"11144477735",
                        "telefone":"82911111111","endereco":"Centro","email":"ativacao@example.test"}}
                        """).header("Authorization", "Bearer " + acesso))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        assertThat(respostaCadastro).doesNotContain("senha");

        var pendente = usuarios.findByCpf("11144477735").orElseThrow();
        assertThat(pendente.isAtivacaoPendente()).isTrue();
        assertThat(pendente.getSenha()).isNull();
        assertThatThrownBy(() -> jdbc.update("update usuarios set ativacao_pendente = false where id = ?", pendente.getId()))
                .isInstanceOf(DataIntegrityViolationException.class);

        String token = token(ATIVACAO, "ativacao@example.test");
        mvc.perform(login("11144477735", NOVA_SENHA)).andExpect(status().isUnauthorized());

        relogio.atual = INICIO.plus(Duration.ofHours(24));
        ativar(token, NOVA_SENHA, 400);

        mvc.perform(post("/api/usuarios/{id}/ativacao", pendente.getId())
                .header("Authorization", "Bearer " + acesso)).andExpect(status().isAccepted());
        String segundo = token(ATIVACAO, "ativacao@example.test");
        jdbc.update("update usuarios set bloqueado = true where id = ?", pendente.getId());
        ativar(segundo, NOVA_SENHA, 400);
        jdbc.update("update usuarios set bloqueado = false where id = ?", pendente.getId());
        ativar(segundo, NOVA_SENHA, 400);

        mvc.perform(post("/api/usuarios/{id}/ativacao", pendente.getId())
                .header("Authorization", "Bearer " + acesso)).andExpect(status().isAccepted());
        String terceiro = token(ATIVACAO, "ativacao@example.test");

        String senhaAcimaLimiteUtf8 = "Aa1!" + "é".repeat(35);
        ativar(terceiro, "curta", 409);
        ativar(terceiro, senhaAcimaLimiteUtf8, 409);
        mvc.perform(json("/api/auth/ativacao/confirmacao", "{\"token\":\"" + terceiro + "\"}"))
                .andExpect(status().isConflict());

        var aindaPendente = usuarios.findById(pendente.getId()).orElseThrow();
        assertThat(aindaPendente.isAtivacaoPendente()).isTrue();
        assertThat(aindaPendente.getSenha()).isNull();

        ativar(terceiro, NOVA_SENHA, 204);
        ativar(terceiro, "TerceiraFicticia66!", 400);

        var ativado = usuarios.findById(pendente.getId()).orElseThrow();
        assertThat(ativado.isAtivacaoPendente()).isFalse();
        assertThat(ativado.isAlteracaoSenhaObrigatoria()).isFalse();
        assertThat(ativado.getEmailVerificadoEm()).isEqualTo(relogio.atual);
        assertThat(ativado.getSenha()).isNotNull().isNotEqualTo(NOVA_SENHA);

        mvc.perform(login("11144477735", NOVA_SENHA)).andExpect(status().isOk());
        assertThat(logs.getAll()).doesNotContain(token, segundo, terceiro, NOVA_SENHA, senhaAcimaLimiteUtf8);
    }

    @Test
    void ativacaoConcorrentePermiteApenasUmaDefinicaoDeSenha() throws Exception {
        criar(CPF, EMAIL, TipoUsuario.ADMIN);
        String acesso = entrar(CPF);
        mvc.perform(json("/api/usuarios/com-ativacao", """
                        {"tipoUsuario":"MOTORISTA","dadosPessoais":{"nome":"Motorista concorrente","cpf":"11144477735",
                        "telefone":"82911111111","endereco":"Centro","email":"concorrente@example.test"}}
                        """).header("Authorization", "Bearer " + acesso))
                .andExpect(status().isCreated());
        String token = token(ATIVACAO, "concorrente@example.test");
        String outraSenha = "TerceiraFicticia66!";

        assertThat(concorrer(() -> codigoAtivacao(token, NOVA_SENHA),
                () -> codigoAtivacao(token, outraSenha))).containsExactlyInAnyOrder(204, 400);

        var ativado = usuarios.findByCpf("11144477735").orElseThrow();
        assertThat(ativado.isAtivacaoPendente()).isFalse();
        assertThat(ativado.getSenha()).isNotNull();

        int loginPrimeira = mvc.perform(login("11144477735", NOVA_SENHA)).andReturn().getResponse().getStatus();
        int loginSegunda = mvc.perform(login("11144477735", outraSenha)).andReturn().getResponse().getStatus();
        assertThat(List.of(loginPrimeira, loginSegunda)).containsExactlyInAnyOrder(200, 401);
    }

    @Test
    void falhaDeEnfileiramentoReverteEmissaoEEntregaSeguePendente(CapturedOutput logs) throws Exception {
        criar(CPF, EMAIL, TipoUsuario.MOTORISTA);
        EmailOutboxService alvo = AopTestUtils.getUltimateTargetObject(outbox);
        doThrow(new DataAccessResourceFailureException("Falha simulada")).doCallRealMethod()
                .when(alvo).enfileirar(eq(EMAIL), anyString(), eq(RECUPERACAO), anyString(), anyString());
        mvc.perform(json("/api/auth/recuperacao-senha", "{\"identificador\":\"" + CPF + "\"}"))
                .andExpect(status().isServiceUnavailable());
        assertThat(contar(RECUPERACAO)).isZero();
        solicitar(CPF, "192.0.2.1");
        String token = token(RECUPERACAO, EMAIL);
        assertThat(jdbc.queryForObject("""
                select status from email_outbox where tipo_template = 'RECUPERACAO_SENHA'
                """, String.class)).isEqualTo("PENDENTE");
        assertThat(logs.getAll()).doesNotContain(token, CPF, EMAIL);
    }

    @Test
    void workerEntregaSoDepoisDoCommitELimpaEnvelope(CapturedOutput logs) throws Exception {
        criar(CPF, EMAIL, TipoUsuario.MOTORISTA);
        var entregas = new ArrayList<String>();
        var worker = worker((id, destino, assunto, corpo) -> entregas.add(corpo));
        var transacao = new TransactionTemplate(transacoes);
        try (var executor = Executors.newSingleThreadExecutor()) {
            transacao.executeWithoutResult(status -> {
                emitirRecuperacao();
                try {
                    executor.submit(worker::processarLote).get(10, TimeUnit.SECONDS);
                } catch (Exception ex) {
                    throw new AssertionError(ex);
                }
                assertThat(entregas).isEmpty();
            });
        }
        String token = token(RECUPERACAO, EMAIL);
        worker.processarLote();
        assertThat(entregas).singleElement().asString().contains(token);
        assertTerminal("ENVIADO");
        assertThat(logs.getAll()).doesNotContain(token, entregas.getFirst(), EMAIL);
    }

    @Test
    void workerIgnoraEmissaoRevertida() {
        criar(CPF, EMAIL, TipoUsuario.MOTORISTA);
        new TransactionTemplate(transacoes).executeWithoutResult(status -> {
            emitirRecuperacao();
            status.setRollbackOnly();
        });
        worker((id, destino, assunto, corpo) -> { throw new AssertionError("Envio indevido"); }).processarLote();
        assertThat(contar(RECUPERACAO)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from email_outbox", Integer.class)).isZero();
    }

    @Test
    void workerAplicaBackoffProgressivoEAtingeLimiteSemRegistrarRespostaSmtp(CapturedOutput logs) throws Exception {
        criar(CPF, EMAIL, TipoUsuario.MOTORISTA);
        solicitar(EMAIL, "192.0.2.1");
        String token = token(RECUPERACAO, EMAIL);
        var chamadas = new AtomicInteger();
        var worker = worker((id, destino, assunto, corpo) -> {
            chamadas.incrementAndGet();
            throw new MessagingException("resposta-smtp-sensivel " + corpo);
        });
        worker.processarLote();
        assertThat(atrasoRestante()).isBetween(55L, 60L);
        worker.processarLote();
        assertThat(chamadas.get()).isEqualTo(1);
        adiantarProcessamento();
        worker.processarLote();
        assertThat(atrasoRestante()).isBetween(115L, 120L);
        adiantarProcessamento();
        worker.processarLote();
        assertThat(chamadas.get()).isEqualTo(3);
        assertTerminal("FALHA_DEFINITIVA");
        assertThat(logs.getAll()).doesNotContain(token, "resposta-smtp-sensivel", EMAIL);
    }

    @Test
    void doisWorkersNaoEnviamSimultaneamenteMesmoComPrazoVencido() throws Exception {
        criar(CPF, EMAIL, TipoUsuario.MOTORISTA);
        solicitar(EMAIL, "192.0.2.1");
        var iniciou = new CountDownLatch(1);
        var liberar = new CountDownLatch(1);
        var primeiro = worker((id, destino, assunto, corpo) -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            assertThat(jdbc.queryForObject("""
                    select count(*) from pg_stat_activity
                    where pid in (select pid from pg_locks where locktype = 'advisory' and granted)
                      and xact_start is not null
                    """, Integer.class)).isZero();
            iniciou.countDown();
            try {
                assertThat(liberar.await(10, TimeUnit.SECONDS)).isTrue();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new AssertionError(ex);
            }
        });
        try (var executor = Executors.newSingleThreadExecutor()) {
            var envio = executor.submit(primeiro::processarLote);
            try {
                assertThat(iniciou.await(10, TimeUnit.SECONDS)).isTrue();
                adiantarProcessamento();
                solicitar(EMAIL, "192.0.2.1");
                String tokenSegundo = token(RECUPERACAO, EMAIL);
                var entregas = new ArrayList<String>();
                var segundo = new EmailOutboxWorker(dataSource, protecao, relogio,
                        (id, destino, assunto, corpo) -> entregas.add(corpo), 1, 3,
                        Duration.ofMinutes(1), Duration.ofMinutes(10), Duration.ofMinutes(2));
                segundo.processarLote();
                assertThat(entregas).hasSize(1);
                assertThat(entregas.getFirst().contains(tokenSegundo)).isTrue();
            } finally {
                liberar.countDown();
            }
            envio.get(10, TimeUnit.SECONDS);
        }
        assertTerminal("ENVIADO");
    }

    @Test
    void recuperaEnvioAceitoSemConfirmacaoNoBancoComMesmoMessageId() throws Exception {
        criar(CPF, EMAIL, TipoUsuario.MOTORISTA);
        solicitar(EMAIL, "192.0.2.1");
        var ids = new ArrayList<String>();
        var worker = worker((id, destino, assunto, corpo) -> ids.add(id));
        jdbc.execute("""
                alter table email_outbox add constraint teste_falha_confirmacao check (status <> 'ENVIADO')
                """);
        try {
            assertThatThrownBy(worker::processarLote)
                    .isInstanceOf(DataAccessException.class);
            assertThat(ids).hasSize(1);
            assertThat(jdbc.queryForObject("select status from email_outbox", String.class))
                    .isEqualTo("PROCESSANDO");
        } finally {
            jdbc.execute("alter table email_outbox drop constraint teste_falha_confirmacao");
        }
        adiantarProcessamento();
        worker.processarLote();
        assertThat(ids).containsExactly(ids.getFirst(), ids.getFirst());
        assertTerminal("ENVIADO");
    }

    @Test
    void workerDescartaTokensExpiradosRevogadosEConsumidos() throws Exception {
        criar(CPF, EMAIL, TipoUsuario.MOTORISTA);
        solicitar(EMAIL, "192.0.2.1");
        solicitar(EMAIL, "192.0.2.1");
        solicitar(EMAIL, "192.0.2.1");
        var ids = jdbc.queryForList("select id from tokens_acao_conta order by id", UUID.class);
        jdbc.update("update tokens_acao_conta set consumido_em = emitido_em where id = ?", ids.get(0));
        jdbc.update("update tokens_acao_conta set revogado_em = emitido_em where id = ?", ids.get(1));
        jdbc.update("""
                update email_outbox set processar_apos = clock_timestamp() + interval '1 hour'
                where correlation_id = ?
                """, ids.get(2).toString());
        var worker = worker((id, destino, assunto, corpo) -> { throw new AssertionError("Token inválido enviado"); });
        worker.processarLote();
        assertThat(jdbc.queryForObject("select count(*) from email_outbox where motivo_falha = 'TOKEN_INVALIDO'",
                Integer.class)).isEqualTo(2);
        relogio.atual = INICIO.plusSeconds(1800);
        adiantarProcessamento();
        worker.processarLote();
        assertThat(jdbc.queryForList("select distinct expira_em - emitido_em = interval '30 minutes' from tokens_acao_conta",
                Boolean.class)).containsExactly(true);
        assertTerminal("FALHA_DEFINITIVA");
    }

    @Test
    void processamentoAbandonadoNaUltimaTentativaLimpaConteudoSemReenvio() throws Exception {
        criar(CPF, EMAIL, TipoUsuario.MOTORISTA);
        solicitar(EMAIL, "192.0.2.1");
        jdbc.update("""
                update email_outbox set status = 'PROCESSANDO', tentativas = 3,
                    processar_apos = clock_timestamp() - interval '1 second'
                """);
        worker((id, destino, assunto, corpo) -> { throw new AssertionError("Limite de tentativas excedido"); })
                .processarLote();
        assertTerminal("FALHA_DEFINITIVA");
    }

    @Test
    void workerEntregaOsQuatroTemplatesDasAcoesExistentes() throws Exception {
        criar(CPF, EMAIL, TipoUsuario.ADMIN);
        solicitar(EMAIL, "192.0.2.1");
        String acesso = entrar(CPF);
        solicitarVerificacao(acesso);
        alterar(acesso, "novo@example.test", 202);
        mvc.perform(json("/api/usuarios/com-ativacao", """
                {"tipoUsuario":"MOTORISTA","dadosPessoais":{"nome":"Motorista ficticio","cpf":"11144477735",
                "telefone":"82911111111","endereco":"Centro","email":"ativacao@example.test"}}
                """).header("Authorization", "Bearer " + acesso))
                .andExpect(status().isCreated());
        var tokens = List.of(token(RECUPERACAO, EMAIL), token(VERIFICACAO, EMAIL),
                token(ALTERACAO, "novo@example.test"), token(ATIVACAO, "ativacao@example.test"));
        var corpos = new ArrayList<String>();
        var worker = new EmailOutboxWorker(dataSource, protecao, relogio,
                (id, destino, assunto, corpo) -> corpos.add(corpo), 2, 3,
                Duration.ofMinutes(1), Duration.ofMinutes(10), Duration.ofMinutes(2));
        worker.processarLote();
        assertThat(corpos).hasSize(2);
        worker.processarLote();
        assertThat(corpos).hasSize(4);
        tokens.forEach(token -> assertThat(corpos.stream().filter(corpo -> corpo.contains(token)).count()).isEqualTo(1));
        assertTerminal("ENVIADO");
    }

    private EmailOutboxWorker worker(EmailOutboxWorker.Envio envio) {
        return new EmailOutboxWorker(dataSource, protecao, relogio, envio, 10, 3,
                Duration.ofMinutes(1), Duration.ofMinutes(10), Duration.ofMinutes(2));
    }

    private void emitirRecuperacao() {
        try {
            solicitar(EMAIL, "192.0.2.1");
        } catch (Exception ex) {
            throw new AssertionError(ex);
        }
    }

    private long atrasoRestante() {
        return jdbc.queryForObject("""
                select floor(extract(epoch from (processar_apos - clock_timestamp())))::bigint from email_outbox
                """, Long.class);
    }

    private void adiantarProcessamento() {
        jdbc.update("""
                update email_outbox set processar_apos = clock_timestamp() - interval '1 second'
                where status in ('PENDENTE', 'PROCESSANDO')
                """);
    }

    private void assertTerminal(String esperado) {
        assertThat(jdbc.queryForList("select distinct status from email_outbox", String.class))
                .containsExactly(esperado);
        assertThat(jdbc.queryForObject("""
                select count(*) from email_outbox where payload_seguro is not null or destinatario is not null
                """, Integer.class)).isZero();
    }

    private Usuario criar(String cpf, String email, TipoUsuario tipo) {
        return usuarios.saveAndFlush(Usuario.builder().nome("Conta ficticia").cpf(cpf).email(email)
                .senha(senhas.encode(SENHA)).telefone("82911111111").endereco("Centro").tipoUsuario(tipo).build());
    }

    private static MockHttpServletRequestBuilder json(String caminho, String corpo) {
        return post(caminho).contentType("application/json").content(corpo);
    }

    private void solicitar(String identificador, String ip) throws Exception {
        mvc.perform(json("/api/auth/recuperacao-senha", "{\"identificador\":\"" + identificador + "\"}")
                        .with(request -> { request.setRemoteAddr(ip); return request; }))
                .andExpect(status().isAccepted()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().string(""));
    }

    private void solicitarVerificacao(String acesso) throws Exception {
        mvc.perform(post("/api/auth/verificacao-email").header("Authorization", "Bearer " + acesso))
                .andExpect(status().isAccepted());
    }

    private void confirmar(String caminho, String token, int esperado) throws Exception {
        mvc.perform(json("/api/auth" + caminho + "/confirmacao", "{\"token\":\"" + token + "\"}"))
                .andExpect(status().is(esperado));
    }

    private int codigoAtivacao(String token, String senha) throws Exception {
        return mvc.perform(json("/api/auth/ativacao/confirmacao",
                        "{\"token\":\"" + token + "\",\"novaSenha\":\"" + senha + "\"}"))
                .andReturn().getResponse().getStatus();
    }

    private void ativar(String token, String senha, int esperado) throws Exception {
        assertThat(codigoAtivacao(token, senha)).isEqualTo(esperado);
    }

    private int codigoRedefinicao(String token, String senha) throws Exception {
        return mvc.perform(json("/api/auth/recuperacao-senha/confirmacao",
                        "{\"token\":\"" + token + "\",\"novaSenha\":\"" + senha + "\"}"))
                .andReturn().getResponse().getStatus();
    }

    private void redefinir(String token, String senha, int esperado) throws Exception {
        assertThat(codigoRedefinicao(token, senha)).isEqualTo(esperado);
    }

    private int codigoAlteracao(String acesso, String email) throws Exception {
        return mvc.perform(json("/api/auth/alteracao-email", "{\"email\":\"" + email + "\"}")
                .header("Authorization", "Bearer " + acesso)).andReturn().getResponse().getStatus();
    }

    private void alterar(String acesso, String email, int esperado) throws Exception {
        assertThat(codigoAlteracao(acesso, email)).isEqualTo(esperado);
    }

    private MockHttpServletRequestBuilder login(String cpf, String senha) {
        return json("/api/auth/login", "{\"cpf\":\"" + cpf + "\",\"senha\":\"" + senha + "\"}");
    }

    private String entrar(String cpf) throws Exception {
        return JsonPath.read(mvc.perform(login(cpf, SENHA)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.accessToken");
    }

    private int contar(String finalidade) {
        return jdbc.queryForObject("select count(*) from tokens_acao_conta where finalidade = ?", Integer.class, finalidade);
    }

    private String token(String finalidade, String email) {
        var registro = jdbc.queryForMap("""
                select payload_seguro, correlation_id from email_outbox
                where tipo_template = ? and destinatario = ? order by criado_em desc limit 1
                """, finalidade, email);
        String payload = (String) registro.get("payload_seguro");
        String correlacao = (String) registro.get("correlation_id");
        String token = protecao.abrir(payload, finalidade, email, correlacao);
        assertThat(payload).startsWith("v1.").doesNotContain(token);
        assertThat(jdbc.queryForObject("""
                select count(*) from tokens_acao_conta where id = ? and hash = sha256(convert_to(?, 'UTF8'))
                """, Integer.class, UUID.fromString(correlacao), token)).isEqualTo(1);
        return token;
    }

    private static List<Integer> concorrer(Callable<Integer> primeiro, Callable<Integer> segundo) throws Exception {
        var barreira = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var a = executor.submit(() -> { barreira.await(10, TimeUnit.SECONDS); return primeiro.call(); });
            var b = executor.submit(() -> { barreira.await(10, TimeUnit.SECONDS); return segundo.call(); });
            return List.of(a.get(15, TimeUnit.SECONDS), b.get(15, TimeUnit.SECONDS));
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TempoControlado {
        @Bean @Primary Relogio relogio() { return new Relogio(); }
    }

    static class Relogio extends Clock {
        volatile Instant atual = INICIO;
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(atual, zone); }
        @Override public Instant instant() { return atual; }
    }
}