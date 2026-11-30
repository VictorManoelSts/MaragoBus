package com.maragogi.maragobus.integration;

import com.jayway.jsonpath.JsonPath;
import com.maragogi.maragobus.dto.cadastro.SolicitacaoCadastroRequest;
import com.maragogi.maragobus.entity.Usuario;
import com.maragogi.maragobus.enums.TipoUsuario;
import com.maragogi.maragobus.repository.SolicitacaoCadastroRepository;
import com.maragogi.maragobus.repository.UsuarioRepository;
import com.maragogi.maragobus.service.SolicitacaoCadastroService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"spring.flyway.enabled=true", "spring.jpa.hibernate.ddl-auto=validate"})
@AutoConfigureMockMvc
@Import(PostgresTestConfiguration.class)
class JwtPostgresIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired UsuarioRepository usuarios;
    @Autowired PasswordEncoder senhas;
    @Autowired JdbcTemplate jdbc;
    @Autowired SolicitacaoCadastroService cadastros;
    @Autowired SolicitacaoCadastroRepository solicitacoes;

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
        var cadastro = cadastros.solicitarCadastro(new SolicitacaoCadastroRequest("Pessoa ficticia",
                "12345678901", "82911111111", "Centro", "cadastro@example.test", "SenhaFicticia89!"), null);
        cadastros.verificarEmail(cadastro.tokenVerificacaoBruto());
        UUID id = cadastro.solicitacao().id();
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
        String resposta = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"cpf":"%s","senha":"SenhaFicticia89!"}
                                """.formatted(usuario.getCpf())))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return "Bearer " + JsonPath.<String>read(resposta, "$.accessToken");
    }
}
