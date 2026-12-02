-- Reativação auditável de datas sem funcionamento (spec v1.1 §9, §17-§20; DEC-018, SUS-008, GAP-013).
-- A linha de datas_sem_funcionamento passa a representar a configuração vigente da data (única por data),
-- com estado ATIVA/REATIVADA. O histórico de cada transição fica em tabela append-only.

ALTER TABLE datas_sem_funcionamento
    ADD COLUMN estado VARCHAR(20) NOT NULL DEFAULT 'ATIVA',
    ADD COLUMN versao BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN reativado_por_id UUID NULL REFERENCES usuarios(id),
    ADD COLUMN data_hora_reativacao TIMESTAMP NULL,
    ADD COLUMN motivo_reativacao VARCHAR(500) NULL;

ALTER TABLE datas_sem_funcionamento
    ADD CONSTRAINT chk_data_sem_funcionamento_estado
        CHECK (estado IN ('ATIVA', 'REATIVADA')),
    ADD CONSTRAINT chk_data_sem_funcionamento_reativacao
        CHECK (
            (estado = 'ATIVA'
                AND reativado_por_id IS NULL
                AND data_hora_reativacao IS NULL
                AND motivo_reativacao IS NULL)
            OR
            (estado = 'REATIVADA'
                AND reativado_por_id IS NOT NULL
                AND data_hora_reativacao IS NOT NULL
                AND motivo_reativacao IS NOT NULL)
        );

CREATE INDEX idx_datas_sem_funcionamento_estado_data
    ON datas_sem_funcionamento (estado, data);

CREATE TABLE historico_datas_sem_funcionamento (
    id UUID PRIMARY KEY,
    -- Ordem total dos eventos, independente de o instante coincidir (relógio de baixa resolução ou fixo).
    sequencia BIGINT GENERATED ALWAYS AS IDENTITY UNIQUE,
    data_sem_funcionamento_id UUID NOT NULL REFERENCES datas_sem_funcionamento(id),
    data DATE NOT NULL,
    tipo_evento VARCHAR(20) NOT NULL,
    estado_anterior VARCHAR(20) NULL,
    estado_novo VARCHAR(20) NOT NULL,
    motivo VARCHAR(500) NOT NULL,
    motivo_anterior VARCHAR(500) NULL,
    autor_id UUID NOT NULL REFERENCES usuarios(id),
    instante TIMESTAMP NOT NULL,
    reservas_canceladas BIGINT NOT NULL DEFAULT 0,
    suspensoes_estendidas BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT chk_historico_data_tipo_evento
        CHECK (tipo_evento IN ('BLOQUEIO', 'REATIVACAO', 'REBLOQUEIO')),
    CONSTRAINT chk_historico_data_estado_anterior
        CHECK (estado_anterior IS NULL OR estado_anterior IN ('ATIVA', 'REATIVADA')),
    CONSTRAINT chk_historico_data_estado_novo
        CHECK (estado_novo IN ('ATIVA', 'REATIVADA'))
);

CREATE INDEX idx_historico_datas_sem_funcionamento_data_id
    ON historico_datas_sem_funcionamento (data_sem_funcionamento_id, sequencia);

CREATE OR REPLACE FUNCTION bloquear_mutacao_historico_datas_sem_funcionamento()
RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION 'historico_datas_sem_funcionamento é append-only: UPDATE e DELETE não são permitidos';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_bloquear_mutacao_historico_datas_sem_funcionamento
    BEFORE UPDATE OR DELETE ON historico_datas_sem_funcionamento
    FOR EACH ROW
    EXECUTE FUNCTION bloquear_mutacao_historico_datas_sem_funcionamento();

-- Dados legados: cada bloqueio existente passa a ter o evento de origem, com os dados já gravados.
-- Exclusões físicas anteriores a esta migration não podem ser reconstituídas.
INSERT INTO historico_datas_sem_funcionamento (
    id, data_sem_funcionamento_id, data, tipo_evento, estado_anterior, estado_novo,
    motivo, motivo_anterior, autor_id, instante, reservas_canceladas, suspensoes_estendidas)
SELECT md5(d.id::text || ':bloqueio-legado')::uuid, d.id, d.data, 'BLOQUEIO', NULL, 'ATIVA',
       d.motivo, NULL, d.administrador_responsavel_id, d.data_hora_cadastro, 0, 0
FROM datas_sem_funcionamento d;
