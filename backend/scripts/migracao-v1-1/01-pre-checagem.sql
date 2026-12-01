-- PRE-CHECAGEM E INVENTARIO da migration V1_1 (suspensao pendente/duracao).
-- SOMENTE LEITURA: nao altera nada. Rode ANTES do backup final e ANTES de subir o backend com Flyway
-- (e o Flyway que aplica a V1_1 automaticamente na primeira subida; nao rode a V1_1 a mao), no banco alvo:
--   psql -h <host> -U <usuario> -d <banco> -f 01-pre-checagem.sql | tee pre-checagem-AAAA-MM-DD.txt
-- Guarde a saida: ela e o "antes" para comparar com o "depois" (02-pos-verificacao.sql).

\echo '== 1. Em que estado esta o banco?'
SELECT CASE
         WHEN to_regclass('public.suspensoes') IS NULL OR to_regclass('public.advertencias') IS NULL
              OR to_regclass('public.solicitacoes_advertencia') IS NULL
           THEN 'ATENCAO: faltam tabelas de suspensao/advertencia. Este nao parece o banco do MaragoBus.'
         WHEN novas = 0 THEN 'OK: formato LEGADO. O Flyway vai aplicar a V1_1 na primeira subida do backend (suspensoes.status, suspensoes.justificativa e advertencias.suspensao_id ainda nao existem).'
         WHEN novas = 3 THEN 'JA MIGRADO (colunas da V1_1 ja existem). Confira a secao 2: se o Flyway ja registrou a V1_1, nada a fazer; se nao registrou, as colunas vieram de outro caminho (ex.: Hibernate), e o baseline do Flyway precisa ser reconciliado com a equipe.'
         ELSE 'ESTADO PARCIAL: ' || novas || ' de 3 colunas novas ja existem (provavel: uma versao do backend com ddl-auto=update mexeu no banco). Nao suba o backend novo sem reconciliar com a equipe.'
       END AS diagnostico
FROM (
    SELECT count(*) AS novas
    FROM information_schema.columns
    WHERE table_schema = 'public'
      AND ((table_name = 'suspensoes' AND column_name IN ('status', 'justificativa'))
        OR (table_name = 'advertencias' AND column_name = 'suspensao_id'))
) c;

\echo ''
\echo '== 2. Historico de versoes (Flyway)'
SELECT CASE WHEN to_regclass('public.flyway_schema_history') IS NULL
            THEN 'OK: ainda nao ha flyway_schema_history (banco legado). O Flyway vai criar o historico e fazer o baseline na versao 1.0 ao subir o backend.'
            ELSE 'INFO: o Flyway ja foi executado neste banco. Veja abaixo quais versoes estao registradas.'
       END AS flyway;
-- So consulta o historico se a tabela existir (sem erro em banco legado).
SELECT CASE WHEN to_regclass('public.flyway_schema_history') IS NOT NULL
            THEN 'SELECT installed_rank, version, description, success, checksum, installed_on FROM flyway_schema_history ORDER BY installed_rank'
       END
\gexec

\echo ''
\echo '== 3. Inventario (guarde estes numeros: o "depois" deve ser igual)'
SELECT 'usuarios' AS item, count(*) AS total FROM usuarios
UNION ALL SELECT 'solicitacoes_advertencia', count(*) FROM solicitacoes_advertencia
UNION ALL SELECT '  - APROVADA', count(*) FROM solicitacoes_advertencia WHERE status = 'APROVADA'
UNION ALL SELECT '  - PENDENTE', count(*) FROM solicitacoes_advertencia WHERE status = 'PENDENTE'
UNION ALL SELECT '  - RECUSADA', count(*) FROM solicitacoes_advertencia WHERE status = 'RECUSADA'
UNION ALL SELECT 'advertencias', count(*) FROM advertencias
UNION ALL SELECT 'suspensoes', count(*) FROM suspensoes
UNION ALL SELECT '  - por duracao ' || duracao, count(*) FROM suspensoes GROUP BY duracao
ORDER BY 1;

\echo ''
\echo '== 4. Suspensoes e advertencias por aluno'
SELECT u.nome AS aluno,
       count(*) FILTER (WHERE sa.status = 'APROVADA') AS advertencias_aprovadas,
       (SELECT count(*) FROM suspensoes s
          JOIN advertencias a2 ON a2.id = s.advertencia_origem_id
          JOIN solicitacoes_advertencia sa2 ON sa2.id = a2.solicitacao_advertencia_id
         WHERE sa2.aluno_id = u.id) AS suspensoes,
       count(*) FILTER (WHERE sa.status = 'APROVADA')
         - 3 * (SELECT count(*) FROM suspensoes s
                  JOIN advertencias a2 ON a2.id = s.advertencia_origem_id
                  JOIN solicitacoes_advertencia sa2 ON sa2.id = a2.solicitacao_advertencia_id
                 WHERE sa2.aluno_id = u.id) AS advertencias_livres_esperado_0_a_2
FROM usuarios u
JOIN solicitacoes_advertencia sa ON sa.aluno_id = u.id
GROUP BY u.id, u.nome
ORDER BY u.nome;

\echo ''
\echo '== 5. Anomalias que podem fazer a migration vincular errado (esperado: 0 linhas em cada)'
\echo '-- 5a. suspensao cuja advertencia de origem NAO esta aprovada'
SELECT s.id AS suspensao_id, sa.status
FROM suspensoes s
JOIN advertencias a ON a.id = s.advertencia_origem_id
JOIN solicitacoes_advertencia sa ON sa.id = a.solicitacao_advertencia_id
WHERE sa.status <> 'APROVADA';

\echo '-- 5b. aluno com advertencias livres fora de 0..2 (ciclos inconsistentes com o numero de suspensoes)'
SELECT u.nome AS aluno, aprovadas, suspensoes, aprovadas - 3 * suspensoes AS livres
FROM (
    SELECT sa.aluno_id,
           count(*) FILTER (WHERE sa.status = 'APROVADA') AS aprovadas,
           count(DISTINCT s.id) AS suspensoes
    FROM solicitacoes_advertencia sa
    LEFT JOIN advertencias a ON a.solicitacao_advertencia_id = sa.id
    LEFT JOIN suspensoes s ON s.advertencia_origem_id = a.id
    GROUP BY sa.aluno_id
) t
JOIN usuarios u ON u.id = t.aluno_id
WHERE aprovadas - 3 * suspensoes NOT BETWEEN 0 AND 2;

\echo '-- 5c. advertencia sem data de analise em solicitacao aprovada (a ordenacao dos ciclos depende dela)'
SELECT a.id AS advertencia_id
FROM advertencias a
JOIN solicitacoes_advertencia sa ON sa.id = a.solicitacao_advertencia_id
WHERE sa.status = 'APROVADA' AND sa.data_hora_analise IS NULL;

\echo ''
\echo '== 6. Bloqueio da V1_5 do Flyway: reservas CONFIRMADAS duplicadas (mesmo aluno e mesma data)'
\echo '-- Deve retornar 0 linhas. Se retornar, a V1_5 (indice unico) falha e o backend nao sobe.'
SELECT CASE WHEN to_regclass('public.reservas') IS NOT NULL
            THEN 'SELECT aluno_id, data_utilizacao, count(*) AS total FROM reservas WHERE status_reserva = ''CONFIRMADA'' GROUP BY aluno_id, data_utilizacao HAVING count(*) > 1'
       END
\gexec
