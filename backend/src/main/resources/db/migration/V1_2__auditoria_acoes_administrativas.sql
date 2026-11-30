CREATE TABLE IF NOT EXISTS eventos_auditoria_administrativa (
                                                                id UUID PRIMARY KEY,
                                                                tipo_acao VARCHAR(60) NOT NULL,
    entidade_tipo VARCHAR(80) NOT NULL,
    entidade_id UUID NOT NULL,
    autor_id UUID NULL,
    origem VARCHAR(20) NOT NULL,
    instante TIMESTAMP WITH TIME ZONE NOT NULL,
                           motivo VARCHAR(500) NOT NULL,
    diff_minimo VARCHAR(1000) NULL,
    correlation_id VARCHAR(64) NOT NULL,
    CONSTRAINT chk_auditoria_origem_autor CHECK (
(origem = 'ADMIN' AND autor_id IS NOT NULL)
    OR (origem = 'SISTEMA' AND autor_id IS NULL)
    )
    );

CREATE INDEX IF NOT EXISTS idx_auditoria_admin_entidade
    ON eventos_auditoria_administrativa (entidade_tipo, entidade_id, instante);

CREATE INDEX IF NOT EXISTS idx_auditoria_admin_autor_instante
    ON eventos_auditoria_administrativa (autor_id, instante);

CREATE INDEX IF NOT EXISTS idx_auditoria_admin_correlation
    ON eventos_auditoria_administrativa (correlation_id);

CREATE OR REPLACE FUNCTION bloquear_mutacao_auditoria_administrativa()
RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION 'eventos_auditoria_administrativa é append-only: UPDATE e DELETE não são permitidos';
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_bloquear_mutacao_auditoria_administrativa ON eventos_auditoria_administrativa;

CREATE TRIGGER trg_bloquear_mutacao_auditoria_administrativa
    BEFORE UPDATE OR DELETE ON eventos_auditoria_administrativa
FOR EACH ROW
EXECUTE FUNCTION bloquear_mutacao_auditoria_administrativa();