-- 1. Restrições e índice único parcial de reservas confirmadas
ALTER TABLE reservas
DROP CONSTRAINT IF EXISTS reservas_status_reserva_check,
    ADD CONSTRAINT reservas_status_reserva_check CHECK (
        status_reserva IN (
            'CONFIRMADA', 'CANCELADA_PELO_ALUNO', 'CANCELADA_POR_SUSPENSAO',
            'CANCELADA_SEM_FUNCIONAMENTO', 'CANCELADA_POR_PONTO_INATIVO',
            'CANCELADA_POR_DESATIVACAO'
        )
    );

CREATE UNIQUE INDEX IF NOT EXISTS uk_reservas_aluno_data_confirmada
    ON reservas (aluno_id, data_utilizacao)
    WHERE status_reserva = 'CONFIRMADA';

-- 2. Restrições e imutabilidade append-only de eventos_reserva
ALTER TABLE eventos_reserva
DROP CONSTRAINT IF EXISTS eventos_reserva_tipo_evento_check,
    ADD CONSTRAINT eventos_reserva_tipo_evento_check CHECK (
        tipo_evento IN (
            'CRIACAO', 'ALTERACAO_PONTO_EMBARQUE',
            'CANCELAMENTO_PELO_ALUNO', 'CANCELAMENTO_POR_SUSPENSAO',
            'CANCELAMENTO_SEM_FUNCIONAMENTO', 'CANCELAMENTO_POR_PONTO_INATIVO',
            'CANCELAMENTO_POR_DESATIVACAO'
        )
    ),
    DROP CONSTRAINT IF EXISTS eventos_reserva_status_anterior_check,
    ADD CONSTRAINT eventos_reserva_status_anterior_check CHECK (
        status_anterior IS NULL OR status_anterior IN (
            'CONFIRMADA', 'CANCELADA_PELO_ALUNO', 'CANCELADA_POR_SUSPENSAO',
            'CANCELADA_SEM_FUNCIONAMENTO', 'CANCELADA_POR_PONTO_INATIVO',
            'CANCELADA_POR_DESATIVACAO'
        )
    ),
    DROP CONSTRAINT IF EXISTS eventos_reserva_status_novo_check,
    ADD CONSTRAINT eventos_reserva_status_novo_check CHECK (
        status_novo IN (
            'CONFIRMADA', 'CANCELADA_PELO_ALUNO', 'CANCELADA_POR_SUSPENSAO',
            'CANCELADA_SEM_FUNCIONAMENTO', 'CANCELADA_POR_PONTO_INATIVO',
            'CANCELADA_POR_DESATIVACAO'
        )
    ),
    ALTER COLUMN autor_id DROP NOT NULL,
    ALTER COLUMN autor_tipo_snapshot DROP NOT NULL;

CREATE OR REPLACE FUNCTION impedir_mutacao_eventos_reserva()
RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION 'Eventos de reserva são imutáveis e não podem ser alterados ou excluídos.';
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_eventos_reserva_imutavel ON eventos_reserva;
CREATE TRIGGER trg_eventos_reserva_imutavel
    BEFORE UPDATE OR DELETE ON eventos_reserva
    FOR EACH ROW EXECUTE FUNCTION impedir_mutacao_eventos_reserva();

-- 3. Publicações imutáveis e revisões operacionais da distribuição de transporte
CREATE TABLE IF NOT EXISTS revisoes_operacionais_distribuicao (
                                                                  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
                                                                  data_utilizacao DATE NOT NULL
);

CREATE INDEX IF NOT EXISTS revisoes_operacionais_distribuicao_data_idx
    ON revisoes_operacionais_distribuicao (data_utilizacao);

CREATE TABLE IF NOT EXISTS publicacoes_distribuicao_transporte (
                                                                   distribuicao_id UUID NOT NULL REFERENCES distribuicoes_transporte(id),
    numero_versao INTEGER NOT NULL,
    autor_id UUID NOT NULL REFERENCES usuarios(id),
    autor_nome TEXT NOT NULL,
    publicada_em TIMESTAMP NOT NULL,
    atribuicoes JSONB NOT NULL,
    revisao_operacional BIGINT,
    PRIMARY KEY (distribuicao_id, numero_versao)
    );

INSERT INTO publicacoes_distribuicao_transporte
(distribuicao_id, numero_versao, autor_id, autor_nome, publicada_em, atribuicoes)
SELECT d.id, 1, u.id, u.nome, d.data_hora_publicacao,
       CASE WHEN d.status = 'PUBLICADA' THEN COALESCE((
                                                          SELECT jsonb_agg(jsonb_build_object(
                                                                                   'faculdade_id', f.id, 'faculdade_nome', f.nome,
                                                                                   'motorista_id', m.id, 'motorista_nome', m.nome) ORDER BY f.nome, f.id)
                                                          FROM itens_distribuicao_transporte i
                                                                   JOIN faculdades f ON f.id = i.faculdade_id
                                                                   JOIN usuarios m ON m.id = i.motorista_id
                                                          WHERE i.distribuicao_id = d.id
                                                      ), '[]'::jsonb) ELSE '[]'::jsonb END
