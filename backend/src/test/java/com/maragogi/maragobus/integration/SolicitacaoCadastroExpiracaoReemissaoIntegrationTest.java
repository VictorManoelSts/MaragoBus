package com.maragogi.maragobus.integration;

import com.maragogi.maragobus.dto.cadastro.SolicitacaoCadastroRequest;
import com.maragogi.maragobus.dto.cadastro.SolicitacaoCadastroResponse;
import com.maragogi.maragobus.entity.EmailOutbox;
import com.maragogi.maragobus.entity.Usuario;
import com.maragogi.maragobus.enums.TipoUsuario;
import com.maragogi.maragobus.exception.RecursoNaoEncontradoException;
import com.maragogi.maragobus.exception.RegraNegocioException;
import com.maragogi.maragobus.service.ProtecaoEmailAcaoConta;
import com.maragogi.maragobus.service.SolicitacaoCadastroService;
import com.maragogi.maragobus.repository.EmailOutboxRepository;
import com.maragogi.maragobus.repository.UsuarioRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Card A3: expiração durável e reemissão do código de cadastro público.
 * PostgreSQL real (Testcontainers) com Flyway (V1_3 índices parciais, V1_11 reemissões) e ddl-auto=validate.
 */
@SpringBootTest(properties = {"spring.flyway.enabled=true", "spring.jpa.hibernate.ddl-auto=validate",
        "maragobus.acoes-conta.chave-base64=AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8="})
@AutoConfigureMockMvc
@Import(PostgresTestConfiguration.class)
class SolicitacaoCadastroExpiracaoReemissaoIntegrationTest {

    private static final String BASE = "/api/solicitacoes-cadastro";
    private static final String TEMPLATE = "VERIFICACAO_EMAIL_CADASTRO";

    @Autowired MockMvc mvc;
    @Autowired SolicitacaoCadastroService service;
    @Autowired UsuarioRepository usuarioRepository;
    @Autowired JdbcTemplate jdbc;
    private CatalogoCadastroFixture catalogo;
    @Autowired ProtecaoEmailAcaoConta protecao;
    @MockitoSpyBean EmailOutboxRepository outbox;
    @MockitoBean Clock clock;

    private static final Instant INICIO = Instant.parse("2026-01-01T12:00:00Z");

    @BeforeEach
    void preparar() {
        when(clock.instant()).thenReturn(INICIO);
        catalogo = CatalogoCadastroFixture.criar(jdbc);
        reset(outbox);
        limpar();
    }

    @AfterEach
    void encerrar() {
        reset(outbox);
        limpar();
    }

    private void limpar() {
        jdbc.execute("TRUNCATE TABLE eventos_auditoria_administrativa, email_outbox, solicitacoes_cadastro, usuarios CASCADE");
    }

    // ---------- helpers ----------

    private SolicitacaoCadastroRequest req(String cpf, String email) {
        return new SolicitacaoCadastroRequest("Maria Silva", cpf, "82999998888",
                "Rua das Flores, 100 - Maragogi", email, "SenhaForte@2026", catalogo.ofertaId(), 2, catalogo.pontoId());
    }

    private record CadastroComCodigo(SolicitacaoCadastroResponse solicitacao, String codigo) {}

    private CadastroComCodigo criar(String cpf, String email) {
        var solicitacao = service.solicitarCadastro(req(cpf, email), "corr-" + cpf);
        return new CadastroComCodigo(solicitacao, abrirUltimoCodigo(solicitacao.email()));
    }

    private String abrirUltimoCodigo(String email) {
        var mensagem = outbox.findByDestinatarioIgnoreCaseOrderByCriadoEmAsc(email).getLast();
        return protecao.abrir(mensagem.getPayloadSeguro(), TEMPLATE, mensagem.getDestinatario(),
                mensagem.getCorrelationId());
    }

    private void vencerToken24h(UUID id) {
        jdbc.update("update solicitacoes_cadastro set token_expira_em = ? where id = ?",
                INICIO.minusSeconds(60).atOffset(ZoneOffset.UTC), id);
    }

