package com.maragogi.maragobus.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class AcaoContaRepository {
    private final JdbcTemplate jdbc;
    private final Clock clock;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean admitirRecuperacao(byte[] identificador, byte[] ip) {
        // A linha de tempo é compartilhada entre instâncias e limitada pelo teto global.
        jdbc.queryForList("select 1 from pg_advisory_xact_lock(80722, 1)");
        var agora = clock.instant();
        jdbc.update("delete from tentativas_recuperacao_conta where instante <= ?",
                Timestamp.from(agora.minus(Duration.ofHours(1))));
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                with contagem as (
                    select count(*) as total,
                           count(*) filter (where ip = ?) as por_ip,
                           count(*) filter (where identificador = ?) as por_identificador
                    from tentativas_recuperacao_conta
                ), inserida as (
                    insert into tentativas_recuperacao_conta (identificador, ip, instante)
                    select ?, ?, ? from contagem where total < 300 and por_ip < 20
                    returning 1
                )
                select exists(select 1 from inserida) and por_identificador < 6 from contagem
                """, Boolean.class, ip, identificador, identificador, ip, Timestamp.from(agora)));
    }

    public int contarRecuperacoes(UUID usuario, Instant desde) {
        return jdbc.queryForObject("""
                select count(*) from tokens_acao_conta
                where usuario_id = ? and finalidade = 'RECUPERACAO_SENHA' and emitido_em > ?
                """, Integer.class, usuario, Timestamp.from(desde));
    }

    public void emitir(UUID id, byte[] hash, UUID usuario, String finalidade, String email,
                       Instant agora, Duration validade) {
        jdbc.update("""
                insert into tokens_acao_conta (id, hash, usuario_id, finalidade, destinatario, emitido_em, expira_em)
                values (?, ?, ?, ?, ?, ?, ?)
                """, id, hash, usuario, finalidade, email, Timestamp.from(agora), Timestamp.from(agora.plus(validade)));
    }

    public void revogar(UUID usuario, String finalidade, Instant agora) {
        jdbc.update("""
                update tokens_acao_conta set revogado_em = ?
                where usuario_id = ? and finalidade = ? and consumido_em is null and revogado_em is null
                """, Timestamp.from(agora), usuario, finalidade);
    }

    public Optional<UUID> titular(byte[] hash, String finalidade) {
        return jdbc.query("""
                select usuario_id from tokens_acao_conta where hash = ? and finalidade = ?
                """, (rs, i) -> rs.getObject(1, UUID.class), hash, finalidade).stream().findFirst();
    }

    public Optional<String> consumir(byte[] hash, UUID usuario, String finalidade, Instant agora) {
        return jdbc.query("""
                update tokens_acao_conta set consumido_em = ?
                where hash = ? and usuario_id = ? and finalidade = ?
                    and consumido_em is null and revogado_em is null and expira_em > ?
                returning destinatario
                """, (rs, i) -> rs.getString(1), Timestamp.from(agora), hash, usuario, finalidade,
                Timestamp.from(agora)).stream().findFirst();
    }

    public void bloquearDestino(String email) {
        jdbc.queryForList("select 1 from pg_advisory_xact_lock(80723, hashtext(?))", email);
    }

    public boolean destinoReservado(String email, UUID usuario, Instant agora) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select 1 from tokens_acao_conta where destinatario = ?
                    and usuario_id <> ? and finalidade = 'ALTERACAO_EMAIL'
                    and consumido_em is null and revogado_em is null and expira_em > ?)
                """, Boolean.class, email, usuario, Timestamp.from(agora)));
    }

    public boolean confirmarEmail(UUID usuario, String email, Instant agora) {
        return Boolean.TRUE.equals(jdbc.queryForObject("select confirmar_email_usuario(?, ?, ?)",
                Boolean.class, usuario, email, Timestamp.from(agora)));
    }
}
