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
@ConditionalOnProperty(name = "maragobus.eventos-reserva.instalar-gatilho", havingValue = "true")
public class EventosReservaImutabilidadePostgresConfig {

    @Bean
    @ConditionalOnProperty(name = "spring.flyway.enabled", havingValue = "false")
    ApplicationRunner garantirImutabilidadeEventosReserva(DataSource dataSource, JdbcTemplate jdbc) {
        var transacao = new TransactionTemplate(new JdbcTransactionManager(dataSource));
        return args -> transacao.executeWithoutResult(status -> {
            boolean postgres = Boolean.TRUE.equals(jdbc.execute((ConnectionCallback<Boolean>) conexao ->
                    "PostgreSQL".equalsIgnoreCase(conexao.getMetaData().getDatabaseProductName())));
            if (postgres) {
                jdbc.execute("""
                        do $$
                        declare
                            coluna text;
                        begin
                            if exists (
                                select 1 from pg_constraint
                                where conrelid = 'eventos_reserva'::regclass
                                  and conname = 'eventos_reserva_tipo_evento_check'
                                  and pg_get_constraintdef(oid) not like '%CANCELAMENTO_POR_DESATIVACAO%'
                            ) then
                                alter table eventos_reserva
                                    drop constraint eventos_reserva_tipo_evento_check,
                                    add constraint eventos_reserva_tipo_evento_check check (
                                        tipo_evento in ('CRIACAO', 'ALTERACAO_PONTO_EMBARQUE',
                                            'CANCELAMENTO_PELO_ALUNO', 'CANCELAMENTO_POR_SUSPENSAO',
                                            'CANCELAMENTO_SEM_FUNCIONAMENTO', 'CANCELAMENTO_POR_PONTO_INATIVO',
                                            'CANCELAMENTO_POR_DESATIVACAO')
                                    );
                            end if;
                            foreach coluna in array array['status_anterior', 'status_novo'] loop
                                if exists (
                                    select 1 from pg_constraint
                                    where conrelid = 'eventos_reserva'::regclass
                                      and conname = 'eventos_reserva_' || coluna || '_check'
                                      and pg_get_constraintdef(oid) not like '%CANCELADA_POR_DESATIVACAO%'
                                ) then
                                    execute format(
                                        'alter table eventos_reserva drop constraint %1$I,
                                         add constraint %1$I check (%2$I in (
                                             ''CONFIRMADA'', ''CANCELADA_PELO_ALUNO'', ''CANCELADA_POR_SUSPENSAO'',
                                             ''CANCELADA_SEM_FUNCIONAMENTO'', ''CANCELADA_POR_PONTO_INATIVO'',
                                             ''CANCELADA_POR_DESATIVACAO''))',
                                        'eventos_reserva_' || coluna || '_check', coluna);
                                end if;
                            end loop;
                            alter table eventos_reserva
                                alter column autor_id drop not null,
                                alter column autor_tipo_snapshot drop not null;
                        end $$;
                        """);
                jdbc.execute("""
                        create or replace function impedir_mutacao_eventos_reserva()
                        returns trigger as $$
                        begin
                            raise exception 'Eventos de reserva são imutáveis e não podem ser alterados ou excluídos.';
                        end;
                        $$ language plpgsql
                        """);
                jdbc.execute("drop trigger if exists trg_eventos_reserva_imutavel on eventos_reserva");
                jdbc.execute("""
                        create trigger trg_eventos_reserva_imutavel
                        before update or delete on eventos_reserva
                        for each row execute function impedir_mutacao_eventos_reserva()
                        """);
            }
        });
    }
}
