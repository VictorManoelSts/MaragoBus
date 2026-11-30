package com.maragogi.maragobus.repository;

import com.maragogi.maragobus.entity.RefreshToken;
import com.maragogi.maragobus.entity.SessaoAutenticada;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class SessaoAutenticadaRepository {
    private final JdbcClient jdbc;

    public void criar(SessaoAutenticada sessao) {
        jdbc.sql("insert into sessoes_autenticadas (id, usuario_id, emitida_em, expira_em) values (?, ?, ?, ?)")
                .params(sessao.id(), sessao.usuarioId(), data(sessao.emitidaEm()), data(sessao.expiraEm())).update();
    }

    public Optional<SessaoAutenticada> buscar(UUID id, UUID usuarioId) {
        return jdbc.sql("select * from sessoes_autenticadas where id = ? and usuario_id = ?")
                .params(id, usuarioId).query((rs, linha) -> sessao(rs)).optional();
    }

    public Optional<UUID> usuarioDoToken(byte[] hash) {
        return jdbc.sql("""
                select s.usuario_id from refresh_tokens t
                join sessoes_autenticadas s on s.id = t.sessao_id where t.hash = ?
                """).param(hash).query(UUID.class).optional();
    }

    public RefreshToken buscarToken(byte[] hash) {
        return jdbc.sql("""
                select s.*, t.consumido_em from refresh_tokens t
                join sessoes_autenticadas s on s.id = t.sessao_id where t.hash = ?
                """).param(hash).query((rs, linha) -> new RefreshToken(sessao(rs), instante(rs, "consumido_em")))
                .single();
    }

    public void emitir(byte[] hash, UUID sessaoId, Instant agora) {
        jdbc.sql("insert into refresh_tokens (hash, sessao_id, emitido_em) values (?, ?, ?)")
                .params(hash, sessaoId, data(agora)).update();
    }

    public void consumir(byte[] hash, Instant agora) {
        jdbc.sql("update refresh_tokens set consumido_em = ? where hash = ? and consumido_em is null")
                .params(data(agora), hash).update();
    }

    public void revogar(UUID sessaoId, UUID usuarioId, Instant agora, String motivo) {
        jdbc.sql("""
                update sessoes_autenticadas set revogada_em = ?, motivo_revogacao = ?
                where id = ? and usuario_id = ? and revogada_em is null
                """).params(data(agora), motivo, sessaoId, usuarioId).update();
    }

    public void revogarTodas(UUID usuarioId, Instant agora) {
        revogarTodas(usuarioId, agora, "LOGOUT_ALL");
    }

    public void revogarTodas(UUID usuarioId, Instant agora, String motivo) {
        jdbc.sql("""
                update sessoes_autenticadas set revogada_em = ?, motivo_revogacao = ?
                where usuario_id = ? and revogada_em is null
                """).params(data(agora), motivo, usuarioId).update();
    }

    private static SessaoAutenticada sessao(ResultSet rs) throws SQLException {
        return new SessaoAutenticada(rs.getObject("id", UUID.class), rs.getObject("usuario_id", UUID.class),
                instante(rs, "emitida_em"), instante(rs, "expira_em"), instante(rs, "revogada_em"));
    }

    private static Instant instante(ResultSet rs, String coluna) throws SQLException {
        var data = rs.getObject(coluna, OffsetDateTime.class);
        return data == null ? null : data.toInstant();
    }

    private static OffsetDateTime data(Instant instante) {
        return instante.atOffset(ZoneOffset.UTC);
    }
}
