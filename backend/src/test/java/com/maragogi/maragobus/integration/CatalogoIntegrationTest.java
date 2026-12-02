package com.maragogi.maragobus.integration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"spring.flyway.enabled=true", "spring.jpa.hibernate.ddl-auto=validate"})
@Import(PostgresTestConfiguration.class)
@AutoConfigureMockMvc
class CatalogoIntegrationTest {
    private static final String OFERTAS = "/api/catalogo/cursos-ofertados";
    private static final String PONTOS = "/api/catalogo/pontos-embarque";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @Test
    void listaSomenteOpcoesElegiveisComPaginacaoFiltrosEOrdemEstavel() throws Exception {
        var z = CatalogoCadastroFixture.criar(jdbc);
        var a = CatalogoCadastroFixture.criar(jdbc);
        var ofertaInativa = CatalogoCadastroFixture.criar(jdbc);
        var cursoInativo = CatalogoCadastroFixture.criar(jdbc);
        var faculdadeInativa = CatalogoCadastroFixture.criar(jdbc);

        jdbc.update("UPDATE cursos SET nome = 'Zootecnia' WHERE id = ?", z.cursoId());
        jdbc.update("UPDATE cursos SET nome = 'Agronomia' WHERE id = ?", a.cursoId());
        jdbc.update("UPDATE pontos_embarque SET nome = 'Terminal Z' WHERE id = ?", z.pontoId());
        jdbc.update("UPDATE pontos_embarque SET nome = 'Terminal A' WHERE id = ?", a.pontoId());
        jdbc.update("UPDATE cursos_ofertados SET ativo = false WHERE id = ?", ofertaInativa.ofertaId());
        jdbc.update("UPDATE cursos SET ativo = false WHERE id = ?", cursoInativo.cursoId());
        jdbc.update("UPDATE faculdades SET ativo = false WHERE id = ?", faculdadeInativa.faculdadeId());
        for (var fixture : new CatalogoCadastroFixture[]{ofertaInativa, cursoInativo, faculdadeInativa}) {
            jdbc.update("UPDATE pontos_embarque SET nome = ?, ativo = false WHERE id = ?",
                    "Terminal " + fixture.pontoId(), fixture.pontoId());
        }

        mvc.perform(get(OFERTAS).param("size", "1").param("somenteAtivos", "false"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.page.totalPages").value(2))
                .andExpect(jsonPath("$.content[0].id").value(a.ofertaId().toString()))
                .andExpect(jsonPath("$.content[0].cursoNome").value("Agronomia"))
                .andExpect(jsonPath("$.content[0].faculdadeNome").exists())
                .andExpect(jsonPath("$.content[0].modalidadeEnsino").value("PRESENCIAL"))
                .andExpect(jsonPath("$.content[0].ativo").doesNotExist());
        mvc.perform(get(OFERTAS).param("page", "1").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(z.ofertaId().toString()));
        mvc.perform(get(OFERTAS).param("faculdadeId", z.faculdadeId().toString())
                        .with(user("aluno").roles("ALUNO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(z.ofertaId().toString()));

        mvc.perform(get(PONTOS).param("nome", "terminal").param("size", "1")
                        .with(user("aluno").roles("ALUNO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].id").value(a.pontoId().toString()))
                .andExpect(jsonPath("$.content[0].nome").value("Terminal A"))
                .andExpect(jsonPath("$.content[0].ativo").doesNotExist());
        mvc.perform(get(PONTOS).param("page", "1").param("size", "1")
                        .with(user("aluno").roles("ALUNO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].id").value(z.pontoId().toString()));
        mvc.perform(get(PONTOS).param("nome", "terminal z").with(user("aluno").roles("ALUNO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(1));
    }
}
