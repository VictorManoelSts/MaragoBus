package com.maragogi.maragobus.integration;

import com.jayway.jsonpath.JsonPath;
import com.maragogi.maragobus.config.JwtConfig;
import com.maragogi.maragobus.dto.cadastro.SolicitacaoCadastroRequest;
import com.maragogi.maragobus.entity.Usuario;
import com.maragogi.maragobus.enums.TipoUsuario;
import com.maragogi.maragobus.repository.SolicitacaoCadastroRepository;
import com.maragogi.maragobus.repository.EmailOutboxRepository;
import com.maragogi.maragobus.repository.UsuarioRepository;
import com.maragogi.maragobus.repository.SessaoAutenticadaRepository;
import com.maragogi.maragobus.service.SolicitacaoCadastroService;
import com.maragogi.maragobus.service.ProtecaoEmailAcaoConta;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"spring.flyway.enabled=true", "spring.jpa.hibernate.ddl-auto=validate",
        "management.endpoint.health.probes.enabled=false",
        "maragobus.acoes-conta.chave-base64=AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8="})
@AutoConfigureMockMvc
@Import(PostgresTestConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class JwtPostgresIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired UsuarioRepository usuarios;
    @Autowired PasswordEncoder senhas;
    @Autowired JdbcTemplate jdbc;
    @Autowired SolicitacaoCadastroService cadastros;
    @Autowired SolicitacaoCadastroRepository solicitacoes;
    @Autowired EmailOutboxRepository outbox;
    @Autowired ProtecaoEmailAcaoConta protecaoEmail;
    @Autowired JwtDecoder decoder;
    @Autowired JwtEncoder encoder;
    @Value("${maragobus.jwt.secret-base64}") String chaveJwt;
    @MockitoSpyBean SessaoAutenticadaRepository sessoes;

    @Test
    void retornaApenasStatusDoHealthSemJwt() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.length()").value(1));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/actuator", "/actuator/env", "/actuator/loggers", "/actuator/beans",
            "/actuator/health/db"})
    void bloqueiaDemaisRotasDoActuator(String rota) throws Exception {
        mvc.perform(get(rota)).andExpect(status().isForbidden());
    }

    @Test
    void bloqueiaOutrosMetodosDoHealthEPreservaAutenticacaoDaApi() throws Exception {
        mvc.perform(head("/actuator/health")).andExpect(status().isForbidden());
        mvc.perform(get("/api/cursos")).andExpect(status().isUnauthorized());
    }

    @ParameterizedTest
    @EnumSource(TipoUsuario.class)
    void retornaApenasOsDadosDaSessaoAtual(TipoUsuario tipo) throws Exception {
        var usuario = criar("3000000000" + tipo.ordinal(), tipo);
        var token = entrar(usuario);
        jdbc.update("update usuarios set nome = ? where id = ?", "Nome atualizado", usuario.getId());

        mvc.perform(get("/api/auth/session").header("Authorization", "Bearer " + token.access()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$.id").value(usuario.getId().toString()))
                .andExpect(jsonPath("$.nome").value("Nome atualizado"))
                .andExpect(jsonPath("$.tipoUsuario").value(tipo.name()))
                .andExpect(jsonPath("$.alteracaoSenhaObrigatoria").value(false));
    }

    @Test
    void permiteConsultarSessaoRestritaSemLiberarOperacoesDoPerfil() throws Exception {
        var usuario = criar("30000000003", TipoUsuario.ADMIN);
        jdbc.update("update usuarios set alteracao_senha_obrigatoria = true where id = ?", usuario.getId());
        var token = entrar(usuario);

        mvc.perform(get("/api/auth/session").header("Authorization", "Bearer " + token.access()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tipoUsuario").value("ADMIN"))
                .andExpect(jsonPath("$.alteracaoSenhaObrigatoria").value(true));
        verificarAcesso(token, 403);
        mvc.perform(get("/api/avisos").header("Authorization", "Bearer " + token.access()))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejeitaSessaoSemJwtOuComJwtInvalidoOuExpirado() throws Exception {
        mvc.perform(get("/api/auth/session")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/session").header("Authorization", "Bearer jwt.invalido"))
                .andExpect(status().isUnauthorized());

        var usuario = criar("30000000004", TipoUsuario.ALUNO);
        var valido = entrar(usuario);
        var expiracao = Instant.now().minusSeconds(120);
        var claims = JwtClaimsSet.builder().issuer(JwtConfig.EMISSOR).subject(usuario.getId().toString())
                .claim("sid", sessao(valido).toString()).issuedAt(expiracao.minus(JwtConfig.VALIDADE))
                .expiresAt(expiracao).build();
        var expirado = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
        mvc.perform(get("/api/auth/session").header("Authorization", "Bearer " + expirado))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void rejeitaSessaoRevogadaOuDeUsuarioDesativado() throws Exception {
        var usuario = criar("30000000005", TipoUsuario.MOTORISTA);
        var revogado = entrar(usuario);
        assertEquals(204, logout(revogado, "/api/auth/logout"));
        mvc.perform(get("/api/auth/session").header("Authorization", "Bearer " + revogado.access()))
                .andExpect(status().isUnauthorized());

        var ativo = entrar(usuario);
        jdbc.update("update usuarios set ativo = false where id = ?", usuario.getId());
        mvc.perform(get("/api/auth/session").header("Authorization", "Bearer " + ativo.access()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void rotacionaERevogaSomenteAFamiliaDoReplay(CapturedOutput logs) throws Exception {
        var usuario = criar("10000000001", TipoUsuario.ADMIN);
        var primeiro = entrar(usuario);
        var outro = entrar(usuario);
        UUID id = sessao(primeiro);
        assertNotEquals(id, sessao(outro));
        assertEquals(1, contarTokens(id));
        assertEquals(604800L, jdbc.queryForObject("""
                select extract(epoch from expira_em - emitida_em)::bigint
                from sessoes_autenticadas where id = ?
                """, Long.class, id));
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from refresh_tokens where sessao_id = ?
                and hash = sha256(convert_to(?, 'UTF8'))
                """, Integer.class, id, primeiro.refresh()));

        var sucessor = lerTokens(mvc.perform(post("/api/auth/refresh")
                        .header("Authorization", "Bearer jwt.anterior.invalido")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"refreshToken":"%s"}
                                """.formatted(primeiro.refresh())))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString());
        assertEquals(id, sessao(sucessor));
        assertNotEquals(primeiro.refresh(), sucessor.refresh());
        assertNotEquals(primeiro.access(), sucessor.access());
        assertEquals(2, contarTokens(id));
        renovar(primeiro, 401);
        assertEquals("REPLAY", motivo(id));
        renovar(sucessor, 401);
        verificarAcesso(sucessor, 401);
        verificarAcesso(outro, 200);
        assertFalse(logs.getAll().contains(primeiro.refresh()));
        assertFalse(logs.getAll().contains(sucessor.refresh()));
        assertFalse(logs.getAll().contains(primeiro.access()));
        assertFalse(logs.getAll().contains("SenhaFicticia89!"));
        assertFalse(logs.getAll().contains(chaveJwt));
    }

    @Test
    void somenteUmRefreshConcorrenteRetornaSucessoEFamiliaFicaRevogada() throws Exception {
        var token = entrar(criar("10000000002", TipoUsuario.ADMIN));
        var ambosEncontraramOToken = new CyclicBarrier(2);
        doAnswer(chamada -> {
            var usuario = chamada.callRealMethod();
            ambosEncontraramOToken.await(10, TimeUnit.SECONDS);
            return usuario;
        }).when(sessoes).usuarioDoToken(any(byte[].class));
        Callable<Integer> renovar = () -> respostaRefresh(token).andReturn().getResponse().getStatus();
        assertEquals(List.of(200, 401), concorrer(renovar, renovar).stream().sorted().toList());
        assertEquals(2, contarTokens(sessao(token)));
        assertEquals("REPLAY", motivo(sessao(token)));
        verificarAcesso(token, 401);
    }

    @Test
    void logoutInvalidaSessaoAtualELogoutAllInvalidaAsRestantes() throws Exception {
        var usuario = criar("10000000003", TipoUsuario.ADMIN);
        var primeiro = entrar(usuario);
        var segundo = entrar(usuario);
        var terceiro = entrar(usuario);
        assertEquals(204, logout(primeiro, "/api/auth/logout"));
        assertEquals("LOGOUT", motivo(sessao(primeiro)));
        verificarAcesso(primeiro, 401);
        renovar(primeiro, 401);
        verificarAcesso(segundo, 200);
        assertEquals(204, logout(segundo, "/api/auth/logout-all"));
        assertEquals("LOGOUT_ALL", motivo(sessao(terceiro)));
        verificarAcesso(segundo, 401);
        verificarAcesso(terceiro, 401);
        renovar(terceiro, 401);
    }

    @Test
    void desativacaoEReativacaoNaoRestauramSessoesEBloqueioImpedeAcesso() throws Exception {
        var usuario = criar("10000000004", TipoUsuario.ADMIN);
        var token = entrar(usuario);
        jdbc.update("update usuarios set ativo = false where id = ?", usuario.getId());
        assertEquals("CONTA_INDISPONIVEL", motivo(sessao(token)));
        verificarAcesso(token, 401);
        renovar(token, 401);
        jdbc.update("update usuarios set ativo = true where id = ?", usuario.getId());
        verificarAcesso(token, 401);
        renovar(token, 401);
        var novaSessao = entrar(usuario);
        jdbc.update("update usuarios set bloqueado = true where id = ?", usuario.getId());
        verificarAcesso(novaSessao, 401);
        renovar(novaSessao, 401);
        respostaLogin(usuario).andExpect(status().isUnauthorized());
    }

    @Test
    void renovacaoNaoAlteraPrazoAbsoluto() throws Exception {
        var token = entrar(criar("10000000005", TipoUsuario.ADMIN));
        UUID id = sessao(token);
        jdbc.update("""
                update sessoes_autenticadas
                set emitida_em = now() - interval '167 hours', expira_em = now() + interval '1 hour' where id = ?
                """, id);
        var prazo = jdbc.queryForObject("select expira_em from sessoes_autenticadas where id = ?",
                java.sql.Timestamp.class, id);
        var sucessor = renovar(token, 200);
        assertEquals(prazo, jdbc.queryForObject("select expira_em from sessoes_autenticadas where id = ?",
                java.sql.Timestamp.class, id));
        // Use o mesmo relógio que a aplicação usa para validar a sessão.
        var expiracao = java.sql.Timestamp.from(Instant.now());
        jdbc.update("""
                update sessoes_autenticadas
                set emitida_em = ?::timestamptz - interval '168 hours', expira_em = ? where id = ?
                """, expiracao, expiracao, id);
        verificarAcesso(sucessor, 401);
        renovar(sucessor, 401);
    }

    @Test
    void falhaNaPersistenciaFazRollbackDoConsumo() throws Exception {
        var token = entrar(criar("10000000006", TipoUsuario.ADMIN));
        UUID id = sessao(token);
        doThrow(new DataAccessResourceFailureException("Falha ficticia"))
                .doCallRealMethod().when(sessoes).emitir(any(byte[].class), eq(id), any());
        respostaRefresh(token).andExpect(status().is5xxServerError());
        assertEquals(1, contarTokens(id));
        renovar(token, 200);
        assertEquals(2, contarTokens(id));
    }

    @Test
    void logoutConcorrenteComRefreshDeixaAFamiliaRevogada() throws Exception {
        var token = entrar(criar("10000000007", TipoUsuario.ADMIN));
        var respostas = concorrer(() -> logout(token, "/api/auth/logout"),
                () -> respostaRefresh(token).andReturn().getResponse().getStatus());
        assertEquals(204, respostas.getFirst());
        org.junit.jupiter.api.Assertions.assertTrue(List.of(200, 401).contains(respostas.getLast()));
        assertEquals("LOGOUT", motivo(sessao(token)));
        verificarAcesso(token, 401);
        renovar(token, 401);
    }

    private List<Integer> concorrer(Callable<Integer> primeira, Callable<Integer> segunda) throws Exception {
        var barreira = new CyclicBarrier(2);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var a = executor.submit(() -> {
                barreira.await(10, TimeUnit.SECONDS);
                return primeira.call();
            });
            var b = executor.submit(() -> {
                barreira.await(10, TimeUnit.SECONDS);
                return segunda.call();
            });
            return List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS));
        }
    }

    private String motivo(UUID id) {
        return jdbc.queryForObject("select motivo_revogacao from sessoes_autenticadas where id = ?", String.class, id);
    }

    private int contarTokens(UUID id) {
        return jdbc.queryForObject("select count(*) from refresh_tokens where sessao_id = ?", Integer.class, id);
    }

    private UUID sessao(Tokens tokens) {
        return UUID.fromString(decoder.decode(tokens.access()).getClaimAsString("sid"));
    }

    private void verificarAcesso(Tokens tokens, int codigo) throws Exception {
        mvc.perform(get("/api/usuarios").header("Authorization", "Bearer " + tokens.access()))
                .andExpect(status().is(codigo));
    }

    private int logout(Tokens tokens, String rota) throws Exception {
        return mvc.perform(post(rota).header("Authorization", "Bearer " + tokens.access()))
                .andReturn().getResponse().getStatus();
    }

    private org.springframework.test.web.servlet.ResultActions respostaRefresh(Tokens tokens) throws Exception {
        return mvc.perform(post("/api/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"refreshToken":"%s"}
                        """.formatted(tokens.refresh())));
    }

    private Tokens renovar(Tokens tokens, int codigo) throws Exception {
        var resposta = respostaRefresh(tokens).andExpect(status().is(codigo));
        if (codigo != 200) {
            resposta.andExpect(jsonPath("$.refreshToken").doesNotExist());
            return null;
        }
        return lerTokens(resposta.andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString());
    }

    private Tokens entrar(Usuario usuario) throws Exception {
        return lerTokens(respostaLogin(usuario).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private static Tokens lerTokens(String resposta) {
        return new Tokens(JsonPath.read(resposta, "$.accessToken"), JsonPath.read(resposta, "$.refreshToken"));
    }

    private record Tokens(String access, String refresh) {}

    @Test
    void aplicaTitularidadeERevalidaUsuariosPersistidosEmCadaRequisicao() throws Exception {
        var alunoA = criar("52998224725", TipoUsuario.ALUNO);
        var alunoB = criar("11144477735", TipoUsuario.ALUNO);
        var motorista = criar("12345678909", TipoUsuario.MOTORISTA);
        var admin = criar("39053344705", TipoUsuario.ADMIN);
        UUID ponto = UUID.randomUUID();
        UUID reserva = UUID.randomUUID();
        jdbc.update("insert into pontos_embarque (id, nome) values (?, 'Ponto ficticio JWT')", ponto);
        jdbc.update("""
                insert into reservas (id, aluno_id, ponto_embarque_id, data_utilizacao, data_hora_reserva, status_reserva)
                values (?, ?, ?, date '2026-10-12', timestamp '2026-10-09 17:00:00', 'CONFIRMADA')
                """, reserva, alunoB.getId(), ponto);

        String tokenA = login(alunoA);
        String tokenB = login(alunoB);
        String tokenMotorista = login(motorista);
        String tokenAdmin = login(admin);
        mvc.perform(get("/api/reservas/historico").param("alunoId", alunoB.getId().toString())
                        .header("Authorization", tokenA))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content").isEmpty());
        mvc.perform(get("/api/reservas/historico").header("Authorization", tokenB))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].id").value(reserva.toString()));
        mvc.perform(get("/api/usuarios/{id}", alunoB.getId()).header("Authorization", tokenA))
                .andExpect(status().isForbidden());
        mvc.perform(patch("/api/reservas/{id}/ponto", reserva).header("Authorization", tokenA)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"pontoEmbarqueId":"%s"}
                                """.formatted(ponto)))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/reservas/{id}/cancelamento", reserva).header("Authorization", tokenA))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/reservas/{id}/cancelamento", reserva).header("Authorization", tokenAdmin))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/motorista/reservas/resumo").param("data", "2026-10-12")
                        .header("Authorization", tokenMotorista))
                .andExpect(status().isOk());
        mvc.perform(get("/api/avisos").header("Authorization", tokenAdmin)).andExpect(status().isOk());
        mvc.perform(get("/api/usuarios").header("Authorization", tokenAdmin)).andExpect(status().isOk());

        verificarAutoriaDaAprovacao(alunoA, admin, tokenA, tokenAdmin);

        jdbc.update("update usuarios set tipo_usuario = 'MOTORISTA' where id = ?", admin.getId());
        mvc.perform(get("/api/usuarios").header("Authorization", tokenAdmin)).andExpect(status().isForbidden());
        jdbc.update("update usuarios set ativo = false where id = ?", alunoA.getId());
        mvc.perform(get("/api/reservas/historico").header("Authorization", tokenA))
                .andExpect(status().isUnauthorized());
    }

    private void verificarAutoriaDaAprovacao(Usuario aluno, Usuario admin,
                                            String tokenAluno, String tokenAdmin) throws Exception {
        var catalogo = CatalogoCadastroFixture.criar(jdbc);
        var cadastro = cadastros.solicitarCadastro(new SolicitacaoCadastroRequest("Pessoa ficticia",
                "27182818205", "82911111111", "Centro", "cadastro@example.test", "SenhaFicticia89!",
                catalogo.ofertaId(), 2, catalogo.pontoId()), null);
        var mensagem = outbox.findByDestinatarioIgnoreCaseOrderByCriadoEmAsc(cadastro.email()).getFirst();
        cadastros.verificarEmail(protecaoEmail.abrir(mensagem.getPayloadSeguro(), mensagem.getTipoTemplate(),
                mensagem.getDestinatario(), mensagem.getCorrelationId()));
        UUID id = cadastro.id();
        String corpo = """
                {"motivo":"Documentacao conferida"}
                """;
        mvc.perform(post("/api/solicitacoes-cadastro/{id}/aprovar", id).header("Authorization", tokenAluno)
                        .header("X-Admin-Id", admin.getId()).contentType(MediaType.APPLICATION_JSON).content(corpo))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/solicitacoes-cadastro/{id}/aprovar", id).header("Authorization", tokenAdmin)
                        .header("X-Admin-Id", aluno.getId()).contentType(MediaType.APPLICATION_JSON).content(corpo))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APROVADA"));
        assertEquals(admin.getId(), solicitacoes.findById(id).orElseThrow().getDecididoPorAdminId());
    }

    private Usuario criar(String cpf, TipoUsuario tipo) {
        return usuarios.save(Usuario.builder().cpf(cpf).tipoUsuario(tipo).nome("Pessoa Ficticia")
                .telefone("82911111111").endereco("Centro").email(cpf + "@example.test")
                .senha(senhas.encode("SenhaFicticia89!")).build());
    }

    private String login(Usuario usuario) throws Exception {
        return "Bearer " + entrar(usuario).access();
    }

    private org.springframework.test.web.servlet.ResultActions respostaLogin(Usuario usuario) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"cpf":"%s","senha":"SenhaFicticia89!"}
                                """.formatted(usuario.getCpf())));
    }
}
