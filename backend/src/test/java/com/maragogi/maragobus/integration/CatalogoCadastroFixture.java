package com.maragogi.maragobus.integration;

import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

record CatalogoCadastroFixture(UUID cursoId, UUID faculdadeId, UUID ofertaId, UUID pontoId) {

    static CatalogoCadastroFixture criar(JdbcTemplate jdbc) {
        var catalogo = new CatalogoCadastroFixture(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        jdbc.update("INSERT INTO cursos (id, nome, ativo) VALUES (?, ?, true)", catalogo.cursoId(), "Curso " + catalogo.cursoId());
        jdbc.update("INSERT INTO faculdades (id, nome, ativo) VALUES (?, ?, true)",
                catalogo.faculdadeId(), "Faculdade " + catalogo.faculdadeId());
        jdbc.update("INSERT INTO cursos_ofertados (id, curso_id, faculdade_id, modalidade_ensino, ativo) VALUES (?, ?, ?, ?, true)",
                catalogo.ofertaId(), catalogo.cursoId(), catalogo.faculdadeId(), "PRESENCIAL");
        jdbc.update("INSERT INTO pontos_embarque (id, nome, ativo) VALUES (?, ?, true)", catalogo.pontoId(), "Ponto " + catalogo.pontoId());
        return catalogo;
    }
}
