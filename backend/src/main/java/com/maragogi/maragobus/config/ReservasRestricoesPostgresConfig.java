package com.maragogi.maragobus.config;

import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;

@Configuration
@ConditionalOnProperty(name = "maragobus.reservas.instalar-restricoes", havingValue = "true")
public class ReservasRestricoesPostgresConfig {

    // A migration V1_5 instala as restrições nos ambientes gerenciados pelo Flyway.
    @Bean
    @ConditionalOnProperty(name = "spring.flyway.enabled", havingValue = "false")
    ApplicationRunner garantirIndiceUnicoReservasConfirmadas(DataSource dataSource, JdbcTemplate jdbc) {
        var transacao = new TransactionTemplate(new JdbcTransactionManager(dataSource));
        return args -> transacao.executeWithoutResult(status -> {
            boolean postgres = Boolean.TRUE.equals(jdbc.execute((ConnectionCallback<Boolean>) conexao ->
                    "PostgreSQL".equalsIgnoreCase(conexao.getMetaData().getDatabaseProductName())));
            if (postgres) {
                jdbc.execute("""
                        do $$
                        begin
                            if exists (
                                select 1 from pg_constraint
                                where conrelid = 'reservas'::regclass
                                  and conname = 'reservas_status_reserva_check'
                                  and pg_get_constraintdef(oid) not like '%CANCELADA_POR_DESATIVACAO%'
                            ) then
                                alter table reservas
                                    drop constraint reservas_status_reserva_check,
                                    add constraint reservas_status_reserva_check check (
                                        status_reserva in ('CONFIRMADA', 'CANCELADA_PELO_ALUNO',
                                            'CANCELADA_POR_SUSPENSAO', 'CANCELADA_SEM_FUNCIONAMENTO',
                                            'CANCELADA_POR_PONTO_INATIVO', 'CANCELADA_POR_DESATIVACAO'));
                            end if;
                        end $$;
                        """);
                jdbc.execute("""
                        create unique index if not exists uk_reservas_aluno_data_confirmada
                        on reservas (aluno_id, data_utilizacao)
                        where status_reserva = 'CONFIRMADA'
                        """);
            }
        });
    }
}