    private void vencerPrazo30Dias(UUID id) {
        jdbc.update("update solicitacoes_cadastro set expira_em = ? where id = ?",
                INICIO.minusSeconds(60).atOffset(ZoneOffset.UTC), id);
        vencerToken24h(id);
    }

    private String statusNoBanco(UUID id) {
        return jdbc.queryForObject("select status from solicitacoes_cadastro where id = ?", String.class, id);
    }

    private String hashNoBanco(UUID id) {
        return jdbc.queryForObject("select token_verificacao_hash from solicitacoes_cadastro where id = ?", String.class, id);
    }

    private Instant vencimentoCodigoNoBanco(UUID id) {
        return jdbc.queryForObject("select token_expira_em from solicitacoes_cadastro where id = ?",
                (rs, linha) -> {
                    var vencimento = rs.getObject(1, OffsetDateTime.class);
                    return vencimento == null ? null : vencimento.toInstant();
                }, id);
    }

    private int reemissoesNoBanco(UUID id) {
        return jdbc.queryForObject("select reemissoes_verificacao from solicitacoes_cadastro where id = ?", Integer.class, id);
    }

    private int contarOutbox(String email) {
        return jdbc.queryForObject(
                "select count(*) from email_outbox where tipo_template = ? and destinatario = ?",
                Integer.class, TEMPLATE, email);
    }

    private int contarSolicitacoes(String cpf) {
        return jdbc.queryForObject("select count(*) from solicitacoes_cadastro where cpf = ?", Integer.class, cpf);
    }

    private int contarAbertas(String cpf) {
        return jdbc.queryForObject("select count(*) from solicitacoes_cadastro where cpf = ? "
                + "and status in ('PENDENTE_VERIFICACAO_EMAIL','AGUARDANDO_APROVACAO')", Integer.class, cpf);
    }

    private String json(String token) {
        return "{\"token\":\"" + token + "\"}";
    }

    // ---------- 1. expiração durável ----------

