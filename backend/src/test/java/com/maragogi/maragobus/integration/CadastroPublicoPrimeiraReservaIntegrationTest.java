package com.maragogi.maragobus.integration;

import com.jayway.jsonpath.JsonPath;
import com.maragogi.maragobus.entity.Usuario;
import com.maragogi.maragobus.enums.StatusReserva;
import com.maragogi.maragobus.enums.TipoAcaoAuditoriaAdministrativa;
import com.maragogi.maragobus.enums.TipoUsuario;
import com.maragogi.maragobus.repository.EventoAuditoriaAdministrativaRepository;
import com.maragogi.maragobus.repository.ReservaRepository;
import com.maragogi.maragobus.repository.SolicitacaoCadastroRepository;
import com.maragogi.maragobus.repository.UsuarioRepository;
import com.maragogi.maragobus.service.EmailOutboxWorker;
import com.maragogi.maragobus.service.ProtecaoEmailAcaoConta;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import javax.sql.DataSource;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"spring.flyway.enabled=true", "spring.jpa.hibernate.ddl-auto=validate",
        "maragobus.acoes-conta.chave-base64=AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=",
        "maragobus.email-outbox.habilitado=false"})
@Import({PostgresTestConfiguration.class, CadastroPublicoPrimeiraReservaIntegrationTest.RelogioTeste.class})
@AutoConfigureMockMvc
class CadastroPublicoPrimeiraReservaIntegrationTest {
    private static final String SOLICITACOES = "/api/solicitacoes-cadastro";
    private static final String CPF_ALUNO = "12345678909";
    private static final String EMAIL_ALUNO = "primeira-reserva@example.test";
    private static final String SENHA_ALUNO = "SenhaForte@2026";
    private static final String SENHA_ADMIN = "SenhaAdmin@2026";
    private static final LocalDate DIA_RESERVA = LocalDate.of(2026, 10, 14);

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @Autowired Clock clock;
    @Autowired ProtecaoEmailAcaoConta protecao;
    @Autowired PasswordEncoder senhas;
    @Autowired UsuarioRepository usuarios;
    @Autowired SolicitacaoCadastroRepository solicitacoes;
    @Autowired EventoAuditoriaAdministrativaRepository auditorias;
    @Autowired ReservaRepository reservas;

    @TestConfiguration(proxyBeanMethods = false)
    static class RelogioTeste {
        @Bean
        @Primary
        Clock relogioCadastroEReserva() {
            return Clock.fixed(Instant.parse("2026-10-14T12:00:00Z"), ZoneId.of("America/Maceio"));
        }
    }

