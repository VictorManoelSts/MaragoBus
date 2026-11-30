CREATE TABLE IF NOT EXISTS solicitacoes_cadastro (
                                                     id UUID PRIMARY KEY,
                                                     nome VARCHAR(120) NOT NULL,
    cpf VARCHAR(11) NOT NULL,
    telefone VARCHAR(11) NOT NULL,
    endereco VARCHAR(256) NOT NULL,
    email VARCHAR(256) NOT NULL,
    senha_hash VARCHAR(254) NOT NULL,
    status VARCHAR(35) NOT NULL,
    token_verificacao_hash VARCHAR(64) NULL,
    token_expira_em TIMESTAMP WITH TIME ZONE NULL,
    expira_em TIMESTAMP WITH TIME ZONE NOT NULL,
    criado_em TIMESTAMP WITH TIME ZONE NOT NULL,
    email_verificado_em TIMESTAMP WITH TIME ZONE NULL,
    decidido_em TIMESTAMP WITH TIME ZONE NULL,
                              decidido_por_admin_id UUID NULL,
                              motivo_decisao VARCHAR(500) NULL,
    usuario_criado_id UUID NULL,
    versao BIGINT NOT NULL DEFAULT 0
    );

CREATE UNIQUE INDEX IF NOT EXISTS uk_solicitacao_cadastro_cpf_aberta
    ON solicitacoes_cadastro (cpf)
    WHERE status IN ('PENDENTE_VERIFICACAO_EMAIL', 'AGUARDANDO_APROVACAO');

CREATE UNIQUE INDEX IF NOT EXISTS uk_solicitacao_cadastro_email_aberta
    ON solicitacoes_cadastro (LOWER(email))
    WHERE status IN ('PENDENTE_VERIFICACAO_EMAIL', 'AGUARDANDO_APROVACAO');

CREATE INDEX IF NOT EXISTS idx_solicitacao_cadastro_token
    ON solicitacoes_cadastro (token_verificacao_hash);

CREATE TABLE IF NOT EXISTS email_outbox (
                                            id UUID PRIMARY KEY,
                                            destinatario VARCHAR(256) NOT NULL,
    assunto VARCHAR(160) NOT NULL,
    tipo_template VARCHAR(60) NOT NULL,
    payload_seguro VARCHAR(1000) NOT NULL,
    status VARCHAR(20) NOT NULL,
    correlation_id VARCHAR(64) NOT NULL,
    criado_em TIMESTAMP WITH TIME ZONE NOT NULL
                            );

CREATE INDEX IF NOT EXISTS idx_email_outbox_status_criado
    ON email_outbox (status, criado_em);