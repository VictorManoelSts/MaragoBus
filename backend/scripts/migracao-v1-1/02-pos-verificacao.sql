-- VERIFICACAO POS-MIGRATION V1_1. SOMENTE LEITURA (usa apenas uma tabela temporaria da sessao).
-- Rode DEPOIS de aplicar a V1_1:
--   psql -v ON_ERROR_STOP=1 -h <host> -U <usuario> -d <banco> -f 02-pos-verificacao.sql | tee pos-verificacao-AAAA-MM-DD.txt
-- Termina com erro (codigo de saida diferente de 0) se alguma verificacao der FALHA.
-- Se existir a tabela ensaio_esperado (so no ensaio), tambem confere os vinculos com o resultado esperado.

CREATE TEMP TABLE chk (ordem serial, verificacao text, estado text, detalhe text);

DO $$
DECLARE
    n bigint;
BEGIN
    -- 1. schema novo
    SELECT count(*) INTO n FROM information_schema.columns
     WHERE table_schema = 'public' AND is_nullable = 'NO' AND character_maximum_length = 20
       AND table_name = 'suspensoes' AND column_name = 'status';
    INSERT INTO chk (verificacao, estado, detalhe)
    VALUES ('suspensoes.status existe, varchar(20), NOT NULL', CASE WHEN n = 1 THEN 'OK' ELSE 'FALHA' END, NULL);

    SELECT count(*) INTO n FROM information_schema.columns
     WHERE table_schema = 'public' AND table_name = 'suspensoes' AND column_name = 'justificativa'
       AND character_maximum_length = 500 AND is_nullable = 'YES';
    INSERT INTO chk (verificacao, estado, detalhe)
    VALUES ('suspensoes.justificativa existe, varchar(500), anulavel', CASE WHEN n = 1 THEN 'OK' ELSE 'FALHA' END, NULL);

    SELECT count(*) INTO n FROM information_schema.columns
     WHERE table_schema = 'public' AND table_name = 'suspensoes' AND is_nullable = 'YES'
       AND column_name IN ('duracao', 'data_inicio', 'data_fim', 'administrador_responsavel_id', 'data_hora_aplicacao');
    INSERT INTO chk (verificacao, estado, detalhe)
    VALUES ('5 colunas de suspensoes agora aceitam NULL (pendente de duracao)', CASE WHEN n = 5 THEN 'OK' ELSE 'FALHA' END,
            n || ' de 5');

    SELECT count(*) INTO n FROM pg_constraint c
     WHERE c.conrelid = 'public.advertencias'::regclass AND c.contype = 'f'
       AND c.confrelid = 'public.suspensoes'::regclass;
    INSERT INTO chk (verificacao, estado, detalhe)
    VALUES ('advertencias.suspensao_id existe com chave estrangeira para suspensoes', CASE WHEN n = 1 THEN 'OK' ELSE 'FALHA' END, NULL);

    -- 2. dados legados preservados como APLICADA, sem perder duracao/datas
    SELECT count(*) INTO n FROM suspensoes
     WHERE status <> 'APLICADA' OR duracao IS NULL OR data_inicio IS NULL OR data_fim IS NULL
        OR administrador_responsavel_id IS NULL OR data_hora_aplicacao IS NULL;
    INSERT INTO chk (verificacao, estado, detalhe)
    VALUES ('toda suspensao de legado ficou APLICADA e com duracao/datas/admin preenchidos', CASE WHEN n = 0 THEN 'OK' ELSE 'FALHA' END,
            n || ' suspensoes fora do esperado');

    -- 3. vinculos
    SELECT count(*) INTO n FROM suspensoes s
      JOIN advertencias a ON a.id = s.advertencia_origem_id
     WHERE a.suspensao_id IS DISTINCT FROM s.id;
    INSERT INTO chk (verificacao, estado, detalhe)
    VALUES ('a advertencia de origem de cada suspensao esta ligada a ela mesma', CASE WHEN n = 0 THEN 'OK' ELSE 'FALHA' END,
            n || ' sem vinculo');

    SELECT count(*) INTO n FROM (
        SELECT s.id FROM suspensoes s LEFT JOIN advertencias a ON a.suspensao_id = s.id
         GROUP BY s.id HAVING count(a.id) > 3) t;
    INSERT INTO chk (verificacao, estado, detalhe)
    VALUES ('nenhuma suspensao com MAIS de 3 advertencias', CASE WHEN n = 0 THEN 'OK' ELSE 'FALHA' END, n || ' suspensoes');

    SELECT count(*) INTO n FROM (
        SELECT s.id FROM suspensoes s LEFT JOIN advertencias a ON a.suspensao_id = s.id
         GROUP BY s.id HAVING count(a.id) < 3) t;
    INSERT INTO chk (verificacao, estado, detalhe)
    VALUES ('suspensoes com MENOS de 3 advertencias (revisar caso a caso; legado pode ter ciclos incompletos)',
            CASE WHEN n = 0 THEN 'OK' ELSE 'ATENCAO' END, n || ' suspensoes');

    SELECT count(*) INTO n
      FROM advertencias a
      JOIN solicitacoes_advertencia sa ON sa.id = a.solicitacao_advertencia_id
      JOIN suspensoes s ON s.id = a.suspensao_id
      JOIN advertencias ao ON ao.id = s.advertencia_origem_id
      JOIN solicitacoes_advertencia sao ON sao.id = ao.solicitacao_advertencia_id
     WHERE sa.aluno_id <> sao.aluno_id;
    INSERT INTO chk (verificacao, estado, detalhe)
    VALUES ('nenhuma advertencia ligada a suspensao de OUTRO aluno', CASE WHEN n = 0 THEN 'OK' ELSE 'FALHA' END, n || ' vinculos cruzados');

    SELECT count(*) INTO n
      FROM advertencias a JOIN solicitacoes_advertencia sa ON sa.id = a.solicitacao_advertencia_id
     WHERE a.suspensao_id IS NOT NULL AND sa.status <> 'APROVADA';
    INSERT INTO chk (verificacao, estado, detalhe)
    VALUES ('so advertencias de solicitacoes APROVADAS foram vinculadas', CASE WHEN n = 0 THEN 'OK' ELSE 'FALHA' END, n || ' indevidas');

    -- 4. (somente no ensaio) vinculos iguais ao esperado
    IF to_regclass('public.ensaio_esperado') IS NOT NULL THEN
        EXECUTE $q$
            SELECT count(*) FROM (
                SELECT sa.descricao AS rotulo, so.descricao AS obtido, e.suspensao_esperada AS esperado
                FROM advertencias a
                JOIN solicitacoes_advertencia sa ON sa.id = a.solicitacao_advertencia_id
                JOIN ensaio_esperado e ON e.rotulo = sa.descricao
                LEFT JOIN suspensoes s ON s.id = a.suspensao_id
                LEFT JOIN advertencias ao ON ao.id = s.advertencia_origem_id
                LEFT JOIN solicitacoes_advertencia so ON so.id = ao.solicitacao_advertencia_id
                WHERE so.descricao IS DISTINCT FROM e.suspensao_esperada) x $q$ INTO n;
        INSERT INTO chk (verificacao, estado, detalhe)
        VALUES ('[ensaio] cada advertencia ficou ligada a suspensao esperada', CASE WHEN n = 0 THEN 'OK' ELSE 'FALHA' END,
                n || ' divergencias');
    END IF;
END $$;

\echo '== Resultado da verificacao pos-migration'
SELECT estado, verificacao, detalhe FROM chk ORDER BY ordem;

\echo ''
\echo '== Inventario DEPOIS (compare com o ANTES da pre-checagem)'
SELECT 'solicitacoes_advertencia' AS item, count(*) AS total FROM solicitacoes_advertencia
UNION ALL SELECT 'advertencias', count(*) FROM advertencias
UNION ALL SELECT '  - ligadas a uma suspensao', count(*) FROM advertencias WHERE suspensao_id IS NOT NULL
UNION ALL SELECT '  - livres (ciclo aberto)', count(*) FROM advertencias WHERE suspensao_id IS NULL
UNION ALL SELECT 'suspensoes', count(*) FROM suspensoes
UNION ALL SELECT '  - ' || status, count(*) FROM suspensoes GROUP BY status
ORDER BY 1;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM chk WHERE estado = 'FALHA') THEN
        RAISE EXCEPTION 'Verificacao pos-migration FALHOU: veja as linhas FALHA acima.';
    END IF;
END $$;
