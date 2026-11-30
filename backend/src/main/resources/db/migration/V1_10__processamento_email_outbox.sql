ALTER TABLE email_outbox
    ALTER COLUMN destinatario DROP NOT NULL,
    ALTER COLUMN payload_seguro DROP NOT NULL,
    ADD COLUMN tentativas integer NOT NULL DEFAULT 0 CHECK (tentativas >= 0),
    ADD COLUMN processar_apos timestamptz DEFAULT clock_timestamp(),
    ADD COLUMN finalizado_em timestamptz,
    ADD COLUMN motivo_falha varchar(32);

UPDATE email_outbox
SET status = CASE WHEN status = 'FALHA' THEN 'FALHA_DEFINITIVA' ELSE status END,
    destinatario = NULL,
    payload_seguro = NULL,
    processar_apos = NULL,
    finalizado_em = clock_timestamp(),
    motivo_falha = CASE WHEN status = 'FALHA' THEN 'FALHA_LEGADA' END
WHERE status IN ('ENVIADO', 'FALHA');

ALTER TABLE email_outbox
    ADD CONSTRAINT ck_email_outbox_estado CHECK (
        (status IN ('PENDENTE', 'PROCESSANDO') AND destinatario IS NOT NULL AND payload_seguro IS NOT NULL
            AND processar_apos IS NOT NULL AND finalizado_em IS NULL)
        OR
        (status IN ('ENVIADO', 'FALHA_DEFINITIVA') AND destinatario IS NULL AND payload_seguro IS NULL
            AND processar_apos IS NULL AND finalizado_em IS NOT NULL)
    );

CREATE INDEX idx_email_outbox_processamento ON email_outbox (processar_apos, criado_em, id)
    WHERE status IN ('PENDENTE', 'PROCESSANDO')
      AND tipo_template IN ('RECUPERACAO_SENHA', 'VERIFICACAO_EMAIL', 'ALTERACAO_EMAIL', 'ATIVACAO_ADMINISTRATIVA');
