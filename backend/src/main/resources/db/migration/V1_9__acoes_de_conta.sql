ALTER TABLE usuarios
    ADD COLUMN email_verificado_em timestamptz,
    ADD COLUMN ativacao_pendente boolean NOT NULL DEFAULT false;

CREATE UNIQUE INDEX uk_usuarios_email_normalizado ON usuarios (lower(btrim(email)));

UPDATE usuarios u SET email_verificado_em = s.email_verificado_em
FROM solicitacoes_cadastro s
WHERE s.usuario_criado_id = u.id AND s.status = 'APROVADA'
    AND lower(btrim(u.email)) = lower(btrim(s.email))
    AND s.email_verificado_em IS NOT NULL;

CREATE TABLE tokens_acao_conta (
    id uuid PRIMARY KEY,
    hash bytea NOT NULL UNIQUE CHECK (octet_length(hash) = 32),
    usuario_id uuid NOT NULL REFERENCES usuarios(id) ON DELETE CASCADE,
    finalidade varchar(32) NOT NULL CHECK (finalidade IN (
        'RECUPERACAO_SENHA', 'VERIFICACAO_EMAIL', 'ALTERACAO_EMAIL', 'ATIVACAO_ADMINISTRATIVA')),
    destinatario varchar(256) NOT NULL,
    emitido_em timestamptz NOT NULL,
    expira_em timestamptz NOT NULL CHECK (expira_em > emitido_em),
    consumido_em timestamptz,
    revogado_em timestamptz
);

CREATE INDEX idx_tokens_acao_usuario ON tokens_acao_conta (usuario_id, finalidade, emitido_em);
CREATE INDEX idx_tokens_acao_email_pendente ON tokens_acao_conta (destinatario, expira_em)
    WHERE finalidade = 'ALTERACAO_EMAIL' AND consumido_em IS NULL AND revogado_em IS NULL;

CREATE TABLE tentativas_recuperacao_conta (
    identificador bytea NOT NULL,
    ip bytea NOT NULL,
    instante timestamptz NOT NULL
);
CREATE INDEX idx_tentativas_recuperacao_instante ON tentativas_recuperacao_conta (instante);

-- Captura colisões com qualquer escritor de usuarios sem registrar o endereço no erro.
CREATE FUNCTION confirmar_email_usuario(p_usuario uuid, p_email text, p_instante timestamptz)
RETURNS boolean LANGUAGE plpgsql AS $$
BEGIN
    UPDATE usuarios SET email = p_email, email_verificado_em = p_instante WHERE id = p_usuario;
    RETURN FOUND;
EXCEPTION WHEN unique_violation THEN
    RETURN false;
END;
$$;

CREATE FUNCTION revogar_tokens_acao_conta() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    UPDATE tokens_acao_conta
       SET revogado_em = clock_timestamp()
     WHERE usuario_id = NEW.id AND consumido_em IS NULL AND revogado_em IS NULL
       AND (NOT NEW.ativo OR NOT NEW.habilitado OR NEW.bloqueado
            OR NEW.email IS DISTINCT FROM OLD.email
            OR (NEW.senha IS DISTINCT FROM OLD.senha AND finalidade = 'RECUPERACAO_SENHA'));
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_revogar_tokens_acao_conta
AFTER UPDATE ON usuarios FOR EACH ROW
WHEN (OLD.ativo IS DISTINCT FROM NEW.ativo OR OLD.habilitado IS DISTINCT FROM NEW.habilitado
      OR OLD.bloqueado IS DISTINCT FROM NEW.bloqueado OR OLD.email IS DISTINCT FROM NEW.email
      OR OLD.senha IS DISTINCT FROM NEW.senha)
EXECUTE FUNCTION revogar_tokens_acao_conta();
