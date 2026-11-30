-- Alterações inserem linhas independentes, inclusive quando uma transação
-- afeta várias datas. A revisão é a contagem visível à consulta de cobertura.
create table revisoes_operacionais_distribuicao (
    id bigint generated always as identity primary key,
    data_utilizacao date not null
);

create index revisoes_operacionais_distribuicao_data_idx
    on revisoes_operacionais_distribuicao (data_utilizacao);

create table publicacoes_distribuicao_transporte (
    distribuicao_id uuid not null references distribuicoes_transporte(id),
    numero_versao integer not null,
    autor_id uuid not null references usuarios(id),
    autor_nome text not null,
    publicada_em timestamp not null,
    atribuicoes jsonb not null,
    revisao_operacional bigint,
    primary key (distribuicao_id, numero_versao)
);

-- A revisão operacional original não era registrada. Publicações legadas
-- ficam pendentes. Os itens só são recuperáveis se o rascunho não foi reaberto.
insert into publicacoes_distribuicao_transporte
    (distribuicao_id, numero_versao, autor_id, autor_nome, publicada_em, atribuicoes)
select d.id, 1, u.id, u.nome, d.data_hora_publicacao,
    case when d.status = 'PUBLICADA' then coalesce((
        select jsonb_agg(jsonb_build_object(
            'faculdade_id', f.id, 'faculdade_nome', f.nome,
            'motorista_id', m.id, 'motorista_nome', m.nome) order by f.nome, f.id)
        from itens_distribuicao_transporte i
        join faculdades f on f.id = i.faculdade_id
        join usuarios m on m.id = i.motorista_id
        where i.distribuicao_id = d.id
    ), '[]'::jsonb) else '[]'::jsonb end
from distribuicoes_transporte d
join usuarios u on u.id = d.publicado_por_id
where d.data_hora_publicacao is not null;

alter table historico_distribuicoes_transporte
    drop constraint if exists historico_distribuicoes_transporte_acao_check,
    add constraint historico_distribuicoes_transporte_acao_check
        check (acao in ('CRIACAO', 'EDICAO', 'PUBLICACAO', 'REABERTURA', 'TRANSFERENCIA'));

create function impedir_mutacao_publicacao_distribuicao() returns trigger
language plpgsql as $$
begin
    raise exception 'Publicações de distribuição são imutáveis';
end;
$$;

create trigger publicacao_distribuicao_imutavel
before update or delete on publicacoes_distribuicao_transporte
for each row execute function impedir_mutacao_publicacao_distribuicao();

create function incrementar_revisao_operacional_distribuicao(data date) returns void
language sql as $$
    insert into revisoes_operacionais_distribuicao (data_utilizacao) values (data);
$$;

create function invalidar_distribuicao_por_reserva() returns trigger
language plpgsql as $$
declare
    data_anterior date;
    data_nova date;
    data_afetada date;
begin
    if tg_op = 'UPDATE' and
        (old.data_utilizacao, old.status_reserva, old.aluno_id, old.ponto_embarque_id,
         old.ponto_embarque_nome_snapshot, old.faculdade_id_snapshot)
        is not distinct from
        (new.data_utilizacao, new.status_reserva, new.aluno_id, new.ponto_embarque_id,
         new.ponto_embarque_nome_snapshot, new.faculdade_id_snapshot) then
        return null;
    end if;
    if tg_op <> 'INSERT' and old.status_reserva = 'CONFIRMADA' then
        data_anterior := old.data_utilizacao;
    end if;
    if tg_op <> 'DELETE' and new.status_reserva = 'CONFIRMADA' then
        data_nova := new.data_utilizacao;
    end if;
    for data_afetada in select distinct d from unnest(array[data_anterior, data_nova]) d
        where d is not null order by d loop
        perform incrementar_revisao_operacional_distribuicao(data_afetada);
    end loop;
    return null;
end;
$$;

create trigger reserva_revalidar_distribuicao
after insert or update or delete on reservas
for each row execute function invalidar_distribuicao_por_reserva();

create function invalidar_distribuicao_por_motorista() returns trigger
language plpgsql as $$
declare
    data_afetada date;
begin
    for data_afetada in
        select d.data_utilizacao
        from distribuicoes_transporte d
        join lateral (
            select p.atribuicoes from publicacoes_distribuicao_transporte p
            where p.distribuicao_id = d.id order by p.numero_versao desc limit 1
        ) ultima on true
        where ultima.atribuicoes @> jsonb_build_array(jsonb_build_object('motorista_id', old.id))
        order by d.data_utilizacao
    loop
        perform incrementar_revisao_operacional_distribuicao(data_afetada);
    end loop;
    return null;
end;
$$;

create trigger motorista_revalidar_distribuicao
after update of ativo, tipo_usuario on usuarios
for each row when (old.ativo and old.tipo_usuario = 'MOTORISTA'
                   and (not new.ativo or new.tipo_usuario <> 'MOTORISTA'))
execute function invalidar_distribuicao_por_motorista();