    @Test
    void tokenExpirado_retorna409_eMantemPendenteNoPostgres() throws Exception {
        var r = criar("11111111707", "a1@aluno.edu.br");
        UUID id = r.solicitacao().id();
        String hashOriginal = hashNoBanco(id);
        vencerToken24h(id);

        mvc.perform(post(BASE + "/verificar-email").param("token", r.codigo()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("CONFLITO_NEGOCIO"));

        assertEquals("PENDENTE_VERIFICACAO_EMAIL", statusNoBanco(id));
        assertEquals(hashOriginal, hashNoBanco(id), "hash é mantido para permitir pedir novo código");
        assertEquals(0, jdbc.queryForObject("select count(*) from usuarios", Integer.class));
    }

    @Test
    void prazoDe30DiasVencido_persisteExpiradaEDescartaOHash() {
        var r = criar("22222222737", "a2@aluno.edu.br");
        UUID id = r.solicitacao().id();
        vencerPrazo30Dias(id);

        var erro = assertThrows(RegraNegocioException.class, () -> service.verificarEmail(r.codigo()));

        assertTrue(erro.getMessage().contains("30 dias"));
        assertEquals("EXPIRADA", statusNoBanco(id));
        assertNull(hashNoBanco(id));
    }

    @Test
    void tokenVencidoEhIdempotente_segundaTentativaContinuaPendente() {
        var r = criar("33333333767", "a3@aluno.edu.br");
        UUID id = r.solicitacao().id();
        vencerToken24h(id);

        assertThrows(RegraNegocioException.class, () -> service.verificarEmail(r.codigo()));
        assertThrows(RegraNegocioException.class, () -> service.verificarEmail(r.codigo()));

        assertEquals("PENDENTE_VERIFICACAO_EMAIL", statusNoBanco(id));
    }

    @Test
    void aprovarSolicitacaoPendenteComCodigoVencido_mantemPendente() {
        UUID adminId = usuarioRepository.saveAndFlush(Usuario.builder()
                .nome("Admin").cpf("39053344705").telefone("82911111111").endereco("Centro")
                .email("admin@example.test").senha("hash-de-teste").tipoUsuario(TipoUsuario.ADMIN).build()).getId();
        var r = criar("44444444797", "a4@aluno.edu.br");
        UUID id = r.solicitacao().id();
        vencerToken24h(id);

        assertThrows(RegraNegocioException.class, () -> service.aprovar(id, adminId, "Tentativa", "corr-apr"));

        assertEquals("PENDENTE_VERIFICACAO_EMAIL", statusNoBanco(id));
    }

    // ---------- 2. liberação de CPF/e-mail ----------

    @ParameterizedTest
    @ValueSource(longs = {-1, 0, 1})
    void novaSolicitacaoSoLiberaIdentidadeAos30Dias(long micros) {
        var antiga = criar("55555555717", "a5@aluno.edu.br");
        UUID id = antiga.solicitacao().id();
        when(clock.instant()).thenReturn(antiga.solicitacao().expiraEm().plusNanos(micros * 1_000));

        if (micros < 0) {
            assertThrows(RegraNegocioException.class, () -> criar("55555555717", "outro@aluno.edu.br"));
            assertThrows(RegraNegocioException.class, () -> criar("88888888705", "A5@aluno.edu.br"));
            assertEquals("PENDENTE_VERIFICACAO_EMAIL", statusNoBanco(id));
            assertEquals(1, contarSolicitacoes("55555555717"));
        } else {
            var nova = criar("55555555717", "A5@aluno.edu.br");
            assertNotEquals(id, nova.solicitacao().id());
            assertEquals("EXPIRADA", statusNoBanco(id));
            assertNull(hashNoBanco(id));
            assertNull(vencimentoCodigoNoBanco(id));
            assertEquals(1, contarAbertas("55555555717"));
            assertEquals(2, contarSolicitacoes("55555555717"));
        }
    }

    @ParameterizedTest
    @ValueSource(longs = {-1, 0, 1})
    void verificarRespeitaFronteiraDe24Horas(long micros) {
        var cadastro = criar("66666666747", "a6@aluno.edu.br");
        UUID id = cadastro.solicitacao().id();
        when(clock.instant()).thenReturn(INICIO.plus(Duration.ofHours(24)).plusNanos(micros * 1_000));

        if (micros < 0) {
            assertEquals("AGUARDANDO_APROVACAO", service.verificarEmail(cadastro.codigo()).status().name());
        } else {
            String hash = hashNoBanco(id);
            assertThrows(RegraNegocioException.class, () -> service.verificarEmail(cadastro.codigo()));
            assertEquals("PENDENTE_VERIFICACAO_EMAIL", statusNoBanco(id));
            assertEquals(hash, hashNoBanco(id));
        }
    }

    @ParameterizedTest
    @ValueSource(longs = {-1, 0, 1})
    void reemitirRespeitaFronteiraDe24Horas(long micros) {
        var cadastro = criar("77777777858", "a7@aluno.edu.br");
        UUID id = cadastro.solicitacao().id();
        when(clock.instant()).thenReturn(INICIO.plus(Duration.ofHours(24)).plusNanos(micros * 1_000));

        if (micros < 0) {
            assertThrows(RegraNegocioException.class,
                    () -> service.reemitirVerificacao(cadastro.codigo(), "corr"));
            assertEquals(0, reemissoesNoBanco(id));
            assertEquals(1, contarOutbox(cadastro.solicitacao().email()));
        } else {
            assertEquals(id, service.reemitirVerificacao(cadastro.codigo(), "corr").id());
            assertEquals(1, reemissoesNoBanco(id));
            assertEquals(2, contarOutbox(cadastro.solicitacao().email()));
        }
    }

    @ParameterizedTest
    @ValueSource(longs = {-1, 0, 1})
    void codigoReemitidoSoVerificaAntesDaFronteiraDe30Dias(long micros) {
        var cadastro = criar("66666666747", "fim@aluno.edu.br");
        var prazo = cadastro.solicitacao().expiraEm();
        when(clock.instant()).thenReturn(prazo.minus(Duration.ofHours(1)));
        var reemitida = service.reemitirVerificacao(cadastro.codigo(), "corr");
        assertEquals(prazo, reemitida.expiraEm());
        assertEquals(prazo, vencimentoCodigoNoBanco(reemitida.id()));

        String codigo = abrirUltimoCodigo(reemitida.email());
        when(clock.instant()).thenReturn(prazo.plusNanos(micros * 1_000));
        if (micros < 0) {
            assertEquals("AGUARDANDO_APROVACAO", service.verificarEmail(codigo).status().name());
        } else {
            var erro = assertThrows(RegraNegocioException.class, () -> service.verificarEmail(codigo));
            assertTrue(erro.getMessage().contains("30 dias"));
            assertEquals("EXPIRADA", statusNoBanco(reemitida.id()));
            assertNull(hashNoBanco(reemitida.id()));
            assertNull(vencimentoCodigoNoBanco(reemitida.id()));
        }
    }

    @ParameterizedTest
    @ValueSource(longs = {-1, 0, 1})
    void reemitirRespeitaFronteiraDe30Dias(long micros) {
        var cadastro = criar("77777777858", "prazo@aluno.edu.br");
        var prazo = cadastro.solicitacao().expiraEm();
        UUID id = cadastro.solicitacao().id();
        when(clock.instant()).thenReturn(prazo.plusNanos(micros * 1_000));

        if (micros < 0) {
            assertEquals(prazo, service.reemitirVerificacao(cadastro.codigo(), "corr").expiraEm());
            assertEquals(prazo, vencimentoCodigoNoBanco(id));
        } else {
            var erro = assertThrows(RegraNegocioException.class,
                    () -> service.reemitirVerificacao(cadastro.codigo(), "corr"));
            assertTrue(erro.getMessage().contains("30 dias"));
            assertEquals("EXPIRADA", statusNoBanco(id));
            assertNull(hashNoBanco(id));
            assertEquals(0, reemissoesNoBanco(id));
            assertEquals(1, contarOutbox(cadastro.solicitacao().email()));
        }
    }

    @Test
    void naoLiberaContaJaAprovada_nemSolicitacaoAguardandoAprovacao() {
        // Conta ativa existente (aprovada): identificador permanece ocupado.
        usuarioRepository.saveAndFlush(Usuario.builder()
                .nome("Aluno Ativo").cpf("99999999727").telefone("82988887777").endereco("Centro")
                .email("ativo@aluno.edu.br").senha("hash").ativo(true).tipoUsuario(TipoUsuario.ALUNO).build());
        assertThrows(RegraNegocioException.class, () -> criar("99999999727", "novo@aluno.edu.br"));
        assertThrows(RegraNegocioException.class, () -> criar("10101010133", "ativo@aluno.edu.br"));

        // AGUARDANDO_APROVACAO (e-mail verificado) nunca é varrida, mesmo com prazos antigos.
        var verificada = criar("12121212108", "ag@aluno.edu.br");
        service.verificarEmail(verificada.codigo());
        when(clock.instant()).thenReturn(verificada.solicitacao().expiraEm());
        assertThrows(RegraNegocioException.class, () -> criar("12121212108", "ag2@aluno.edu.br"));
        assertEquals("AGUARDANDO_APROVACAO", statusNoBanco(verificada.solicitacao().id()));
    }

    // ---------- 3. reemissão ----------

    @Test
    void reemitir_geraNovoTokenValidoPor24h_invalidaOAnterior_eEnfileiraOutbox() throws Exception {
        var r = criar("13131313188", "r1@aluno.edu.br");
        UUID id = r.solicitacao().id();
        String hashAntigo = hashNoBanco(id);
        vencerToken24h(id);
        assertThrows(RegraNegocioException.class, () -> service.verificarEmail(r.codigo()));
        int antes = contarOutbox("r1@aluno.edu.br");

        mvc.perform(post(BASE + "/reemitir-verificacao").contentType(MediaType.APPLICATION_JSON)
                        .content(json(r.codigo())))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.tokenVerificacaoBruto").doesNotExist())
                .andExpect(jsonPath("$.cursoOfertadoId").value(catalogo.ofertaId().toString()))
                .andExpect(jsonPath("$.semestreAtual").value(2))
                .andExpect(jsonPath("$.pontoEmbarquePadraoId").value(catalogo.pontoId().toString()))
                .andExpect(jsonPath("$.status").value("PENDENTE_VERIFICACAO_EMAIL"));

        assertEquals("PENDENTE_VERIFICACAO_EMAIL", statusNoBanco(id));
        assertNotEquals(hashAntigo, hashNoBanco(id));
        assertEquals(1, reemissoesNoBanco(id));
        assertEquals(INICIO.plus(Duration.ofHours(24)), vencimentoCodigoNoBanco(id));
        assertEquals(antes + 1, contarOutbox("r1@aluno.edu.br"));
        String payload = jdbc.queryForObject(
                "select payload_seguro from email_outbox where tipo_template = ? order by criado_em desc limit 1",
                String.class, TEMPLATE);
        assertTrue(payload.startsWith("v1."));
        assertFalse(payload.contains(abrirUltimoCodigo(r.solicitacao().email())));
        assertFalse(payload.contains(hashNoBanco(id)), "hash não vai ao outbox");
        assertEquals(64, hashNoBanco(id).length());

        // O código antigo continua inválido após a reemissão.
        mvc.perform(post(BASE + "/verificar-email").param("token", r.codigo()))
                .andExpect(status().isNotFound());
    }

    @Test
    void reemitir_soOTokenNovoVerifica_eAntigoEhNegado() {
        var r = criar("14141414166", "r2@aluno.edu.br");
        UUID id = r.solicitacao().id();
        vencerToken24h(id);

        var nova = service.reemitirVerificacao(r.codigo(), "corr-reemissao");
        String codigoNovo = abrirUltimoCodigo(nova.email());

        assertNotEquals(r.codigo(), codigoNovo);
        assertThrows(RecursoNaoEncontradoException.class, () -> service.verificarEmail(r.codigo()));
        assertThrows(RecursoNaoEncontradoException.class,
                () -> service.reemitirVerificacao(r.codigo(), "corr-replay"));
        var verificada = service.verificarEmail(codigoNovo);
        assertEquals("AGUARDANDO_APROVACAO", verificada.status().name());
        assertEquals(1, reemissoesNoBanco(id));
    }

    @Test
    void reemitir_comCodigoAindaValido_ehNegadoESemAlterarEstado() throws Exception {
        var r = criar("15151515144", "r3@aluno.edu.br");
        UUID id = r.solicitacao().id();
        String hash = hashNoBanco(id);

        mvc.perform(post(BASE + "/reemitir-verificacao").contentType(MediaType.APPLICATION_JSON)
                        .content(json(r.codigo())))
                .andExpect(status().isConflict());

        assertEquals(hash, hashNoBanco(id));
        assertEquals(0, reemissoesNoBanco(id));
        assertEquals(1, contarOutbox("r3@aluno.edu.br"));
    }

    @Test
    void reemitir_tokenDesconhecidoOuEmBranco() throws Exception {
        mvc.perform(post(BASE + "/reemitir-verificacao").contentType(MediaType.APPLICATION_JSON)
                        .content(json("token-que-nao-existe")))
                .andExpect(status().isNotFound());
        mvc.perform(post(BASE + "/reemitir-verificacao").contentType(MediaType.APPLICATION_JSON)
                        .content(json("  ")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void reemitir_prazoDe30DiasVencido_naoReemiteEDescartaHash() {
        var r = criar("16161616122", "r4@aluno.edu.br");
        UUID id = r.solicitacao().id();
        vencerPrazo30Dias(id);

        var erro = assertThrows(RegraNegocioException.class,
                () -> service.reemitirVerificacao(r.codigo(), "corr"));

        assertTrue(erro.getMessage().contains("30 dias"));
        assertEquals("EXPIRADA", statusNoBanco(id));
        assertNull(hashNoBanco(id));
        assertEquals(1, contarOutbox("r4@aluno.edu.br"));
    }

    @Test
    void reemitir_respeitaLimiteDeReemissoes() {
        var r = criar("17171717100", "r5@aluno.edu.br");
        UUID id = r.solicitacao().id();
        String codigo = r.codigo();
        for (int reemissao = 1; reemissao <= 3; reemissao++) {
            when(clock.instant()).thenReturn(INICIO.plus(Duration.ofDays(reemissao)));
            var resposta = service.reemitirVerificacao(codigo, "corr-" + reemissao);
            assertEquals(id, resposta.id());
            assertEquals(r.solicitacao().expiraEm(), resposta.expiraEm());
            assertEquals(reemissao, reemissoesNoBanco(id));
            codigo = abrirUltimoCodigo(resposta.email());
        }

        when(clock.instant()).thenReturn(INICIO.plus(Duration.ofDays(4)));
        String ultimoCodigo = codigo;
        String ultimoHash = hashNoBanco(id);
        var erro = assertThrows(RegraNegocioException.class,
                () -> service.reemitirVerificacao(ultimoCodigo, "corr-4"));

        assertTrue(erro.getMessage().contains("Limite"));
        assertThrows(RegraNegocioException.class, () -> criar("17171717100", "outro@aluno.edu.br"));
        assertThrows(RegraNegocioException.class, () -> criar("88888888705", "R5@aluno.edu.br"));
        assertEquals("PENDENTE_VERIFICACAO_EMAIL", statusNoBanco(id));
        assertEquals(ultimoHash, hashNoBanco(id));
        assertEquals(3, reemissoesNoBanco(id));
        assertEquals(4, contarOutbox("r5@aluno.edu.br"));
        assertEquals(1, contarSolicitacoes("17171717100"));
    }

    @Test
    void reemitir_naoReocupaIdentificadorTomadoPorNovaSolicitacao() {
        var antiga = criar("18181818199", "r6@aluno.edu.br");
        vencerToken24h(antiga.solicitacao().id());
        jdbc.update("update solicitacoes_cadastro set status = 'EXPIRADA' where id = ?",
                antiga.solicitacao().id());
        var nova = criar("18181818199", "r6@aluno.edu.br");

        assertThrows(RegraNegocioException.class,
                () -> service.reemitirVerificacao(antiga.codigo(), "corr"));

        assertEquals("EXPIRADA", statusNoBanco(antiga.solicitacao().id()));
        assertEquals("PENDENTE_VERIFICACAO_EMAIL", statusNoBanco(nova.solicitacao().id()));
        assertEquals(1, contarAbertas("18181818199"));
    }

    @Test
    void reemitir_naoPermiteQuandoJaExisteContaComOCpf() {
        var r = criar("19191919177", "r7@aluno.edu.br");
        UUID id = r.solicitacao().id();
        vencerToken24h(id);
        usuarioRepository.saveAndFlush(Usuario.builder()
                .nome("Conta").cpf("19191919177").telefone("82988887777").endereco("Centro")
                .email("conta@aluno.edu.br").senha("hash").ativo(true).tipoUsuario(TipoUsuario.ALUNO).build());

        assertThrows(RegraNegocioException.class, () -> service.reemitirVerificacao(r.codigo(), "corr"));
        assertEquals(0, reemissoesNoBanco(id));
    }

    @Test
    void reemitir_duasChamadasConcorrentes_umaVence_estadoConsistente() throws Exception {
        var r = criar("20202020266", "r8@aluno.edu.br");
        UUID id = r.solicitacao().id();
        vencerToken24h(id);
        int antes = contarOutbox("r8@aluno.edu.br");
        int threads = 4;
        var executor = Executors.newFixedThreadPool(threads);
        var barreira = new CyclicBarrier(threads);
        var sucessos = new AtomicInteger();
        var falhas = new AtomicInteger();
        var futuros = new ArrayList<Future<?>>();
        for (int i = 0; i < threads; i++) {
            final int n = i;
            futuros.add(executor.submit(() -> {
                barreira.await(10, TimeUnit.SECONDS);
                try {
                    service.reemitirVerificacao(r.codigo(), "corr-conc-" + n);
                    sucessos.incrementAndGet();
                } catch (RuntimeException e) {
                    falhas.incrementAndGet();
                }
                return null;
            }));
        }
        for (var f : futuros) {
            f.get(30, TimeUnit.SECONDS);
        }
        executor.shutdown();

        assertEquals(1, sucessos.get());
        assertEquals(threads - 1, falhas.get());
        assertEquals(1, reemissoesNoBanco(id));
        assertEquals(antes + 1, contarOutbox("r8@aluno.edu.br"));
        assertEquals("PENDENTE_VERIFICACAO_EMAIL", statusNoBanco(id));
        assertEquals(1, contarAbertas("20202020266"));
    }

    // ---------- 4. atomicidade com a outbox ----------

    @Test
    void falhaAoEnfileirarNaReemissao_desfazTudo_eMantemPendenteComTokenAntigo() {
        var r = criar("21212121244", "r9@aluno.edu.br");
        UUID id = r.solicitacao().id();
        vencerToken24h(id);
        assertThrows(RegraNegocioException.class, () -> service.verificarEmail(r.codigo()));
        String hash = hashNoBanco(id);
        Instant vencimentoOriginal = vencimentoCodigoNoBanco(id);
        int antes = contarOutbox("r9@aluno.edu.br");
        doThrow(new IllegalStateException("falha simulada na outbox"))
                .when(outbox).save(any(EmailOutbox.class));

        assertThrows(IllegalStateException.class, () -> service.reemitirVerificacao(r.codigo(), "corr"));

        assertEquals("PENDENTE_VERIFICACAO_EMAIL", statusNoBanco(id));
        assertEquals(hash, hashNoBanco(id));
        assertEquals(vencimentoOriginal, vencimentoCodigoNoBanco(id));
        assertEquals(0, reemissoesNoBanco(id));
        assertEquals(antes, contarOutbox("r9@aluno.edu.br"));

        // Recuperável: sem a falha, a mesma reemissão passa.
        reset(outbox);
        service.reemitirVerificacao(r.codigo(), "corr-ok");
        assertEquals("PENDENTE_VERIFICACAO_EMAIL", statusNoBanco(id));
    }

    @Test
    void falhaAoEnfileirarNaSolicitacao_naoCriaSolicitacaoSemComunicacao() {
        doThrow(new IllegalStateException("falha simulada na outbox"))
                .when(outbox).save(any(EmailOutbox.class));

        assertThrows(IllegalStateException.class, () -> criar("23232323200", "r10@aluno.edu.br"));

        assertEquals(0, contarSolicitacoes("23232323200"));
        assertEquals(0, jdbc.queryForObject("select count(*) from email_outbox", Integer.class));
    }

    // ---------- 5. índices / constraints (Flyway real) ----------

    @Test
    void indicesParciaisDoFlywayLiberamExpiradasEBarramAbertasDuplicadas() {
        assertEquals(2, jdbc.queryForObject("""
                select count(*) from pg_indexes where tablename = 'solicitacoes_cadastro'
                and indexname in ('uk_solicitacao_cadastro_cpf_aberta', 'uk_solicitacao_cadastro_email_aberta')
                """, Integer.class));
        String insert = """
                insert into solicitacoes_cadastro (id, nome, cpf, telefone, endereco, email, senha_hash, status,
                    expira_em, criado_em) values (?, 'N', '24242424242', '82999998888', 'E', 'idx@aluno.edu.br', 'h', ?,
                    now() + interval '30 days', now())
                """;
        jdbc.update(insert, UUID.randomUUID(), "EXPIRADA");
        jdbc.update(insert, UUID.randomUUID(), "EXPIRADA");
        jdbc.update(insert, UUID.randomUUID(), "PENDENTE_VERIFICACAO_EMAIL");
        assertThrows(org.springframework.dao.DuplicateKeyException.class,
                () -> jdbc.update(insert, UUID.randomUUID(), "AGUARDANDO_APROVACAO"));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> jdbc.update("update solicitacoes_cadastro set reemissoes_verificacao = 4 where cpf = '24242424242'"));
    }

    // ---------- 6. segurança do endpoint ----------

    @Test
    void endpointDeReemissaoEPublico_masAprovacaoContinuaExigindoAdmin() throws Exception {
        mvc.perform(post(BASE + "/reemitir-verificacao").contentType(MediaType.APPLICATION_JSON)
                        .content(json("qualquer")))
                .andExpect(status().isNotFound()); // sem credenciais não é 401/403
        mvc.perform(post(BASE + "/{id}/aprovar", UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"motivo\":\"x\"}"))
                .andExpect(status().isUnauthorized());
    }
}