FROM distribuicoes_transporte d
         JOIN usuarios u ON u.id = d.publicado_por_id
WHERE d.data_hora_publicacao IS NOT NULL
    ON CONFLICT (distribuicao_id, numero_versao) DO NOTHING;

ALTER TABLE historico_distribuicoes_transporte
DROP CONSTRAINT IF EXISTS historico_distribuicoes_transporte_acao_check,
    ADD CONSTRAINT historico_distribuicoes_transporte_acao_check
        CHECK (acao IN ('CRIACAO', 'EDICAO', 'PUBLICACAO', 'REABERTURA', 'TRANSFERENCIA'));

CREATE OR REPLACE FUNCTION impedir_mutacao_publicacao_distribuicao() RETURNS TRIGGER
LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Publicações de distribuição são imutáveis';
END;
$$;

DROP TRIGGER IF EXISTS publicacao_distribuicao_imutavel ON publicacoes_distribuicao_transporte;
CREATE TRIGGER publicacao_distribuicao_imutavel
    BEFORE UPDATE OR DELETE ON publicacoes_distribuicao_transporte
    FOR EACH ROW EXECUTE FUNCTION impedir_mutacao_publicacao_distribuicao();

CREATE OR REPLACE FUNCTION incrementar_revisao_operacional_distribuicao(data DATE) RETURNS VOID
LANGUAGE sql AS $$
    INSERT INTO revisoes_operacionais_distribuicao (data_utilizacao) VALUES (data);
$$;

CREATE OR REPLACE FUNCTION invalidar_distribuicao_por_reserva() RETURNS TRIGGER
LANGUAGE plpgsql AS $$
DECLARE
data_anterior DATE;
    data_nova DATE;
    data_afetada DATE;
BEGIN
    IF tg_op = 'UPDATE' AND
        (old.data_utilizacao, old.status_reserva, old.aluno_id, old.ponto_embarque_id,
         old.ponto_embarque_nome_snapshot, old.faculdade_id_snapshot)
        IS NOT DISTINCT FROM
        (new.data_utilizacao, new.status_reserva, new.aluno_id, new.ponto_embarque_id,
         new.ponto_embarque_nome_snapshot, new.faculdade_id_snapshot) THEN
        RETURN NULL;
END IF;
    IF tg_op <> 'INSERT' AND old.status_reserva = 'CONFIRMADA' THEN
        data_anterior := old.data_utilizacao;
END IF;
    IF tg_op <> 'DELETE' AND new.status_reserva = 'CONFIRMADA' THEN
        data_nova := new.data_utilizacao;
END IF;
FOR data_afetada IN SELECT DISTINCT d FROM unnest(ARRAY[data_anterior, data_nova]) d
                    WHERE d IS NOT NULL ORDER BY d LOOP
        PERFORM incrementar_revisao_operacional_distribuicao(data_afetada);
END LOOP;
RETURN NULL;
END;
$$;

DROP TRIGGER IF EXISTS reserva_revalidar_distribuicao ON reservas;
CREATE TRIGGER reserva_revalidar_distribuicao
    AFTER INSERT OR UPDATE OR DELETE ON reservas
    FOR EACH ROW EXECUTE FUNCTION invalidar_distribuicao_por_reserva();

CREATE OR REPLACE FUNCTION invalidar_distribuicao_por_motorista() RETURNS TRIGGER
LANGUAGE plpgsql AS $$
DECLARE
data_afetada DATE;
BEGIN
FOR data_afetada IN
SELECT d.data_utilizacao
FROM distribuicoes_transporte d
         JOIN LATERAL (
    SELECT p.atribuicoes FROM publicacoes_distribuicao_transporte p
    WHERE p.distribuicao_id = d.id ORDER BY p.numero_versao DESC LIMIT 1
        ) ultima ON TRUE
WHERE ultima.atribuicoes @> jsonb_build_array(jsonb_build_object('motorista_id', old.id))
ORDER BY d.data_utilizacao
    LOOP
    PERFORM incrementar_revisao_operacional_distribuicao(data_afetada);
END LOOP;
RETURN NULL;
END;
$$;

DROP TRIGGER IF EXISTS motorista_revalidar_distribuicao ON usuarios;
CREATE TRIGGER motorista_revalidar_distribuicao
    AFTER UPDATE OF ativo, tipo_usuario ON usuarios
    FOR EACH ROW WHEN (old.ativo AND old.tipo_usuario = 'MOTORISTA'
    AND (NOT new.ativo OR new.tipo_usuario <> 'MOTORISTA'))
    EXECUTE FUNCTION invalidar_distribuicao_por_motorista();