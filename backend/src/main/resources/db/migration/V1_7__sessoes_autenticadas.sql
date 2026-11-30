CREATE TABLE sessoes_autenticadas (
    id uuid PRIMARY KEY,
    usuario_id uuid NOT NULL REFERENCES usuarios(id),
    emitida_em timestamptz NOT NULL,
    expira_em timestamptz NOT NULL,
    revogada_em timestamptz,
    motivo_revogacao text,
    CHECK (expira_em = emitida_em + interval '168 hours'),
    CHECK ((revogada_em IS NULL) = (motivo_revogacao IS NULL))
);

CREATE INDEX idx_sessoes_usuario ON sessoes_autenticadas (usuario_id);

CREATE TABLE refresh_tokens (
    hash bytea PRIMARY KEY CHECK (octet_length(hash) = 32),
    sessao_id uuid NOT NULL REFERENCES sessoes_autenticadas(id),
    emitido_em timestamptz NOT NULL,
    consumido_em timestamptz,
    CHECK (consumido_em IS NULL OR consumido_em >= emitido_em)
);

CREATE UNIQUE INDEX idx_refresh_nao_consumido ON refresh_tokens (sessao_id)
    WHERE consumido_em IS NULL;

CREATE FUNCTION revogar_sessoes_conta_indisponivel() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NOT NEW.ativo OR NOT NEW.habilitado OR NEW.bloqueado THEN
        UPDATE sessoes_autenticadas
        SET revogada_em = clock_timestamp(), motivo_revogacao = 'CONTA_INDISPONIVEL'
        WHERE usuario_id = NEW.id AND revogada_em IS NULL;
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_revogar_sessoes_conta_indisponivel
AFTER UPDATE OF ativo, habilitado, bloqueado ON usuarios
FOR EACH ROW EXECUTE FUNCTION revogar_sessoes_conta_indisponivel();
