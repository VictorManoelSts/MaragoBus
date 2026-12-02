package com.maragogi.maragobus.integration;

import com.jayway.jsonpath.JsonPath;
import com.maragogi.maragobus.entity.Faculdade;
import com.maragogi.maragobus.entity.Usuario;
import com.maragogi.maragobus.enums.TipoUsuario;
import com.maragogi.maragobus.repository.FaculdadeRepository;
import com.maragogi.maragobus.repository.UsuarioRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Prova o contrato HTTP da distribuição (MOTORISTA, ADMIN somente leitura e ALUNO bloqueado)
 * com Spring Security, JWT real, Flyway e PostgreSQL descartável.
 */
@SpringBootTest(properties = {"spring.flyway.enabled=true", "spring.jpa.hibernate.ddl-auto=validate",
        "maragobus.acoes-conta.chave-base64=AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8="})
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, DistribuicaoTransporteHttpIntegrationTest.RelogioFixo.class})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class DistribuicaoTransporteHttpIntegrationTest {

    private static final String DATA = "2026-10-14";
    private static final String MOTORISTA = "/api/motorista/distribuicoes";
    private static final String ADMIN = "/api/admin/distribuicoes";
    private static final String SENHA = "SenhaFicticia89!";
    private static final ZoneId MACEIO = ZoneId.of("America/Maceio");
    private static final AtomicLong CPFS = new AtomicLong(40000000000L);

    @TestConfiguration(proxyBeanMethods = false)
    static class RelogioFixo {
        @Bean
        @Primary
        RelogioControlado clockDistribuicaoHttpTeste() {
            return new RelogioControlado();
        }
    }

    static class RelogioControlado extends Clock {
        private final AtomicReference<Instant> instante;
        private final ZoneId zona;

        RelogioControlado() {
            this(new AtomicReference<>(LocalDateTime.of(2026, 10, 14, 11, 0).atZone(MACEIO).toInstant()),
                    ZoneOffset.UTC);
        }

        private RelogioControlado(AtomicReference<Instant> instante, ZoneId zona) {
            this.instante = instante;
            this.zona = zona;
        }

        void definir(String local) {
            instante.set(LocalDateTime.parse(local).atZone(MACEIO).toInstant());
        }

        @Override public ZoneId getZone() { return zona; }
        @Override public Clock withZone(ZoneId zone) { return new RelogioControlado(instante, zone); }
        @Override public Instant instant() { return instante.get(); }
    }

    @Autowired MockMvc mvc;
    @Autowired RelogioControlado relogio;
    @Autowired UsuarioRepository usuarios;
    @Autowired FaculdadeRepository faculdades;
    @Autowired PasswordEncoder senhas;
    @Autowired JdbcTemplate jdbc;

    private Usuario motorista1;
    private Usuario motorista2;
    private String tokenM1;
    private String tokenM2;
    private String tokenAdmin;
    private String tokenAluno;
    private UUID faculdadeA;
    private UUID faculdadeB;

    @BeforeEach
    void preparar() throws Exception {
        limparDistribuicoes();
        relogio.definir(DATA + "T11:00:00");
        motorista1 = criar(TipoUsuario.MOTORISTA);
        motorista2 = criar(TipoUsuario.MOTORISTA);
        var admin = criar(TipoUsuario.ADMIN);
        var aluno = criar(TipoUsuario.ALUNO);
        String sufixo = UUID.randomUUID().toString().substring(0, 8);
        faculdadeA = faculdades.save(Faculdade.builder().nome("Faculdade A " + sufixo).build()).getId();
        faculdadeB = faculdades.save(Faculdade.builder().nome("Faculdade B " + sufixo).build()).getId();
        tokenM1 = login(motorista1);
        tokenM2 = login(motorista2);
        tokenAdmin = login(admin);
        tokenAluno = login(aluno);
    }

    @AfterEach
    void limpar() {
        limparDistribuicoes();
    }

    @Test
    void motoristaPublicaReabreEConsultaHistoricoSemAlterarASnapshotAnterior() throws Exception {
        long versaoRascunho = versao(salvar(tokenM1, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RASCUNHO")));
        long versaoPublicada = versao(publicar(tokenM1, versaoRascunho).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLICADA"))
                .andExpect(jsonPath("$.ultimaPublicacao.numeroVersao").value(1)));

        reabrir(tokenM2, versaoPublicada).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RASCUNHO"))
                .andExpect(jsonPath("$.ultimoEditorId").value(motorista2.getId().toString()))
                .andExpect(jsonPath("$.ultimaPublicacao.numeroVersao").value(1))
                .andExpect(jsonPath("$.ultimaPublicacao.atribuicoes.length()").value(2));

        mvc.perform(get(MOTORISTA + "/" + DATA + "/historico").header("Authorization", tokenM1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(3))
                .andExpect(jsonPath("$.content[?(@.acao == 'CRIACAO')]").isNotEmpty())
                .andExpect(jsonPath("$.content[?(@.acao == 'PUBLICACAO')]").isNotEmpty())
                .andExpect(jsonPath("$.content[?(@.acao == 'REABERTURA' && @.motoristaResponsavelId == '"
                        + motorista2.getId() + "')]").isNotEmpty());

        assertEquals(1, jdbc.queryForObject("select count(*) from publicacoes_distribuicao_transporte", Integer.class));
        assertEquals(motorista1.getId().toString(), jdbc.queryForObject("""
                select atribuicoes -> 0 ->> 'motorista_id' from publicacoes_distribuicao_transporte
                where numero_versao = 1
                """, String.class));
        assertThrows(DataAccessException.class, () -> jdbc.update(
                "update publicacoes_distribuicao_transporte set atribuicoes = '[]' where numero_versao = 1"));
    }

    @Test
    void adminConsultaMasNaoEditaPublicaNemReabre() throws Exception {
        long versaoPublicada = versao(publicar(tokenM1, versao(salvar(tokenM1, null))));

        mvc.perform(get(ADMIN + "/" + DATA).header("Authorization", tokenAdmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLICADA"))
                .andExpect(jsonPath("$.itens.length()").value(2))
                .andExpect(jsonPath("$.senha").doesNotExist());
        mvc.perform(get(ADMIN + "/" + DATA + "/historico").header("Authorization", tokenAdmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(2));

        salvar(tokenAdmin, versaoPublicada).andExpect(status().isForbidden());
        publicar(tokenAdmin, versaoPublicada).andExpect(status().isForbidden());
        reabrir(tokenAdmin, versaoPublicada).andExpect(status().isForbidden());
        mvc.perform(get(MOTORISTA + "/" + DATA).header("Authorization", tokenAdmin)).andExpect(status().isForbidden());
        mvc.perform(post(ADMIN + "/" + DATA).header("Authorization", tokenAdmin)).andExpect(status().isForbidden());
        mvc.perform(put(ADMIN + "/" + DATA).header("Authorization", tokenAdmin)).andExpect(status().isForbidden());
        mvc.perform(delete(ADMIN + "/" + DATA).header("Authorization", tokenAdmin)).andExpect(status().isForbidden());

        assertEquals(1, jdbc.queryForObject("select count(*) from publicacoes_distribuicao_transporte", Integer.class));
        assertEquals("PUBLICADA", jdbc.queryForObject("select status from distribuicoes_transporte", String.class));
    }

    @Test
    void motoristaNaoAcessaRotasAdministrativasEAlunoENaoAutenticadoSaoBarrados() throws Exception {
        mvc.perform(get(ADMIN + "/" + DATA).header("Authorization", tokenM1)).andExpect(status().isForbidden());
        mvc.perform(get(ADMIN + "/" + DATA + "/historico").header("Authorization", tokenM1))
                .andExpect(status().isForbidden());

        for (String rota : List.of(MOTORISTA + "/" + DATA, MOTORISTA + "/" + DATA + "/historico",
                ADMIN + "/" + DATA, ADMIN + "/" + DATA + "/historico")) {
            mvc.perform(get(rota).header("Authorization", tokenAluno)).andExpect(status().isForbidden());
            mvc.perform(get(rota)).andExpect(status().isUnauthorized());
        }
        salvar(tokenAluno, null).andExpect(status().isForbidden());
        publicar(tokenAluno, 1).andExpect(status().isForbidden());
        reabrir(tokenAluno, 1).andExpect(status().isForbidden());
        reabrir(null, 1).andExpect(status().isUnauthorized());
        assertEquals(0, jdbc.queryForObject("select count(*) from distribuicoes_transporte", Integer.class));
    }

    @Test
    void rejeitaVersaoObsoletaEReaberturaDeRascunhoComConflito() throws Exception {
        long v1 = versao(salvar(tokenM1, null));
        reabrir(tokenM1, v1).andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("CONFLITO_NEGOCIO"));

        long publicada = versao(publicar(tokenM1, v1));
        reabrir(tokenM2, publicada + 100).andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("CONFLITO_NEGOCIO"));
        publicar(tokenM2, v1).andExpect(status().isConflict());
        salvar(tokenM2, v1).andExpect(status().isConflict());

        reabrir(tokenM2, publicada).andExpect(status().isOk());
        reabrir(tokenM1, publicada).andExpect(status().isConflict());
    }

    @Test
    void respeitaAJanelaOperacionalNaReaberturaENaPublicacaoMasPermiteConsultar() throws Exception {
        long publicada = versao(publicar(tokenM1, versao(salvar(tokenM1, null))));

        relogio.definir(DATA + "T10:59:59");
        reabrir(tokenM1, publicada).andExpect(status().isConflict());
        salvar(tokenM1, publicada).andExpect(status().isConflict());

        relogio.definir("2026-10-15T00:00:00");
        reabrir(tokenM1, publicada).andExpect(status().isConflict());
        publicar(tokenM1, publicada).andExpect(status().isConflict());
        mvc.perform(get(MOTORISTA + "/" + DATA).header("Authorization", tokenM1)).andExpect(status().isOk());
        mvc.perform(get(ADMIN + "/" + DATA).header("Authorization", tokenAdmin)).andExpect(status().isOk());

        relogio.definir(DATA + "T23:59:59");
        reabrir(tokenM1, publicada).andExpect(status().isOk());
    }

    @Test
    void duasReaberturasSimultaneasDaMesmaVersaoTemUmUnicoVencedor() throws Exception {
        long publicada = versao(publicar(tokenM1, versao(salvar(tokenM1, null))));
        var largada = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var primeira = executor.submit(() -> {
                assertTrue(largada.await(5, TimeUnit.SECONDS));
                return reabrir(tokenM1, publicada).andReturn().getResponse().getStatus();
            });
            var segunda = executor.submit(() -> {
                assertTrue(largada.await(5, TimeUnit.SECONDS));
                return reabrir(tokenM2, publicada).andReturn().getResponse().getStatus();
            });
            largada.countDown();
            var codigos = new ArrayList<>(List.of(primeira.get(20, TimeUnit.SECONDS),
                    segunda.get(20, TimeUnit.SECONDS)));
            codigos.sort(Integer::compare);
            assertEquals(List.of(200, 409), codigos);
        }
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from historico_distribuicoes_transporte where acao = 'REABERTURA'", Integer.class));
        assertEquals(1, jdbc.queryForObject("select count(*) from publicacoes_distribuicao_transporte", Integer.class));
    }

    @Test
    void publicacaoDesatualizadaApareceParaMotoristaEAdminSemApagarASnapshot() throws Exception {
        publicar(tokenM1, versao(salvar(tokenM1, null))).andExpect(status().isOk());
        jdbc.update("update usuarios set ativo = false where id = ?", motorista1.getId());

        mvc.perform(get(MOTORISTA + "/" + DATA).header("Authorization", tokenM2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DESATUALIZADA"))
                .andExpect(jsonPath("$.ultimaPublicacao.estadoOperacional").value("DESATUALIZADA"));
        mvc.perform(get(ADMIN + "/" + DATA).header("Authorization", tokenAdmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DESATUALIZADA"));
        mvc.perform(get(MOTORISTA + "/" + DATA).header("Authorization", tokenM1))
                .andExpect(status().isUnauthorized());
        assertEquals(motorista1.getId().toString(), jdbc.queryForObject("""
                select atribuicoes -> 0 ->> 'motorista_id' from publicacoes_distribuicao_transporte
                where numero_versao = 1
                """, String.class));
    }

    @Test
    void validaParametrosEResponde404ParaDataSemDistribuicao() throws Exception {
        for (String base : List.of(MOTORISTA, ADMIN)) {
            String token = base.equals(MOTORISTA) ? tokenM1 : tokenAdmin;
            mvc.perform(get(base + "/2026-10-15").header("Authorization", token)).andExpect(status().isNotFound());
            mvc.perform(get(base + "/2026-10-15/historico").header("Authorization", token))
                    .andExpect(status().isNotFound());
            mvc.perform(get(base + "/nao-e-data/historico").header("Authorization", token))
                    .andExpect(status().isBadRequest());
            for (String[] invalido : new String[][]{{"page", "-1"}, {"size", "0"}, {"size", "51"}}) {
                mvc.perform(get(base + "/" + DATA + "/historico").param(invalido[0], invalido[1])
                                .header("Authorization", token))
                        .andExpect(status().isBadRequest());
            }
        }
        reabrirCorpo(tokenM1, "{\"dataUtilizacao\":\"" + DATA + "\"}").andExpect(status().isBadRequest());
        reabrirCorpo(tokenM1, "{\"dataUtilizacao\":\"" + DATA + "\",\"versaoEsperada\":1}")
                .andExpect(status().isNotFound());
    }

    private ResultActions salvar(String token, Long versaoEsperada) throws Exception {
        String corpo = """
                {"dataUtilizacao":"%s","versaoEsperada":%s,"itens":[
                {"faculdadeId":"%s","motoristaId":"%s"},{"faculdadeId":"%s","motoristaId":"%s"}]}
                """.formatted(DATA, versaoEsperada, faculdadeA, motorista1.getId(), faculdadeB, motorista2.getId());
        return mvc.perform(put(MOTORISTA + "/rascunho").header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content(corpo));
    }

    private ResultActions publicar(String token, long versaoEsperada) throws Exception {
        return enviar(MOTORISTA + "/publicacao", token, versaoEsperada);
    }

    private ResultActions reabrir(String token, long versaoEsperada) throws Exception {
        return enviar(MOTORISTA + "/reabertura", token, versaoEsperada);
    }

    private ResultActions enviar(String rota, String token, long versaoEsperada) throws Exception {
        var requisicao = post(rota).contentType(MediaType.APPLICATION_JSON)
                .content("{\"dataUtilizacao\":\"%s\",\"versaoEsperada\":%d}".formatted(DATA, versaoEsperada));
        if (token != null) {
            requisicao.header("Authorization", token);
        }
        return mvc.perform(requisicao);
    }

    private ResultActions reabrirCorpo(String token, String corpo) throws Exception {
        return mvc.perform(post(MOTORISTA + "/reabertura").header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content(corpo));
    }

    private static long versao(ResultActions resposta) throws Exception {
        return ((Number) JsonPath.read(resposta.andReturn().getResponse().getContentAsString(), "$.versao"))
                .longValue();
    }

    private Usuario criar(TipoUsuario tipo) {
        String cpf = String.valueOf(CPFS.incrementAndGet());
        return usuarios.save(Usuario.builder().cpf(cpf).tipoUsuario(tipo).nome("Pessoa Ficticia " + cpf)
                .telefone("82911111111").endereco("Centro").email(cpf + "@example.test")
                .senha(senhas.encode(SENHA)).build());
    }

    private String login(Usuario usuario) throws Exception {
        String corpo = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cpf\":\"%s\",\"senha\":\"%s\"}".formatted(usuario.getCpf(), SENHA)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return "Bearer " + JsonPath.<String>read(corpo, "$.accessToken");
    }

    private void limparDistribuicoes() {
        jdbc.execute("ALTER TABLE publicacoes_distribuicao_transporte DISABLE TRIGGER publicacao_distribuicao_imutavel");
        try {
            jdbc.execute("DELETE FROM publicacoes_distribuicao_transporte");
        } finally {
            jdbc.execute("ALTER TABLE publicacoes_distribuicao_transporte ENABLE TRIGGER publicacao_distribuicao_imutavel");
        }
        jdbc.execute("DELETE FROM revisoes_operacionais_distribuicao");
        jdbc.execute("DELETE FROM historico_distribuicoes_transporte");
        jdbc.execute("DELETE FROM itens_distribuicao_transporte");
        jdbc.execute("DELETE FROM distribuicoes_transporte");
    }
}
