package com.maragogi.maragobus.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

class EventosReservaImutabilidadePostgresConfigTest {

    private static final String ATIVAR = "maragobus.eventos-reserva.instalar-gatilho=true";

    private final DataSource dataSource = mock(DataSource.class);
    private final ApplicationContextRunner contexto = new ApplicationContextRunner()
            .withUserConfiguration(EventosReservaImutabilidadePostgresConfig.class)
            .withBean(DataSource.class, () -> dataSource)
            .withBean(JdbcTemplate.class, () -> new JdbcTemplate(dataSource));

    @Test
    void deveDesabilitarRunnerPorPadraoMesmoSemFlyway() {
        contexto.withPropertyValues("spring.flyway.enabled=false").run(ctx -> {
            assertThat(ctx).doesNotHaveBean(ApplicationRunner.class);
            verifyNoInteractions(dataSource);
        });
    }

    @Test
    void deveImpedirDdlComFlywayMesmoComAtivacaoExplicita() {
        contexto.withPropertyValues("spring.flyway.enabled=true", ATIVAR).run(ctx -> {
            assertThat(ctx).doesNotHaveBean(ApplicationRunner.class);
            verifyNoInteractions(dataSource);
        });
    }

    @Test
    void deveImpedirDdlQuandoFlywayPermaneceNoPadrao() {
        contexto.withPropertyValues(ATIVAR).run(ctx -> {
            assertThat(ctx).doesNotHaveBean(ApplicationRunner.class);
            verifyNoInteractions(dataSource);
        });
    }

    @Test
    void deveReverterTransacaoQuandoCriacaoDoGatilhoFalha() throws Exception {
        var conexao = mock(Connection.class);
        var metadados = mock(DatabaseMetaData.class);
        var comando = mock(Statement.class);
        when(dataSource.getConnection()).thenReturn(conexao);
        when(conexao.getAutoCommit()).thenReturn(true);
        when(conexao.getMetaData()).thenReturn(metadados);
        when(conexao.createStatement()).thenReturn(comando);
        when(metadados.getDatabaseProductName()).thenReturn("PostgreSQL");
        var falha = new IllegalStateException("falha simulada na criação");
        when(comando.execute(argThat(sql -> sql.startsWith("create trigger trg_eventos_reserva_imutavel"))))
                .thenThrow(falha);

        contexto.withPropertyValues("spring.flyway.enabled=false", ATIVAR).run(ctx -> {
            assertThatThrownBy(() -> ctx.getBean(ApplicationRunner.class).run(mock(ApplicationArguments.class)))
                    .isSameAs(falha);

            var ordem = inOrder(conexao, comando);
            ordem.verify(conexao).setAutoCommit(false);
            ordem.verify(comando).execute(argThat(sql -> sql.startsWith("do $$")));
            ordem.verify(comando).execute(argThat(sql -> sql.startsWith("create or replace function")));
            ordem.verify(comando).execute("drop trigger if exists trg_eventos_reserva_imutavel on eventos_reserva");
            ordem.verify(comando).execute(argThat(sql -> sql.startsWith("create trigger")));
            ordem.verify(conexao).rollback();
            verify(conexao, never()).commit();
            verify(dataSource).getConnection();
        });
    }
}
