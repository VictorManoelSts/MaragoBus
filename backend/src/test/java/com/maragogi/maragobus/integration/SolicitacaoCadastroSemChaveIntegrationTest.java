package com.maragogi.maragobus.integration;

import com.maragogi.maragobus.repository.EmailOutboxRepository;
import com.maragogi.maragobus.repository.SolicitacaoCadastroRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "maragobus.acoes-conta.chave-base64=")
@Import(PostgresTestConfiguration.class)
@AutoConfigureMockMvc
class SolicitacaoCadastroSemChaveIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired SolicitacaoCadastroRepository solicitacoes;
    @Autowired EmailOutboxRepository outbox;

    @Test
    void retornaIndisponibilidadeSemPersistirSolicitacaoNemMensagem() throws Exception {
        var catalogo = CatalogoCadastroFixture.criar(jdbc);
        mvc.perform(post("/api/solicitacoes-cadastro").contentType(MediaType.APPLICATION_JSON).content("""
                {"nome":"Maria Silva","cpf":"12345678909","telefone":"82999998888","endereco":"Centro",
                 "email":"maria@example.test","senha":"SenhaForte@2026",
                 "cursoOfertadoId":"%s","semestreAtual":2,"pontoEmbarquePadraoId":"%s"}
                """.formatted(catalogo.ofertaId(), catalogo.pontoId()))).andExpect(status().isServiceUnavailable());

        assertEquals(0, solicitacoes.count());
        assertEquals(0, outbox.count());
    }
}
