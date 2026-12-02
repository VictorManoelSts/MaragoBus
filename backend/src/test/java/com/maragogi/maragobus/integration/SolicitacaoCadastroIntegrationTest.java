package com.maragogi.maragobus.integration;

import com.jayway.jsonpath.JsonPath;
import com.maragogi.maragobus.dto.cadastro.SolicitacaoCadastroRequest;
import com.maragogi.maragobus.dto.cadastro.SolicitacaoCadastroResponse;
import com.maragogi.maragobus.entity.EventoAuditoriaAdministrativa;
import com.maragogi.maragobus.entity.PerfilAluno;
import com.maragogi.maragobus.entity.EmailOutbox;
import com.maragogi.maragobus.entity.SolicitacaoCadastro;
import com.maragogi.maragobus.entity.Usuario;
import com.maragogi.maragobus.enums.StatusSolicitacaoCadastro;
import com.maragogi.maragobus.enums.TipoAcaoAuditoriaAdministrativa;
import com.maragogi.maragobus.enums.TipoUsuario;
import com.maragogi.maragobus.exception.CpfInvalidoException;
import com.maragogi.maragobus.exception.RegraNegocioException;
import com.maragogi.maragobus.repository.EmailOutboxRepository;
import com.maragogi.maragobus.repository.EventoAuditoriaAdministrativaRepository;
import com.maragogi.maragobus.repository.PerfilAlunoRepository;
import com.maragogi.maragobus.repository.SolicitacaoCadastroRepository;
import com.maragogi.maragobus.repository.UsuarioRepository;
import com.maragogi.maragobus.service.EmailOutboxService;
import com.maragogi.maragobus.service.EmailOutboxWorker;
import com.maragogi.maragobus.service.ProtecaoEmailAcaoConta;
import com.maragogi.maragobus.service.SolicitacaoCadastroService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import jakarta.mail.MessagingException;
import javax.sql.DataSource;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mockStatic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"spring.flyway.enabled=true", "spring.jpa.hibernate.ddl-auto=validate",
        "maragobus.acoes-conta.chave-base64=AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8="})
@Import(PostgresTestConfiguration.class)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ExtendWith(OutputCaptureExtension.class)
class SolicitacaoCadastroIntegrationTest {

    private static final String TEMPLATE = "VERIFICACAO_EMAIL_CADASTRO";
    private static final String ROTA = "/api/solicitacoes-cadastro";
    private static final String EMAIL = "maria@aluno.edu.br";

    @Autowired MockMvc mvc;
    @Autowired DataSource dataSource;
    @Autowired ProtecaoEmailAcaoConta protecao;
    @Autowired SolicitacaoCadastroService solicitacaoService;
    @Autowired EmailOutboxService emailOutboxService;
    @Autowired SolicitacaoCadastroRepository solicitacaoRepository;
    @MockitoSpyBean EmailOutboxRepository emailOutboxRepository;
    @Autowired UsuarioRepository usuarioRepository;
    @MockitoSpyBean EventoAuditoriaAdministrativaRepository auditoriaRepository;
    @MockitoSpyBean PerfilAlunoRepository perfilAlunoRepository;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired JdbcTemplate jdbc;

    private TransactionTemplate transacao;
    private CatalogoCadastroFixture catalogo;

    @BeforeEach
    void preparar() {
        transacao = new TransactionTemplate(transactionManager);
        transacao.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        limpar();
        catalogo = CatalogoCadastroFixture.criar(jdbc);
    }

    @AfterEach
    void limparApos() {
        limpar();
    }

