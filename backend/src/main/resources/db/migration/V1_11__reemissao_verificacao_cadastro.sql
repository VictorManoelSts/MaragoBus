-- Limita reemissões do código de verificação de e-mail do cadastro público (máx. 3 por solicitação).
-- Os índices parciais de V1_3 (CPF/e-mail com status aberto) permanecem inalterados: EXPIRADA já fica fora
-- do predicado e, portanto, libera os identificadores; a reemissão reocupa o índice ao voltar a PENDENTE.
ALTER TABLE solicitacoes_cadastro
    ADD COLUMN reemissoes_verificacao integer NOT NULL DEFAULT 0,
    ADD CONSTRAINT ck_solicitacao_cadastro_reemissoes CHECK (reemissoes_verificacao BETWEEN 0 AND 3);

-- Apoia a varredura de solicitações PENDENTE vencidas (liberação de CPF/e-mail na nova solicitação).
CREATE INDEX idx_solicitacao_cadastro_pendente_vencimento
    ON solicitacoes_cadastro (token_expira_em, expira_em)
    WHERE status = 'PENDENTE_VERIFICACAO_EMAIL';
