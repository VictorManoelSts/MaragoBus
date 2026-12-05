package com.maragogi.maragobus.config;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.*;

class ReservasRestricoesPostgresConfigTest {

    private static final String PROPRIEDADE = "maragobus.reservas.instalar-restricoes";

    private final DataSource dataSource = mock(DataSource.class);
    private final ApplicationContextRunner contexto = new ApplicationContextRunner()
            .withUserConfiguration(ReservasRestricoesPostgresConfig.class)
            .withBean(DataSource.class, () -> dataSource)
            .withBean(JdbcTemplate.class, () -> new JdbcTemplate(dataSource));

    @ParameterizedTest
    @CsvSource({"ausente,ausente", "ausente,false", "false,false", "true,ausente", "true,true"})
    void deveManterRunnerAusenteSemAsDuasCondicoes(String instalar, String flyway) {
        var configuracao = contexto.withPropertyValues("maragobus.eventos-reserva.instalar-gatilho=true");
        if (!instalar.equals("ausente")) {
            configuracao = configuracao.withPropertyValues(PROPRIEDADE + "=" + instalar);
        }
        if (!flyway.equals("ausente")) {
            configuracao = configuracao.withPropertyValues("spring.flyway.enabled=" + flyway);
        }
        configuracao.run(ctx -> {
            assertThat(ctx).doesNotHaveBean(ApplicationRunner.class);
            verifyNoInteractions(dataSource);
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void deveExecutarTodoODdlNaMesmaTransacao(boolean falhaNoIndice) throws Exception {
        var conexao = mock(Connection.class);
        var metadados = mock(DatabaseMetaData.class);
        var comando = mock(Statement.class);
        when(dataSource.getConnection()).thenReturn(conexao);
        when(conexao.getAutoCommit()).thenReturn(true);
        when(conexao.getMetaData()).thenReturn(metadados);
        when(conexao.createStatement()).thenReturn(comando);
        when(metadados.getDatabaseProductName()).thenReturn("PostgreSQL");
        var falha = new SQLException("duplicata", "23505");
        if (falhaNoIndice) {
            when(comando.execute(startsWith("create unique index"))).thenThrow(falha);
        }

        contexto.withPropertyValues(PROPRIEDADE + "=true", "spring.flyway.enabled=false").run(ctx -> {
            assertThat(ctx).hasSingleBean(ApplicationRunner.class);
            var runner = ctx.getBean(ApplicationRunner.class);
            if (falhaNoIndice) {
                assertThatThrownBy(() -> runner.run(null))
                        .isInstanceOf(DuplicateKeyException.class).hasRootCause(falha);
            } else {
                runner.run(null);
            }

            var ordem = inOrder(conexao, comando);
            ordem.verify(conexao).setAutoCommit(false);
            ordem.verify(conexao).getMetaData();
            ordem.verify(comando).execute(startsWith("do $$"));
            ordem.verify(comando).execute(argThat(sql -> Objects.nonNull(sql)
                    && sql.startsWith("create unique index if not exists uk_reservas_aluno_data_confirmada")
                    && sql.contains("on reservas (aluno_id, data_utilizacao)")
                    && sql.contains("where status_reserva = 'CONFIRMADA'")));
            if (falhaNoIndice) {
                ordem.verify(conexao).rollback();
                verify(conexao, never()).commit();
            } else {
                ordem.verify(conexao).commit();
                verify(conexao, never()).rollback();
            }
            verify(dataSource).getConnection();
        });
    }
}
