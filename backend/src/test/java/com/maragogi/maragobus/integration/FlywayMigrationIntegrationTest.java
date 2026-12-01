package com.maragogi.maragobus.integration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;
import java.sql.DriverManager;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "spring.flyway.enabled=true",
        "spring.flyway.locations=classpath:db/migration",
        "spring.flyway.baseline-on-migrate=true",
        "spring.flyway.baseline-version=1.0",
        "spring.jpa.hibernate.ddl-auto=validate"
})
class FlywayMigrationIntegrationTest {

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine")
            .withDatabaseName("maragobus_flyway_test")
            .withUsername("test")
            .withPassword("test");

    static {
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void configurarDatasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    DataSource dataSource;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void deveMigrarBancoVazioValidarHibernateESerIdempotenteNoSegundoBoot() {
        Integer migracoesAplicadas = jdbc.queryForObject(
                "SELECT count(*) FROM flyway_schema_history WHERE success = true", Integer.class);
        assertNotNull(migracoesAplicadas);
        assertTrue(migracoesAplicadas >= 6);

        var resultado = Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .baselineOnMigrate(true)
                .baselineVersion("1.0")
                .load()
                .migrate();
        assertEquals(0, resultado.migrationsExecuted);
    }

    @Test
    void deveAplicarIndiceParcialDeReservasETriggersDeImutabilidade() {
        UUID alunoId = UUID.randomUUID();
        UUID pontoId = UUID.randomUUID();
        UUID reserva1 = UUID.randomUUID();
        UUID reserva2 = UUID.randomUUID();

        jdbc.update("""
                INSERT INTO usuarios (id, nome, cpf, telefone, endereco, email, senha, ativo, tipo_usuario)
                VALUES (?, 'Aluno Teste', '11122233344', '82999998888', 'Centro', 'flyway@aluno.edu.br', 'hash', true, 'ALUNO')
                """, alunoId);
        jdbc.update("""
                INSERT INTO pontos_embarque (id, nome, ativo) VALUES (?, 'Praça Central', true)
                """, pontoId);

        jdbc.update("""
                INSERT INTO reservas (id, aluno_id, ponto_embarque_id, data_utilizacao, data_hora_reserva, status_reserva)
                VALUES (?, ?, ?, DATE '2026-12-01', TIMESTAMP '2026-11-30 10:00:00', 'CONFIRMADA')
                """, reserva1, alunoId, pontoId);

        assertThrows(DataAccessException.class, () -> jdbc.update("""
                INSERT INTO reservas (id, aluno_id, ponto_embarque_id, data_utilizacao, data_hora_reserva, status_reserva)
                VALUES (?, ?, ?, DATE '2026-12-01', TIMESTAMP '2026-11-30 10:05:00', 'CONFIRMADA')
                """, reserva2, alunoId, pontoId));

        jdbc.update("""
                INSERT INTO reservas (id, aluno_id, ponto_embarque_id, data_utilizacao, data_hora_reserva, status_reserva)
                VALUES (?, ?, ?, DATE '2026-12-01', TIMESTAMP '2026-11-30 10:06:00', 'CANCELADA_PELO_ALUNO')
                """, reserva2, alunoId, pontoId);

        UUID eventoId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO eventos_reserva (id, reserva_id, aluno_id, tipo_evento, status_novo,
                    autor_nome_snapshot, data_hora_evento, data_utilizacao_snapshot)
                VALUES (?, ?, ?, 'CRIACAO', 'CONFIRMADA', 'Aluno Teste', TIMESTAMP '2026-11-30 10:00:00', DATE '2026-12-01')
                """, eventoId, reserva1, alunoId);

        assertThrows(DataAccessException.class, () ->
                jdbc.update("UPDATE eventos_reserva SET motivo = 'alterado' WHERE id = ?", eventoId));
        assertThrows(DataAccessException.class, () ->
                jdbc.update("DELETE FROM eventos_reserva WHERE id = ?", eventoId));
    }

    @Test
    void devePreservarSolicitacaoAnteriorSemPreencherDadosAcademicos() throws Exception {
        jdbc.execute("CREATE DATABASE maragobus_cadastro_legado_test");
        String url = POSTGRES.getJdbcUrl().replace("/maragobus_flyway_test", "/maragobus_cadastro_legado_test");
        var configuracao = Flyway.configure()
                .dataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration");
        configuracao.target("1.11").load().migrate();

        UUID id = UUID.randomUUID();
        try (var conn = DriverManager.getConnection(url, POSTGRES.getUsername(), POSTGRES.getPassword());
             var st = conn.prepareStatement("""
                     INSERT INTO solicitacoes_cadastro (id, nome, cpf, telefone, endereco, email, senha_hash,
                         status, expira_em, criado_em)
                     VALUES (?, 'Aluno Legado', '12345678901', '82999998888', 'Centro', 'cadastro@legado.test',
                         'hash', 'PENDENTE_VERIFICACAO_EMAIL', now() + interval '30 days', now())
                     """)) {
            st.setObject(1, id);
            st.executeUpdate();
        }

        assertEquals(1, configuracao.target("1.12").load().migrate().migrationsExecuted);
        try (var conn = DriverManager.getConnection(url, POSTGRES.getUsername(), POSTGRES.getPassword());
             var st = conn.prepareStatement("""
                     SELECT status, curso_ofertado_id, semestre_atual, ponto_embarque_padrao_id
                       FROM solicitacoes_cadastro WHERE id = ?
                     """)) {
            st.setObject(1, id);
            try (var resultado = st.executeQuery()) {
                assertTrue(resultado.next());
                assertEquals("PENDENTE_VERIFICACAO_EMAIL", resultado.getString("status"));
                assertNull(resultado.getObject("curso_ofertado_id"));
                assertNull(resultado.getObject("semestre_atual"));
                assertNull(resultado.getObject("ponto_embarque_padrao_id"));
            }
        }
    }

    @Test
    void deveMigrarBancoLegadoSanitizadoPreservandoDadosESemInventarDataFato() throws Exception {
        jdbc.execute("CREATE DATABASE maragobus_legado_test");
        String urlLegado = POSTGRES.getJdbcUrl().replace("maragobus_flyway_test", "maragobus_legado_test");

        UUID adminId = UUID.randomUUID();
        UUID motoristaId = UUID.randomUUID();
        UUID alunoId = UUID.randomUUID();
        UUID solicitacaoId = UUID.randomUUID();
        UUID advertenciaId = UUID.randomUUID();
        UUID suspensaoId = UUID.randomUUID();

        try (var conn = DriverManager.getConnection(urlLegado, POSTGRES.getUsername(), POSTGRES.getPassword())) {
            var schemaInicial = new String(getClass().getResourceAsStream("/db/migration/V1_0__schema_inicial.sql").readAllBytes());
            try (var st = conn.createStatement()) {
                st.execute(schemaInicial);
                st.execute("""
                        INSERT INTO usuarios (id, nome, cpf, telefone, endereco, email, senha, ativo, tipo_usuario) VALUES
                        ('%s', 'Admin Legado', '11111111111', '82911111111', 'Centro', 'admin@legado.com', 'hash', true, 'ADMIN'),
                        ('%s', 'Motorista Legado', '22222222222', '82922222222', 'Centro', 'mot@legado.com', 'hash', true, 'MOTORISTA'),
                        ('%s', 'Aluno Legado', '33333333333', '82933333333', 'Centro', 'aluno@legado.com', 'hash', true, 'ALUNO')
                        """.formatted(adminId, motoristaId, alunoId));
                st.execute("""
                        INSERT INTO solicitacoes_advertencia (id, aluno_id, motorista_solicitante_id, descricao,
                            data_hora_solicitacao, status, administrador_responsavel_id, data_hora_analise)
                        VALUES ('%s', '%s', '%s', 'Relato legado', TIMESTAMP '2026-01-10 08:00:00', 'APROVADA', '%s', TIMESTAMP '2026-01-10 09:00:00')
                        """.formatted(solicitacaoId, alunoId, motoristaId, adminId));
                st.execute("""
                        INSERT INTO advertencias (id, solicitacao_advertencia_id) VALUES ('%s', '%s')
                        """.formatted(advertenciaId, solicitacaoId));
                st.execute("""
                        INSERT INTO suspensoes (id, advertencia_origem_id, duracao, data_inicio, data_fim,
                            administrador_responsavel_id, data_hora_aplicacao)
                        VALUES ('%s', '%s', 'QUINZE_DIAS', DATE '2026-01-11', DATE '2026-01-25', '%s', TIMESTAMP '2026-01-10 09:00:00')
                        """.formatted(suspensaoId, advertenciaId, adminId));
            }
        }

        var resultado = Flyway.configure()
                .dataSource(urlLegado, POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .baselineOnMigrate(true)
                .baselineVersion("1.0")
                .load()
                .migrate();

        assertEquals(13, resultado.migrationsExecuted);

        try (var conn = DriverManager.getConnection(urlLegado, POSTGRES.getUsername(), POSTGRES.getPassword());
             var st = conn.createStatement()) {
            try (var rs = st.executeQuery("SELECT descricao, data_fato FROM solicitacoes_advertencia WHERE id = '" + solicitacaoId + "'")) {
                assertTrue(rs.next());
                assertEquals("Relato legado", rs.getString("descricao"));
                assertNull(rs.getDate("data_fato"));
            }
            try (var rs = st.executeQuery("SELECT status FROM suspensoes WHERE id = '" + suspensaoId + "'")) {
                assertTrue(rs.next());
                assertEquals("APLICADA", rs.getString("status"));
            }
            try (var rs = st.executeQuery("SELECT suspensao_id FROM advertencias WHERE id = '" + advertenciaId + "'")) {
                assertTrue(rs.next());
                assertEquals(suspensaoId.toString(), rs.getString("suspensao_id"));
            }
        }
    }
}