    private void limpar() {
        jdbc.execute("TRUNCATE TABLE eventos_auditoria_administrativa, email_outbox, solicitacoes_cadastro, usuarios CASCADE");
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
                "SenhaForte@2026",
                catalogo.ofertaId(), 2, catalogo.pontoId()
        );
    }

    @Test
    void entregaCodigoEConfirmaPelaApiSemExporToken(CapturedOutput logs) throws Exception {
        String resposta = solicitarViaHttp("12345678909", "MARIA@ALUNO.EDU.BR", " corr-http ");
        var dados = jdbc.queryForMap("""
                SELECT curso_ofertado_id, semestre_atual, ponto_embarque_padrao_id
                  FROM solicitacoes_cadastro WHERE email = ?
                """, EMAIL);
        assertEquals(catalogo.ofertaId(), dados.get("curso_ofertado_id"));
        assertEquals(2, dados.get("semestre_atual"));
        assertEquals(catalogo.pontoId(), dados.get("ponto_embarque_padrao_id"));

        var mensagem = mensagemPara(EMAIL);
        assertEquals("corr-http", mensagem.getCorrelationId());
        assertTrue(mensagem.getPayloadSeguro().startsWith("v1."));

        var corpos = new ArrayList<String>();
        worker((id, destino, assunto, corpo) -> {
            assertEquals(EMAIL, destino);
            assertEquals("MaragoBus - Confirme seu e-mail", assunto);
            corpos.add(corpo);
        }).processarLote();

        assertEquals(1, corpos.size());
        String corpo = corpos.getFirst();
        var codigo = Pattern.compile("Código de confirmação: ([A-Za-z0-9_-]{43})").matcher(corpo);
        assertTrue(codigo.find());
        String token = codigo.group(1);
        assertTrue(corpo.contains("tela de verificação"));
        assertFalse(corpo.contains("/verificar-email"));
        assertFalse(resposta.contains(token));
        assertFalse(mensagem.getPayloadSeguro().contains(token));
        assertEquals(1, jdbc.queryForObject("""
                SELECT count(*) FROM solicitacoes_cadastro
                WHERE token_verificacao_hash = encode(sha256(convert_to(?, 'UTF8')), 'hex')
                """, Integer.class, token));
        assertFinalizada(mensagem.getId(), "ENVIADO", null);
        mvc.perform(post(ROTA + "/verificar-email").param("token", "codigo-incorreto"))
                .andExpect(status().isNotFound());
        mvc.perform(post(ROTA + "/verificar-email").param("token", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AGUARDANDO_APROVACAO"))
                .andExpect(jsonPath("$.cursoOfertadoId").value(catalogo.ofertaId().toString()))
                .andExpect(jsonPath("$.semestreAtual").value(2))
                .andExpect(jsonPath("$.pontoEmbarquePadraoId").value(catalogo.pontoId().toString()))
                .andExpect(result -> assertFalse(result.getResponse().getContentAsString().contains(token)));
        mvc.perform(post(ROTA + "/verificar-email").param("token", token))
                .andExpect(status().isNotFound())
                .andExpect(result -> assertFalse(result.getResponse().getContentAsString().contains(token)));
        assertFalse(logs.getAll().contains(token));
    }

    @Test
    void descartaMensagensExpiradasRejeitadasAdulteradasLegadasEComCodigoDeOutroDestinatario() throws Exception {
        String[] emails = {"expirado@example.test", "rejeitado@example.test", "adulterado@example.test",
                "legado@example.test", "trocado@example.test", "outro@example.test",
                "solicitacao-expirada@example.test", "verificado@example.test"};
        String[] cpfs = {"31415926085", "31415926166", "31415926247", "31415926328",
                "31415926409", "31415926590", "31415926670", "31415926751"};
        for (int i = 0; i < emails.length; i++) {
            solicitarViaHttp(cpfs[i], emails[i], "");
        }
        var expirada = mensagemPara(emails[0]);
        var rejeitada = mensagemPara(emails[1]);
        var adulterada = mensagemPara(emails[2]);
        var legada = mensagemPara(emails[3]);
        var trocada = mensagemPara(emails[4]);
        var outra = mensagemPara(emails[5]);
        var solicitacaoExpirada = mensagemPara(emails[6]);
        var consumida = mensagemPara(emails[7]);
        String tokenExpirado = abrirCodigo(emails[0]);
        String tokenOutra = abrirCodigo(emails[5]);
        jdbc.update("UPDATE solicitacoes_cadastro SET token_expira_em = now() - interval '1 minute' WHERE email = ?",
                emails[0]);
        jdbc.update("UPDATE solicitacoes_cadastro SET expira_em = now() - interval '1 minute' WHERE email = ?",
                emails[6]);
        UUID idRejeitada = jdbc.queryForObject("SELECT id FROM solicitacoes_cadastro WHERE email = ?",
                UUID.class, emails[1]);
        solicitacaoService.rejeitar(idRejeitada, cadastrarAdmin(), "Cadastro indeferido", null);
        jdbc.update("UPDATE email_outbox SET correlation_id = 'alterada' WHERE id = ?", adulterada.getId());
        jdbc.update("UPDATE email_outbox SET payload_seguro = 'solicitacaoId=legado;expiraEmHoras=24' WHERE id = ?",
                legada.getId());
        // Envelope autêntico para o destinatário trocado, mas com o código da outra solicitação.
        String envelopeTrocado = ReflectionTestUtils.invokeMethod(protecao,
                "proteger", tokenOutra, TEMPLATE, emails[4], trocada.getCorrelationId());
        jdbc.update("UPDATE email_outbox SET payload_seguro = ? WHERE id = ?", envelopeTrocado, trocada.getId());

        mvc.perform(post(ROTA + "/verificar-email").param("token", tokenExpirado))
                .andExpect(status().isConflict());
        mvc.perform(post(ROTA + "/verificar-email").param("token", abrirCodigo(emails[7])))
                .andExpect(status().isOk());
        var destinos = new ArrayList<String>();
        worker((id, destino, assunto, corpo) -> destinos.add(destino)).processarLote();
        assertEquals(2, destinos.size());
        assertTrue(destinos.containsAll(List.of(emails[1], emails[5])));
        mvc.perform(post(ROTA + "/verificar-email").param("token", tokenOutra))
                .andExpect(status().isOk()).andExpect(jsonPath("$.email").value(emails[5]));

        assertFinalizada(expirada.getId(), "FALHA_DEFINITIVA", "TOKEN_INVALIDO");
        assertFinalizada(rejeitada.getId(), "FALHA_DEFINITIVA", "TOKEN_INVALIDO");
        assertFinalizada(adulterada.getId(), "FALHA_DEFINITIVA", "ENVELOPE_INVALIDO");
        assertFinalizada(legada.getId(), "FALHA_DEFINITIVA", "ENVELOPE_INVALIDO");
        assertFinalizada(trocada.getId(), "FALHA_DEFINITIVA", "TOKEN_INVALIDO");
        assertFinalizada(outra.getId(), "ENVIADO", null);
        assertFinalizada(solicitacaoExpirada.getId(), "FALHA_DEFINITIVA", "TOKEN_INVALIDO");
        assertFinalizada(consumida.getId(), "FALHA_DEFINITIVA", "TOKEN_INVALIDO");
        assertEquals("PENDENTE_VERIFICACAO_EMAIL", jdbc.queryForObject(
                "SELECT status FROM solicitacoes_cadastro WHERE email = ?", String.class, emails[4]));
        assertFinalizada(jdbc.queryForObject(
                "SELECT id FROM email_outbox WHERE tipo_template = 'CADASTRO_REJEITADO'", UUID.class),
                "ENVIADO", null);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void enviaDecisaoSemExporDadosDaSolicitacao(boolean aprovada) {
        var mensagem = enfileirarDecisao(aprovada);
        var corpos = new ArrayList<String>();
        worker((id, destino, assunto, corpo) -> {
            assertEquals(EMAIL, destino);
            assertEquals(mensagem.getAssunto(), assunto);
            corpos.add(corpo);
        }).processarLote();

        assertEquals(1, corpos.size());
        String corpo = corpos.getFirst();
        assertTrue(corpo.contains(aprovada ? "foi aprovado" : "não foi aprovada"));
        for (String dado : List.of("Parecer interno", "Maria Silva", "12345678909", "SenhaForte@2026",
                "Código de confirmação", "solicitacaoId", EMAIL)) {
            assertFalse(corpo.contains(dado));
        }
        assertFinalizada(mensagem.getId(), "ENVIADO", null);
    }

    @ParameterizedTest
    @ValueSource(strings = {"destinatario", "status", "payload", "solicitacao", "administrador"})
    void descartaDecisaoInvalida(String adulteracao) {
        var mensagem = enfileirarDecisao(true);
        String motivo = "DECISAO_INVALIDA";
        switch (adulteracao) {
            case "destinatario" -> jdbc.update("UPDATE email_outbox SET destinatario = ? WHERE id = ?",
                    "outro@example.test", mensagem.getId());
            case "status" -> jdbc.update("UPDATE solicitacoes_cadastro SET status = 'REJEITADA' WHERE email = ?", EMAIL);
            case "payload" -> {
                jdbc.update("UPDATE email_outbox SET payload_seguro = ? WHERE id = ?",
                        mensagem.getPayloadSeguro().replace("APROVADA", "REJEITADA"), mensagem.getId());
                motivo = "PAYLOAD_INVALIDO";
            }
            case "solicitacao" -> jdbc.update("UPDATE email_outbox SET payload_seguro = ? WHERE id = ?",
                    "solicitacaoId=" + UUID.randomUUID() + ";status=APROVADA", mensagem.getId());
            case "administrador" ->
                    jdbc.update("UPDATE solicitacoes_cadastro SET decidido_por_admin_id = NULL WHERE email = ?", EMAIL);
            default -> throw new AssertionError(adulteracao);
        }

        worker((id, destino, assunto, corpo) -> fail("Decisão inválida chegou ao SMTP")).processarLote();

        assertFinalizada(mensagem.getId(), "FALHA_DEFINITIVA", motivo);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void retentaDecisaoComMesmoMessageIdAteSucessoOuLimite(boolean sucessoNaUltimaTentativa) {
        var mensagem = enfileirarDecisao(sucessoNaUltimaTentativa);
        var ids = new ArrayList<String>();
        var worker = worker((id, destino, assunto, corpo) -> {
            ids.add(id);
            if (!sucessoNaUltimaTentativa || ids.size() < 3) {
                throw new MessagingException("Falha SMTP simulada");
            }
        });
        for (int tentativa = 1; tentativa < 3; tentativa++) {
            worker.processarLote();
            assertEquals(1, jdbc.queryForObject("""
                    SELECT count(*) FROM email_outbox WHERE id = ? AND tentativas = ? AND status = 'PENDENTE'
                      AND motivo_falha = 'SMTP' AND processar_apos > clock_timestamp()
                      AND destinatario = ? AND payload_seguro = ?
                    """, Integer.class, mensagem.getId(), tentativa, EMAIL, mensagem.getPayloadSeguro()));
            worker.processarLote();
            assertEquals(tentativa, ids.size());
            jdbc.update("UPDATE email_outbox SET processar_apos = now() WHERE id = ?", mensagem.getId());
        }
        worker.processarLote();
        assertEquals(List.of(ids.getFirst(), ids.getFirst(), ids.getFirst()), ids);
        assertFinalizada(mensagem.getId(), sucessoNaUltimaTentativa ? "ENVIADO" : "FALHA_DEFINITIVA",
                sucessoNaUltimaTentativa ? null : "LIMITE_TENTATIVAS");
    }

    private EmailOutbox enfileirarDecisao(boolean aprovada) {
        UUID admin = cadastrarAdmin();
        var solicitacao = solicitacaoService.solicitarCadastro(requestPadrao("12345678909", EMAIL), null);
        if (aprovada) {
            solicitacaoService.verificarEmail(abrirCodigo(EMAIL));
            solicitacaoService.aprovar(solicitacao.id(), admin, "Parecer interno", null);
        } else {
            solicitacaoService.rejeitar(solicitacao.id(), admin, "Parecer interno", null);
        }
        String template = aprovada ? "CADASTRO_APROVADO" : "CADASTRO_REJEITADO";
        return emailOutboxRepository.findByDestinatarioIgnoreCaseOrderByCriadoEmAsc(EMAIL).stream()
                .filter(mensagem -> template.equals(mensagem.getTipoTemplate())).findFirst().orElseThrow();
    }

    @Test
    void retentaVerificacaoAposFalhaSmtpComMesmoMessageId(CapturedOutput logs) throws Exception {
        solicitarViaHttp("12345678909", EMAIL, "");
        var mensagem = mensagemPara(EMAIL);
        String token = abrirCodigo(EMAIL);
        var ids = new ArrayList<String>();
        worker((id, destino, assunto, corpo) -> {
            ids.add(id);
            throw new MessagingException("Falha simulada com dado sensível " + token);
        }).processarLote();

        assertEquals("PENDENTE", jdbc.queryForObject(
                "SELECT status FROM email_outbox WHERE id = ?", String.class, mensagem.getId()));
        assertEquals(1, jdbc.queryForObject("""
                SELECT count(*) FROM email_outbox WHERE id = ? AND tentativas = 1 AND motivo_falha = 'SMTP'
                  AND processar_apos > clock_timestamp() AND payload_seguro = ?
                """, Integer.class, mensagem.getId(), mensagem.getPayloadSeguro()));
        jdbc.update("UPDATE email_outbox SET processar_apos = now() - interval '1 second' WHERE id = ?",
                mensagem.getId());
        worker((id, destino, assunto, corpo) -> {
            ids.add(id);
            assertTrue(corpo.contains(token));
        }).processarLote();

        assertEquals(2, ids.size());
        assertEquals(ids.getFirst(), ids.getLast());
        assertFinalizada(mensagem.getId(), "ENVIADO", null);
        assertFalse(logs.getAll().contains(token));
    }

    @ParameterizedTest
    @ValueSource(strings = {"123.456.789-08", "111.111.111-11"})
    void rejeitaCpfInvalidoNaApiENoService(String cpf) throws Exception {
        mvc.perform(post(ROTA).contentType(MediaType.APPLICATION_JSON).content(jsonCadastro(cpf, EMAIL)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("CPF_INVALIDO"));

        assertThrows(CpfInvalidoException.class, () -> solicitacaoService.solicitarCadastro(requestPadrao(cpf, EMAIL), null));
        assertNenhumaPersistenciaDeCadastro();
    }

    @ParameterizedTest
    @ValueSource(ints = {7, 19})
    void rejeitaSenhaUnicodeForaDosLimitesNaApiENoService(int pontosDeCodigo) throws Exception {
        String senha = "\uD83D\uDE00".repeat(pontosDeCodigo);
        String cpf = "12345678909";
        mvc.perform(post(ROTA).contentType(MediaType.APPLICATION_JSON)
                        .content(jsonCadastro(cpf, EMAIL).replace("SenhaForte@2026", senha)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("VALIDACAO_INVALIDA"));

        var request = new SolicitacaoCadastroRequest("Maria Silva", cpf, "82999998888", "Centro", EMAIL, senha,
                catalogo.ofertaId(), 2, catalogo.pontoId());
        SolicitacaoCadastroService serviceSemProxy = AopTestUtils.getUltimateTargetObject(solicitacaoService);
        assertThrows(RegraNegocioException.class, () -> serviceSemProxy.solicitarCadastro(request, null));
        assertNenhumaPersistenciaDeCadastro();
    }

    @ParameterizedTest
    @ValueSource(ints = {8, 18})
    void aceitaCpfFormatadoESenhaUnicodeValida(int pontosDeCodigo) throws Exception {
        String senha = "\uD83D\uDE00".repeat(pontosDeCodigo);
        mvc.perform(post(ROTA).contentType(MediaType.APPLICATION_JSON)
                        .content(jsonCadastro("123.456.789-09", EMAIL).replace("SenhaForte@2026", senha)))
                .andExpect(status().isCreated());

        var solicitacoes = solicitacaoRepository.findAll();
        assertEquals(1, solicitacoes.size());
        assertEquals("12345678909", solicitacoes.getFirst().getCpf());
        assertTrue(new BCryptPasswordEncoder().matches(senha, solicitacoes.getFirst().getSenhaHash()));
        assertEquals(1, emailOutboxRepository.count());
    }

    private void assertNenhumaPersistenciaDeCadastro() {
        assertEquals(0, solicitacaoRepository.count());
        assertEquals(0, usuarioRepository.count());
        assertEquals(0, emailOutboxRepository.count());
    }

    @Test
    void rejeitaDadosAcademicosInvalidosSemPersistirSolicitacaoOuMensagem() throws Exception {
        String json = jsonCadastro("12345678909", EMAIL);
        for (String campo : List.of("cursoOfertadoId", "semestreAtual", "pontoEmbarquePadraoId")) {
            solicitarInvalida(json.replaceAll(",\\s*\"" + campo + "\":(?:\"[^\"]+\"|2)", ""), 400);
        }
        for (String semestre : List.of("0", "-1", "1.5", "\"2\"")) {
            solicitarInvalida(json.replace("\"semestreAtual\":2", "\"semestreAtual\":" + semestre), 400);
        }
        solicitarInvalida(json.replace(catalogo.ofertaId().toString(), "uuid-invalido"), 400);
        solicitarInvalida(json.replace(catalogo.pontoId().toString(), "uuid-invalido"), 400);
        solicitarInvalida(json.replace(catalogo.ofertaId().toString(), UUID.randomUUID().toString()), 404);
        solicitarInvalida(json.replace(catalogo.pontoId().toString(), UUID.randomUUID().toString()), 404);

        for (var caso : List.of(
                Map.entry("cursos_ofertados", catalogo.ofertaId()),
                Map.entry("cursos", catalogo.cursoId()),
                Map.entry("faculdades", catalogo.faculdadeId()),
                Map.entry("pontos_embarque", catalogo.pontoId()))) {
            jdbc.update("UPDATE " + caso.getKey() + " SET ativo = false WHERE id = ?", caso.getValue());
            solicitarInvalida(json, 409);
            jdbc.update("UPDATE " + caso.getKey() + " SET ativo = true WHERE id = ?", caso.getValue());
        }
    }

    @Test
    void falhaNaValidacaoAcademicaDesfazExpiracaoFeitaNaMesmaTransacao() throws Exception {
        var solicitacao = solicitacaoService.solicitarCadastro(requestPadrao("12345678909", EMAIL), null);
        jdbc.update("UPDATE solicitacoes_cadastro SET expira_em = now() - interval '1 hour' WHERE id = ?",
                solicitacao.id());
        jdbc.update("UPDATE pontos_embarque SET ativo = false WHERE id = ?", catalogo.pontoId());

        mvc.perform(post(ROTA).contentType(MediaType.APPLICATION_JSON).content(jsonCadastro("12345678909", EMAIL)))
                .andExpect(status().isConflict());

        assertEquals(StatusSolicitacaoCadastro.PENDENTE_VERIFICACAO_EMAIL,
                solicitacaoRepository.findById(solicitacao.id()).orElseThrow().getStatus());
        assertEquals(1, solicitacaoRepository.count());
        assertEquals(1, emailOutboxRepository.count());
    }

    private void solicitarInvalida(String json, int statusEsperado) throws Exception {
        mvc.perform(post(ROTA).contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().is(statusEsperado));
        assertEquals(0, solicitacaoRepository.count());
        assertEquals(0, emailOutboxRepository.count());
    }

    private String jsonCadastro(String cpf, String email) {
        return """
                {"nome":"Maria Silva","cpf":"%s","telefone":"82999998888","endereco":"Centro",
                 "email":"%s","senha":"SenhaForte@2026",
                 "cursoOfertadoId":"%s","semestreAtual":2,"pontoEmbarquePadraoId":"%s"}
                """.formatted(cpf, email, catalogo.ofertaId(), catalogo.pontoId());
    }

    private String solicitarViaHttp(String cpf, String email, String correlacao) throws Exception {
        return mvc.perform(post(ROTA).header("X-Correlation-Id", correlacao)
                        .contentType(MediaType.APPLICATION_JSON).content(jsonCadastro(cpf, email)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDENTE_VERIFICACAO_EMAIL"))
                .andExpect(jsonPath("$.cursoOfertadoId").value(catalogo.ofertaId().toString()))
                .andExpect(jsonPath("$.semestreAtual").value(2))
                .andExpect(jsonPath("$.pontoEmbarquePadraoId").value(catalogo.pontoId().toString()))
                .andExpect(jsonPath("$.senha").doesNotExist())
                .andExpect(jsonPath("$.senhaHash").doesNotExist())
                .andExpect(jsonPath("$.tokenVerificacaoHash").doesNotExist())
                .andExpect(jsonPath("$.tokenVerificacaoBruto").doesNotExist())
                .andReturn().getResponse().getContentAsString();
    }

    private EmailOutbox mensagemPara(String email) {
        return emailOutboxRepository.findByDestinatarioIgnoreCaseOrderByCriadoEmAsc(email).stream()
                .filter(mensagem -> TEMPLATE.equals(mensagem.getTipoTemplate())).findFirst().orElseThrow();
    }

    private String abrirCodigo(String email) {
        var mensagem = mensagemPara(email);
        return protecao.abrir(mensagem.getPayloadSeguro(), TEMPLATE, mensagem.getDestinatario(),
                mensagem.getCorrelationId());
    }

    private EmailOutboxWorker worker(EmailOutboxWorker.Envio envio) {
        return new EmailOutboxWorker(dataSource, protecao, Clock.systemUTC(), envio, 10, 3,
                Duration.ofSeconds(30), Duration.ofMinutes(5), Duration.ofMinutes(2));
    }

    private void assertFinalizada(UUID id, String status, String motivo) {
        assertEquals(status, jdbc.queryForObject("SELECT status FROM email_outbox WHERE id = ?", String.class, id));
        assertEquals(motivo, jdbc.queryForObject(
                "SELECT motivo_falha FROM email_outbox WHERE id = ?", String.class, id));
        assertEquals(1, jdbc.queryForObject("""
                SELECT count(*) FROM email_outbox WHERE id = ? AND payload_seguro IS NULL
                  AND destinatario IS NULL AND processar_apos IS NULL AND finalizado_em IS NOT NULL
                """, Integer.class, id));
    }

    @Test
    void consultaFilaPadraoEUsaIdsParaAprovarERejeitar() throws Exception {
        String token = tokenDaFila(TipoUsuario.ADMIN, false);
        var primeira = criarSolicitacaoVerificada();
        var segunda = solicitarEVerificar("11122233396", "segunda@example.test");
        var naoVerificada = solicitacaoService.solicitarCadastro(
                requestPadrao("55566677720", "pendente@example.test"), null);

        String fila = mvc.perform(get(ROTA).header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.page.size").value(10))
                .andExpect(jsonPath("$.content[0].id").value(primeira.id().toString()))
                .andExpect(jsonPath("$.content[0].status").value("AGUARDANDO_APROVACAO"))
                .andExpect(jsonPath("$.content[1].id").value(segunda.id().toString()))
                .andReturn().getResponse().getContentAsString();
        String aprovarId = JsonPath.read(fila, "$.content[0].id");
        String rejeitarId = JsonPath.read(fila, "$.content[1].id");

        UUID usuarioId = UUID.fromString("deadbeef-abcd-4abc-8abc-a12345678901");
        try (var uuids = mockStatic(UUID.class, CALLS_REAL_METHODS)) {
            uuids.when(UUID::randomUUID).thenReturn(usuarioId);
            mvc.perform(post(ROTA + "/{id}/aprovar", aprovarId).header("Authorization", token)
                            .contentType(MediaType.APPLICATION_JSON).content("""
                                    {"motivo":"Dados conferidos"}
                                    """))
                    .andExpect(result -> assertEquals(200, result.getResponse().getStatus(),
                            () -> String.valueOf(result.getResolvedException())))
                    .andExpect(jsonPath("$.usuarioCriadoId").value(usuarioId.toString()));
        }
        mvc.perform(post(ROTA + "/{id}/rejeitar", rejeitarId).header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"motivo":"Documentacao divergente"}
                                """))
                .andExpect(status().isOk());

        mvc.perform(get(ROTA).header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty())
                .andExpect(jsonPath("$.page.totalElements").value(0));
        for (var caso : Map.of("APROVADA", aprovarId, "REJEITADA", rejeitarId,
                "PENDENTE_VERIFICACAO_EMAIL", naoVerificada.id().toString()).entrySet()) {
            mvc.perform(get(ROTA).header("Authorization", token).param("status", caso.getKey()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.page.totalElements").value(1))
                    .andExpect(jsonPath("$.content[0].id").value(caso.getValue()))
                    .andExpect(jsonPath("$.content[0].status").value(caso.getKey()));
        }
    }

    @Test
    void paginaFilaComOrdemEstavelPorDataEId() throws Exception {
        String token = tokenDaFila(TipoUsuario.ADMIN, false);
        var primeira = criarSolicitacaoVerificada();
        var segunda = solicitarEVerificar("11122233396", "segunda@example.test");
        var terceira = solicitarEVerificar("55566677720", "terceira@example.test");

        jdbc.update("UPDATE solicitacoes_cadastro SET criado_em = ? WHERE id IN (?, ?)",
                Timestamp.from(Instant.parse("2025-01-01T00:00:00Z")), segunda.id(), terceira.id());
        jdbc.update("UPDATE solicitacoes_cadastro SET criado_em = ? WHERE id = ?",
                Timestamp.from(Instant.parse("2025-01-02T00:00:00Z")), primeira.id());
        var ordem = new ArrayList<>(List.of(segunda.id().toString(), terceira.id().toString()));
        ordem.sort(String::compareTo);
        ordem.add(primeira.id().toString());

        for (int pagina = 0; pagina < ordem.size(); pagina++) {
            mvc.perform(get(ROTA).header("Authorization", token)
                            .param("page", String.valueOf(pagina)).param("size", "1"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content.length()").value(1))
                    .andExpect(jsonPath("$.content[0].id").value(ordem.get(pagina)))
                    .andExpect(jsonPath("$.page.number").value(pagina))
                    .andExpect(jsonPath("$.page.size").value(1))
                    .andExpect(jsonPath("$.page.totalElements").value(3))
                    .andExpect(jsonPath("$.page.totalPages").value(3));
        }

        mvc.perform(get(ROTA).header("Authorization", token).param("page", "3").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty())
                .andExpect(jsonPath("$.page.totalElements").value(3));
    }

    @Test
    void filaRetornaSomenteCamposAdministrativosMesmoParaSolicitacaoComTokenAtivo() throws Exception {
        String token = tokenDaFila(TipoUsuario.ADMIN, false);
        var solicitacao = solicitacaoService.solicitarCadastro(requestPadrao("12345678909", EMAIL), null);
        String resposta = mvc.perform(get(ROTA).header("Authorization", token)
                        .param("status", "PENDENTE_VERIFICACAO_EMAIL"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(solicitacao.id().toString()))
                .andExpect(jsonPath("$.content[0].nome").value("Maria Silva"))
                .andExpect(jsonPath("$.content[0].cpf").value("12345678909"))
                .andExpect(jsonPath("$.content[0].email").value(EMAIL))
                .andExpect(jsonPath("$.content[0].criadoEm").isNotEmpty())
                .andExpect(jsonPath("$.content[0].cursoOfertadoId").value(catalogo.ofertaId().toString()))
                .andExpect(jsonPath("$.content[0].semestreAtual").value(2))
                .andExpect(jsonPath("$.content[0].pontoEmbarquePadraoId").value(catalogo.pontoId().toString()))
                .andReturn().getResponse().getContentAsString();
        Map<String, Object> item = JsonPath.read(resposta, "$.content[0]");
        assertEquals(Set.of("id", "nome", "cpf", "email", "criadoEm", "status",
                "cursoOfertadoId", "semestreAtual", "pontoEmbarquePadraoId"), item.keySet());
        var persistida = solicitacaoRepository.findById(solicitacao.id()).orElseThrow();
        assertFalse(resposta.contains(persistida.getSenhaHash()));
        assertFalse(resposta.contains(persistida.getTokenVerificacaoHash()));
        assertFalse(resposta.contains(abrirCodigo(EMAIL)));
        assertFalse(resposta.contains(mensagemPara(EMAIL).getPayloadSeguro()));
    }

    @Test
    void filaExigeAdminAutenticadoSemTrocaObrigatoriaDeSenha() throws Exception {
        mvc.perform(get(ROTA)).andExpect(status().isUnauthorized());
        mvc.perform(get(ROTA).header("Authorization", tokenDaFila(TipoUsuario.ALUNO, false)))
                .andExpect(status().isForbidden());
        mvc.perform(get(ROTA).header("Authorization", tokenDaFila(TipoUsuario.MOTORISTA, false)))
                .andExpect(status().isForbidden());
        mvc.perform(get(ROTA).header("Authorization", tokenDaFila(TipoUsuario.ADMIN, true)))
                .andExpect(status().isForbidden());
    }

    @Test
    void filaRejeitaFiltrosEPaginacaoInvalidos() throws Exception {
        String token = tokenDaFila(TipoUsuario.ADMIN, false);
        mvc.perform(get(ROTA).header("Authorization", token).param("status", "INEXISTENTE"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("PARAMETRO_INVALIDO"));
        mvc.perform(get(ROTA).header("Authorization", token).param("page", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("PARAMETRO_INVALIDO"));
        mvc.perform(get(ROTA).header("Authorization", token).param("page", "2147483647").param("size", "50"))
                .andExpect(status().isBadRequest());
        for (var caso : List.of(Map.entry("page", "-1"), Map.entry("size", "0"), Map.entry("size", "51"))) {
            mvc.perform(get(ROTA).header("Authorization", token).param(caso.getKey(), caso.getValue()))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.codigo").value("VALIDACAO_INVALIDA"));
        }
    }

    private String tokenDaFila(TipoUsuario tipo, boolean trocaObrigatoria) throws Exception {
        String cpf = switch (tipo) {
            case ADMIN -> "39053344705";
            case ALUNO -> "52998224725";
            case MOTORISTA -> "11144477735";
        };
        usuarioRepository.saveAndFlush(Usuario.builder()
                .nome("Usuario de teste").cpf(cpf).telefone("82911111111").endereco("Centro")
                .email(cpf + "@example.test").senha(new BCryptPasswordEncoder().encode("SenhaForte@2026"))
                .tipoUsuario(tipo).alteracaoSenhaObrigatoria(trocaObrigatoria).build());

        String resposta = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"cpf":"%s","senha":"SenhaForte@2026"}
                                """.formatted(cpf)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return "Bearer " + JsonPath.<String>read(resposta, "$.accessToken");
    }

    private SolicitacaoCadastroResponse solicitarEVerificar(String cpf, String email) {
        var solicitacao = solicitacaoService.solicitarCadastro(requestPadrao(cpf, email), null);
        return solicitacaoService.verificarEmail(abrirCodigo(solicitacao.email()));
    }

    @Test
    void criaContaEPerfilAutenticaveisSomenteAposVerificacaoEAprovacao() throws Exception {
        UUID adminId = cadastrarAdmin();
        var resultado = solicitacaoService.solicitarCadastro(
                requestPadrao("12345678909", "maria@aluno.edu.br"), "corr-fluxo-1");

        assertEquals(StatusSolicitacaoCadastro.PENDENTE_VERIFICACAO_EMAIL, resultado.status());
        assertEquals(1, usuarioRepository.count());

        // Não pode aprovar antes da verificação de e-mail
        assertThrows(RegraNegocioException.class, () ->
                solicitacaoService.aprovar(resultado.id(), adminId, "Tentativa precoce", "corr-1"));
        assertPendenteSemDecisao(resultado.id(), StatusSolicitacaoCadastro.PENDENTE_VERIFICACAO_EMAIL);
        assertEquals(1, usuarioRepository.count());

        // Verifica e-mail com token válido -> ainda não cria conta autenticável
        var verificada = solicitacaoService.verificarEmail(abrirCodigo(resultado.email()));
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
        assertEquals(verificada.emailVerificadoEm(), usuario.getEmailVerificadoEm());
        assertEquals(solicitacaoRepository.findById(aprovada.id()).orElseThrow().getSenhaHash(), usuario.getSenha());
        assertEquals(1, perfilAlunoRepository.count());
        assertEquals(adminId, solicitacaoRepository.findById(aprovada.id()).orElseThrow().getDecididoPorAdminId());

        String respostaLogin = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"cpf":"12345678909","senha":"SenhaForte@2026"}
                                """))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String token = JsonPath.read(respostaLogin, "$.accessToken");
        mvc.perform(get("/api/alunos/me/perfil").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(usuario.getId().toString()))
                .andExpect(jsonPath("$.perfilAluno.cursoOfertadoId").value(catalogo.ofertaId().toString()))
                .andExpect(jsonPath("$.perfilAluno.semestreAtual").value(2))
                .andExpect(jsonPath("$.perfilAluno.pontoEmbarquePadraoId").value(catalogo.pontoId().toString()));

        assertThrows(RegraNegocioException.class, () ->
                solicitacaoService.aprovar(aprovada.id(), adminId, "Aprovacao repetida", null));
        assertEquals(2, usuarioRepository.count());
        assertEquals(1, perfilAlunoRepository.count());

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
    void impedeAprovacaoSeADataDeVerificacaoEstiverAusente() {
        UUID admin = cadastrarAdmin();
        var solicitacao = criarSolicitacaoVerificada();
        jdbc.update("UPDATE solicitacoes_cadastro SET email_verificado_em = NULL WHERE id = ?", solicitacao.id());

        assertThrows(RegraNegocioException.class, () -> aprovar(solicitacao, admin));
        assertPendenteSemDecisao(solicitacao.id(), StatusSolicitacaoCadastro.AGUARDANDO_APROVACAO);
        assertEquals(1, usuarioRepository.count());
    }

    @ParameterizedTest
    @ValueSource(strings = {"curso_ofertado_id", "semestre_atual", "ponto_embarque_padrao_id"})
    void impedeAprovacaoLegadaComDadoAcademicoAusente(String coluna) {
        UUID admin = cadastrarAdmin();
        var solicitacao = criarSolicitacaoVerificada();
        jdbc.update("UPDATE solicitacoes_cadastro SET " + coluna + " = NULL WHERE id = ?", solicitacao.id());

        assertThrows(RegraNegocioException.class, () -> aprovar(solicitacao, admin));
        assertPendenteSemDecisao(solicitacao.id(), StatusSolicitacaoCadastro.AGUARDANDO_APROVACAO);
        assertEquals(1, usuarioRepository.count());
    }

    @ParameterizedTest
    @ValueSource(strings = {"cursos_ofertados", "cursos", "faculdades", "pontos_embarque"})
    void revalidaCatalogoNaAprovacao(String tabela) {
        UUID admin = cadastrarAdmin();
        var solicitacao = criarSolicitacaoVerificada();
        UUID id = switch (tabela) {
            case "cursos_ofertados" -> catalogo.ofertaId();
            case "cursos" -> catalogo.cursoId();
            case "faculdades" -> catalogo.faculdadeId();
            case "pontos_embarque" -> catalogo.pontoId();
            default -> throw new IllegalArgumentException(tabela);
        };
        jdbc.update("UPDATE " + tabela + " SET ativo = false WHERE id = ?", id);

        assertThrows(RegraNegocioException.class, () -> aprovar(solicitacao, admin));
        assertPendenteSemDecisao(solicitacao.id(), StatusSolicitacaoCadastro.AGUARDANDO_APROVACAO);
        assertEquals(1, usuarioRepository.count());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void conflitoComUsuarioCriadoDepoisMantemSolicitacaoPendente(boolean mesmoCpf) {
        UUID admin = cadastrarAdmin();
        var solicitacao = criarSolicitacaoVerificada();
        usuarioRepository.saveAndFlush(Usuario.builder()
                .nome("Outro usuario").cpf(mesmoCpf ? "12345678909" : "11122233396")
                .email(mesmoCpf ? "outro@example.test" : "MARIA@ALUNO.EDU.BR")
                .telefone("82999998888").endereco("Centro").senha("hash-de-teste")
                .tipoUsuario(TipoUsuario.MOTORISTA).build());

        assertThrows(RegraNegocioException.class, () -> aprovar(solicitacao, admin));
        assertPendenteSemDecisao(solicitacao.id(), StatusSolicitacaoCadastro.AGUARDANDO_APROVACAO);
        assertEquals(2, usuarioRepository.count());
    }

    @ParameterizedTest
    @ValueSource(strings = {"perfil", "auditoria", "outbox"})
    void falhaAoGravarAprovacaoDesfazTransacaoInteira(String etapa) {
        UUID admin = cadastrarAdmin();
        var solicitacao = criarSolicitacaoVerificada();
        var falha = new IllegalStateException("Falha simulada na etapa " + etapa);
        switch (etapa) {
            case "perfil" -> doThrow(falha).when(perfilAlunoRepository).save(any(PerfilAluno.class));
            case "auditoria" -> doThrow(falha).when(auditoriaRepository).save(any(EventoAuditoriaAdministrativa.class));
            case "outbox" -> doThrow(falha).when(emailOutboxRepository).save(any(EmailOutbox.class));
            default -> throw new IllegalArgumentException(etapa);
        }

        assertSame(falha, assertThrows(IllegalStateException.class, () -> aprovar(solicitacao, admin)));
        assertPendenteSemDecisao(solicitacao.id(), StatusSolicitacaoCadastro.AGUARDANDO_APROVACAO);
        assertEquals(1, usuarioRepository.count());
    }

    @Test
    void aprovarERejeitarConcorrentementeGravamUmaUnicaDecisao() throws Exception {
        UUID admin = cadastrarAdmin();
        var solicitacao = criarSolicitacaoVerificada();
        List<Runnable> decisoes = List.of(
                () -> aprovar(solicitacao, admin),
                () -> solicitacaoService.rejeitar(solicitacao.id(), admin, "Rejeitada", null));
        var inicio = new CountDownLatch(1);
        var concorrentes = new ArrayList<Future<Boolean>>();
        try (var executor = Executors.newFixedThreadPool(2)) {
            for (Runnable decidir : decisoes) {
                concorrentes.add(executor.submit(() -> {
                    inicio.await();
                    try {
                        decidir.run();
                        return true;
                    } catch (RegraNegocioException conflito) {
                        return false;
                    }
                }));
            }
            inicio.countDown();
            assertNotEquals(concorrentes.get(0).get(10, TimeUnit.SECONDS),
                    concorrentes.get(1).get(10, TimeUnit.SECONDS));
        }

        var decidida = solicitacaoRepository.findById(solicitacao.id()).orElseThrow();
        boolean aprovada = decidida.getStatus() == StatusSolicitacaoCadastro.APROVADA;
        assertEquals(aprovada ? StatusSolicitacaoCadastro.APROVADA : StatusSolicitacaoCadastro.REJEITADA,
                decidida.getStatus());
        assertEquals(admin, decidida.getDecididoPorAdminId());
        assertEquals(aprovada ? 2 : 1, usuarioRepository.count());
        assertEquals(aprovada ? 1 : 0, perfilAlunoRepository.count());
        assertEquals(1, auditoriaRepository.count());
        assertEquals(2, emailOutboxRepository.count());
    }

    private SolicitacaoCadastroResponse criarSolicitacaoVerificada() {
        return solicitarEVerificar("12345678909", EMAIL);
    }

    private SolicitacaoCadastroResponse aprovar(SolicitacaoCadastroResponse solicitacao, UUID admin) {
        return solicitacaoService.aprovar(solicitacao.id(), admin, "Aprovada", null);
    }

    private void assertPendenteSemDecisao(UUID solicitacaoId, StatusSolicitacaoCadastro status) {
        var pendente = solicitacaoRepository.findById(solicitacaoId).orElseThrow();
        assertEquals(status, pendente.getStatus());
        assertNull(pendente.getUsuarioCriadoId());
        assertNull(pendente.getDecididoEm());
        assertNull(pendente.getDecididoPorAdminId());
        assertNull(pendente.getMotivoDecisao());
        assertEquals(0, perfilAlunoRepository.count());
        assertEquals(0, auditoriaRepository.count());
        assertEquals(1, emailOutboxRepository.count());
    }

    @Test
    void deveBloquearCpfEEmailDuplicadosInclusiveParaUsuarioInativo() {
        usuarioRepository.saveAndFlush(Usuario.builder()
                .nome("Aluno Inativo")
                .cpf("11122233396")
                .telefone("82988887777")
                .endereco("Centro")
                .email("inativo@aluno.edu.br")
                .senha("$2a$10$hashFakeValidoApenasParaTeste12345678901234567890")
                .ativo(false)
                .tipoUsuario(TipoUsuario.ALUNO)
                .build());

        assertThrows(RegraNegocioException.class, () -> solicitacaoService.solicitarCadastro(
                requestPadrao("11122233396", "novo@aluno.edu.br"), "corr-dup-cpf"));

        assertThrows(RegraNegocioException.class, () -> solicitacaoService.solicitarCadastro(
                requestPadrao("55566677720", "INATIVO@ALUNO.EDU.BR"), "corr-dup-email"));

        assertEquals(0, solicitacaoRepository.count());
        assertEquals(0, emailOutboxRepository.count());
    }

    @Test
    void deveRejeitarTokenExpirado24hESolicitacaoExpirada30Dias() {
        var r1 = solicitacaoService.solicitarCadastro(
                requestPadrao("22233344405", "tokenexp@aluno.edu.br"), "corr-exp-24h");

        var s1 = solicitacaoRepository.findById(r1.id()).orElseThrow();
        s1.setTokenExpiraEm(Instant.now().minus(Duration.ofMinutes(1)));
        solicitacaoRepository.saveAndFlush(s1);

        assertThrows(RegraNegocioException.class, () ->
                solicitacaoService.verificarEmail(abrirCodigo(r1.email())));
        assertEquals(StatusSolicitacaoCadastro.PENDENTE_VERIFICACAO_EMAIL,
                solicitacaoRepository.findById(r1.id()).orElseThrow().getStatus());

        var r2 = solicitacaoService.solicitarCadastro(
                requestPadrao("33344455508", "solexp@aluno.edu.br"), "corr-exp-30d");

        var s2 = solicitacaoRepository.findById(r2.id()).orElseThrow();
        s2.setExpiraEm(Instant.now().minus(Duration.ofDays(1)));
        solicitacaoRepository.saveAndFlush(s2);

        assertThrows(RegraNegocioException.class, () ->
                solicitacaoService.verificarEmail(abrirCodigo(r2.email())));
        var expirada30d = solicitacaoRepository.findById(r2.id()).orElseThrow();
        assertEquals(StatusSolicitacaoCadastro.EXPIRADA, expirada30d.getStatus());
        assertNull(expirada30d.getTokenVerificacaoHash());
    }

    @Test
    void deveRejeitarSolicitacaoComAuditoriaESemCriarUsuario() {
        var resultado = solicitacaoService.solicitarCadastro(
                requestPadrao("44455566619", "rejeitado@aluno.edu.br"), "corr-rej-1");
        solicitacaoService.verificarEmail(abrirCodigo(resultado.email()));

        UUID adminId = cadastrarAdmin();
        var rejeitada = solicitacaoService.rejeitar(
                resultado.id(), adminId, "Comprovante divergente", "corr-rej-2");

        assertEquals(StatusSolicitacaoCadastro.REJEITADA, rejeitada.status());
        assertNull(rejeitada.usuarioCriadoId());
        assertEquals(0, perfilAlunoRepository.count());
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
                            requestPadrao("99988877714", "concorrente@aluno.edu.br"),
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
