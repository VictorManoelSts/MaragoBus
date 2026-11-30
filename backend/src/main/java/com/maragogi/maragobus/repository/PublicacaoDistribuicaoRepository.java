package com.maragogi.maragobus.repository;

import com.maragogi.maragobus.dto.distribuicao.ItemDistribuicaoResponse;
import com.maragogi.maragobus.dto.distribuicao.PublicacaoDistribuicaoResponse;
import com.maragogi.maragobus.enums.EstadoOperacionalDistribuicao;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Repository
public class PublicacaoDistribuicaoRepository {
    private final JdbcClient jdbc;

    public PublicacaoDistribuicaoRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public boolean bloquearMotoristasAtivos(Set<UUID> ids) {
        return jdbc.sql("""
                select id from usuarios
                where id in (:ids) and ativo and tipo_usuario = 'MOTORISTA'
                order by id for share
                """).param("ids", ids).query(UUID.class).list().size() == ids.size();
    }

    public record Cobertura(long revisaoOperacional, Set<UUID> faculdades, boolean reservaSemFaculdade) {}

    public Cobertura consultarCobertura(LocalDate data) {
        // A cobertura e a revisão precisam enxergar as mesmas transações de reserva.
        return jdbc.sql("""
                select r.revisao, f.faculdade_id_snapshot, f.tem_reserva
                from (
                    select count(*) as revisao from revisoes_operacionais_distribuicao
                    where data_utilizacao = :data
                ) r
                left join (
                    select distinct faculdade_id_snapshot, true as tem_reserva from reservas
                    where data_utilizacao = :data and status_reserva = 'CONFIRMADA'
                ) f on true
                """).param("data", data).query(rs -> {
            rs.next();
            long revisao = rs.getLong("revisao");
            Set<UUID> faculdades = new HashSet<>();
            boolean reservaSemFaculdade = false;
            do {
                if (rs.getBoolean("tem_reserva")) {
                    UUID faculdade = rs.getObject("faculdade_id_snapshot", UUID.class);
                    if (faculdade == null) {
                        reservaSemFaculdade = true;
                    } else {
                        faculdades.add(faculdade);
                    }
                }
            } while (rs.next());
            return new Cobertura(revisao, Set.copyOf(faculdades), reservaSemFaculdade);
        });
    }

    public void registrar(UUID distribuicaoId, UUID autorId, String autorNome,
                          LocalDateTime publicadaEm, long revisaoOperacional) {
        jdbc.sql("""
                insert into publicacoes_distribuicao_transporte
                    (distribuicao_id, numero_versao, autor_id, autor_nome, publicada_em,
                     atribuicoes, revisao_operacional)
                values (:id, (
                    select coalesce(max(numero_versao), 0) + 1
                    from publicacoes_distribuicao_transporte where distribuicao_id = :id
                ), :autorId, :autorNome, :publicadaEm, (
                    select coalesce(jsonb_agg(jsonb_build_object(
                        'faculdade_id', f.id, 'faculdade_nome', f.nome,
                        'motorista_id', m.id, 'motorista_nome', m.nome)
                        order by f.nome, f.id), '[]'::jsonb)
                    from itens_distribuicao_transporte i
                    join faculdades f on f.id = i.faculdade_id
                    join usuarios m on m.id = i.motorista_id
                    where i.distribuicao_id = :id
                ), :revisao)
                """).param("id", distribuicaoId).param("autorId", autorId)
                .param("autorNome", autorNome).param("publicadaEm", publicadaEm)
                .param("revisao", revisaoOperacional).update();
    }

    public Optional<PublicacaoDistribuicaoResponse> buscarUltima(LocalDate data) {
        return jdbc.sql("""
                select p.numero_versao, p.autor_id, p.autor_nome, p.publicada_em,
                       coalesce(p.revisao_operacional = (
                           select count(*) from revisoes_operacionais_distribuicao r
                           where r.data_utilizacao = d.data_utilizacao
                       ), false) as atualizada,
                       i.faculdade_id, i.faculdade_nome, i.motorista_id, i.motorista_nome
                from distribuicoes_transporte d
                join lateral (
                    select * from publicacoes_distribuicao_transporte
                    where distribuicao_id = d.id order by numero_versao desc limit 1
                ) p on true
                left join lateral jsonb_to_recordset(p.atribuicoes) as i(
                    faculdade_id uuid, faculdade_nome text, motorista_id uuid, motorista_nome text
                ) on true
                where d.data_utilizacao = :data
                order by i.faculdade_nome, i.faculdade_id
                """).param("data", data).query(rs -> {
            if (!rs.next()) {
                return Optional.empty();
            }
            int versao = rs.getInt("numero_versao");
            UUID autor = rs.getObject("autor_id", UUID.class);
            String nome = rs.getString("autor_nome");
            LocalDateTime publicadaEm = rs.getObject("publicada_em", LocalDateTime.class);
            var estado = rs.getBoolean("atualizada")
                    ? EstadoOperacionalDistribuicao.ATUALIZADA : EstadoOperacionalDistribuicao.DESATUALIZADA;
            var itens = new ArrayList<ItemDistribuicaoResponse>();
            do {
                UUID faculdade = rs.getObject("faculdade_id", UUID.class);
                if (faculdade != null) {
                    itens.add(new ItemDistribuicaoResponse(faculdade, rs.getString("faculdade_nome"),
                            rs.getObject("motorista_id", UUID.class), rs.getString("motorista_nome")));
                }
            } while (rs.next());
            return Optional.of(new PublicacaoDistribuicaoResponse(versao, autor, nome, publicadaEm, itens, estado));
        });
    }
}
