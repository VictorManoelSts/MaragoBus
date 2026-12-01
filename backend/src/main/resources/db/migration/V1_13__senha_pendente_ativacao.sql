ALTER TABLE usuarios
    ALTER COLUMN senha DROP NOT NULL;

ALTER TABLE usuarios
    ADD CONSTRAINT chk_usuario_senha_ou_ativacao_pendente
        CHECK (ativacao_pendente OR senha IS NOT NULL);