    @Test
    void cadastroPublicoAtePrimeiraReservaComVerificacaoEntreguePorEmail() throws Exception {
        var catalogo = CatalogoCadastroFixture.criar(jdbc);
        var admin = usuarios.saveAndFlush(Usuario.builder()
                .nome("Admin de teste").cpf("39053344705").telefone("82911111111").endereco("Centro")
                .email("admin-primeira-reserva@example.test").senha(senhas.encode(SENHA_ADMIN))
                .tipoUsuario(TipoUsuario.ADMIN).build());

        String respostaCriacao = mvc.perform(post(SOLICITACOES).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nome":"Aluno de teste","cpf":"%s","telefone":"82999998888","endereco":"Centro",
                                 "email":"%s","senha":"%s","cursoOfertadoId":"%s","semestreAtual":2,
                                 "pontoEmbarquePadraoId":"%s"}
                                """.formatted(CPF_ALUNO, EMAIL_ALUNO, SENHA_ALUNO, catalogo.ofertaId(), catalogo.pontoId())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDENTE_VERIFICACAO_EMAIL"))
                .andReturn().getResponse().getContentAsString();

        var emailsEnviados = new ArrayList<EmailSimulado>();
        var worker = new EmailOutboxWorker(dataSource, protecao, clock,
                (id, destino, assunto, corpo) -> emailsEnviados.add(new EmailSimulado(destino, assunto, corpo)),
                10, 3, Duration.ofSeconds(30), Duration.ofMinutes(5), Duration.ofMinutes(2));
        worker.processarLote();
        assertEquals(1, emailsEnviados.size());
        var verificacao = emailsEnviados.getFirst();
        assertEquals(EMAIL_ALUNO, verificacao.destinatario());
        assertEquals("MaragoBus - Confirme seu e-mail", verificacao.assunto());
        var codigoEntregue = Pattern.compile("Código de confirmação: ([A-Za-z0-9_-]{43})").matcher(verificacao.corpo());
        assertTrue(codigoEntregue.find());
        String codigo = codigoEntregue.group(1);

        String idCriado = JsonPath.read(respostaCriacao, "$.id");
        var pendente = solicitacoes.findById(UUID.fromString(idCriado)).orElseThrow();
        String respostaVerificacao = mvc.perform(post(SOLICITACOES + "/verificar-email").param("token", codigo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AGUARDANDO_APROVACAO"))
                .andExpect(jsonPath("$.id").value(idCriado))
                .andReturn().getResponse().getContentAsString();
        verificarRespostaPublica(respostaCriacao, codigo, pendente.getTokenVerificacaoHash(), pendente.getSenhaHash());
        verificarRespostaPublica(respostaVerificacao, codigo, pendente.getTokenVerificacaoHash(), pendente.getSenhaHash());

        String tokenAdmin = entrar(admin.getCpf(), SENHA_ADMIN);
        String fila = mvc.perform(get(SOLICITACOES).header("Authorization", tokenAdmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].email").value(EMAIL_ALUNO))
                .andReturn().getResponse().getContentAsString();
        String idNaFila = JsonPath.read(fila, "$.content[0].id");
        assertEquals(idCriado, idNaFila);

        String aprovada = mvc.perform(post(SOLICITACOES + "/{id}/aprovar", idNaFila)
                        .header("Authorization", tokenAdmin).header("X-Correlation-Id", "primeira-reserva")
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"motivo":"Dados conferidos"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APROVADA"))
                .andReturn().getResponse().getContentAsString();
        UUID alunoId = UUID.fromString(JsonPath.read(aprovada, "$.usuarioCriadoId"));
        mvc.perform(get(SOLICITACOES).header("Authorization", tokenAdmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty());

        String tokenAluno = entrar(CPF_ALUNO, SENHA_ALUNO);
        mvc.perform(get("/api/alunos/me/perfil").header("Authorization", tokenAluno))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(alunoId.toString()))
                .andExpect(jsonPath("$.tipoUsuario").value("ALUNO"))
                .andExpect(jsonPath("$.perfilAluno.cursoOfertadoId").value(catalogo.ofertaId().toString()))
                .andExpect(jsonPath("$.perfilAluno.semestreAtual").value(2))
                .andExpect(jsonPath("$.perfilAluno.pontoEmbarquePadraoId").value(catalogo.pontoId().toString()));

        assertEquals(0, reservas.count());
        String respostaReserva = mvc.perform(post("/api/reservas").header("Authorization", tokenAluno)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"pontoEmbarqueId":"%s"}
                                """.formatted(catalogo.pontoId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.alunoId").value(alunoId.toString()))
                .andExpect(jsonPath("$.dataUtilizacao").value(DIA_RESERVA.toString()))
                .andExpect(jsonPath("$.statusReserva").value("CONFIRMADA"))
                .andReturn().getResponse().getContentAsString();

        var reserva = reservas.findByAlunoIdAndDataUtilizacaoAndStatusReserva(
                alunoId, DIA_RESERVA, StatusReserva.CONFIRMADA).orElseThrow();
        assertEquals(1, reservas.count());
        assertEquals(reserva.getId().toString(), JsonPath.<String>read(respostaReserva, "$.id"));
        assertEquals(LocalDateTime.of(2026, 10, 14, 9, 0), reserva.getDataHoraReserva());
        assertEquals(catalogo.ofertaId(), reserva.getCursoOfertadoIdSnapshot());
        assertEquals(catalogo.faculdadeId(), reserva.getFaculdadeIdSnapshot());
        assertEquals(2, reserva.getSemestreSnapshot());

        var eventos = auditorias.findByEntidadeTipoAndEntidadeIdOrderByInstanteAsc(
                "SolicitacaoCadastro", UUID.fromString(idNaFila));
        assertEquals(1, eventos.size());
        assertEquals(TipoAcaoAuditoriaAdministrativa.APROVACAO_SOLICITACAO_CADASTRO, eventos.getFirst().getTipoAcao());
        assertEquals(admin.getId(), eventos.getFirst().getAutorId());
        assertEquals("primeira-reserva", eventos.getFirst().getCorrelationId());

        worker.processarLote();
        assertEquals(2, emailsEnviados.size());
        var confirmacao = emailsEnviados.getLast();
        assertEquals(EMAIL_ALUNO, confirmacao.destinatario());
        assertEquals("MaragoBus - Cadastro aprovado", confirmacao.assunto());
        assertTrue(confirmacao.corpo().contains("Seu cadastro no MaragoBus foi aprovado."));
        assertFalse(confirmacao.corpo().contains(codigo));
        assertFalse(confirmacao.corpo().contains(SENHA_ALUNO));
        assertEquals(2, jdbc.queryForObject("""
                SELECT count(*) FROM email_outbox WHERE status = 'ENVIADO'
                  AND tipo_template IN ('VERIFICACAO_EMAIL_CADASTRO', 'CADASTRO_APROVADO')
                """, Integer.class));
    }

    private String entrar(String cpf, String senha) throws Exception {
        String resposta = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"cpf":"%s","senha":"%s"}
                                """.formatted(cpf, senha)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return "Bearer " + JsonPath.<String>read(resposta, "$.accessToken");
    }

    private void verificarRespostaPublica(String resposta, String codigo, String hashCodigo, String hashSenha) {
        Map<String, Object> campos = JsonPath.read(resposta, "$");
        for (String campo : campos.keySet()) {
            assertFalse(campo.matches("(?i).*(senha|hash|token|codigo).*"), campo);
        }
        for (String segredo : new String[]{SENHA_ALUNO, codigo, hashCodigo, hashSenha}) {
            assertFalse(resposta.contains(segredo));
        }
    }

    private record EmailSimulado(String destinatario, String assunto, String corpo) {}
}
