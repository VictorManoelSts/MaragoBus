-- ENSAIO DA MIGRATION V1_1 -- cria um banco de mentira no FORMATO LEGADO (antes da V1_1).
--
-- Use SOMENTE em um banco descartavel cujo nome contenha "ensaio" (ex.: maragobus_ensaio).
-- O script se recusa a rodar em qualquer outro banco, para nunca tocar no banco real.
--
-- Cenarios de advertencias/suspensoes criados (cada ciclo = 3 advertencias aprovadas):
--   ALUNO1: 7 aprovadas, 2 suspensoes (origens A3 e A6)  -> A7 fica livre (ciclo aberto)
--   ALUNO2: 3 aprovadas, 1 suspensao  (origem A3)         -> as 3 ligadas a ela
--   ALUNO3: 2 aprovadas + 1 recusada + 1 pendente, sem suspensao -> nenhuma ligada
--   ALUNO4: 4 aprovadas, 1 suspensao  (origem A3)         -> A4 fica livre (ciclo aberto)
-- Os horarios de ALUNO1 e ALUNO4 sao intercalados de proposito (testa a separacao por aluno).
-- A tabela ensaio_esperado guarda o resultado correto para o 02-pos-verificacao.sql comparar.

DO $$
BEGIN
    IF current_database() NOT LIKE '%ensaio%' THEN
        RAISE EXCEPTION 'Recusado: este script so roda em banco descartavel com "ensaio" no nome (banco atual: %).',
            current_database();
    END IF;
END $$;

DROP TABLE IF EXISTS ensaio_esperado, suspensoes, advertencias, solicitacoes_advertencia, usuarios CASCADE;

-- Tabelas reduzidas ao que importa para a migration, com as mesmas colunas/restricoes do modelo antigo.
CREATE TABLE usuarios (
    id uuid PRIMARY KEY,
    nome varchar(120) NOT NULL
);

CREATE TABLE solicitacoes_advertencia (
    id uuid PRIMARY KEY,
    aluno_id uuid NOT NULL REFERENCES usuarios(id),
    motorista_solicitante_id uuid NOT NULL REFERENCES usuarios(id),
    descricao varchar(1000) NOT NULL,
    data_hora_solicitacao timestamp(6) NOT NULL,
    status varchar(20) NOT NULL,
    administrador_responsavel_id uuid REFERENCES usuarios(id),
    data_hora_analise timestamp(6),
    observacao_analise varchar(1000)
);

CREATE TABLE advertencias (
    id uuid PRIMARY KEY,
    solicitacao_advertencia_id uuid NOT NULL UNIQUE REFERENCES solicitacoes_advertencia(id)
);

CREATE TABLE suspensoes (
    id uuid PRIMARY KEY,
    advertencia_origem_id uuid NOT NULL UNIQUE REFERENCES advertencias(id),
    duracao varchar(20) NOT NULL,
    data_inicio date NOT NULL,
    data_fim date NOT NULL,
    administrador_responsavel_id uuid NOT NULL REFERENCES usuarios(id),
    data_hora_aplicacao timestamp(6) NOT NULL
);

-- Tabela auxiliar so do ensaio: a qual suspensao (pelo rotulo da origem) cada advertencia deve ficar ligada.
CREATE TABLE ensaio_esperado (
    rotulo text PRIMARY KEY,
    suspensao_esperada text            -- NULL = advertencia deve continuar livre
);

INSERT INTO usuarios (id, nome) VALUES
    ('00000000-0000-0000-0000-00000000000a', 'Admin Ensaio'),
    ('00000000-0000-0000-0000-00000000000b', 'Motorista Ensaio'),
    ('00000000-0000-0000-0000-000000000001', 'ALUNO1'),
    ('00000000-0000-0000-0000-000000000002', 'ALUNO2'),
    ('00000000-0000-0000-0000-000000000003', 'ALUNO3'),
    ('00000000-0000-0000-0000-000000000004', 'ALUNO4');

-- Cria solicitacao (+ advertencia quando aprovada). O rotulo vai na descricao.
CREATE FUNCTION pg_temp.adv(rotulo text, aluno uuid, analise timestamp, situacao text, esperada text)
RETURNS void LANGUAGE plpgsql AS $f$
DECLARE
    sol uuid := gen_random_uuid();
BEGIN
    INSERT INTO solicitacoes_advertencia (id, aluno_id, motorista_solicitante_id, descricao, data_hora_solicitacao,
                                          status, administrador_responsavel_id, data_hora_analise)
    VALUES (sol, aluno, '00000000-0000-0000-0000-00000000000b', rotulo, analise - interval '1 hour', situacao,
            CASE WHEN situacao = 'PENDENTE' THEN NULL ELSE '00000000-0000-0000-0000-00000000000a'::uuid END,
            CASE WHEN situacao = 'PENDENTE' THEN NULL ELSE analise END);
    IF situacao = 'APROVADA' THEN
        INSERT INTO advertencias (id, solicitacao_advertencia_id) VALUES (gen_random_uuid(), sol);
        INSERT INTO ensaio_esperado VALUES (rotulo, esperada);
    END IF;
END $f$;

-- Suspensao de legado: nasce ligada apenas pela advertencia de origem (3a do ciclo).
CREATE FUNCTION pg_temp.susp(origem_rotulo text, dias int, aplicada timestamp)
RETURNS void LANGUAGE sql AS $f$
    INSERT INTO suspensoes (id, advertencia_origem_id, duracao, data_inicio, data_fim,
                            administrador_responsavel_id, data_hora_aplicacao)
    SELECT gen_random_uuid(), a.id,
           CASE dias WHEN 1 THEN 'UM_DIA' WHEN 3 THEN 'TRES_DIAS' ELSE 'CINCO_DIAS' END,
           aplicada::date + 1, aplicada::date + dias, '00000000-0000-0000-0000-00000000000a', aplicada
    FROM advertencias a JOIN solicitacoes_advertencia s ON s.id = a.solicitacao_advertencia_id
    WHERE s.descricao = origem_rotulo;
$f$;

\o /dev/null
-- ALUNO1 (intercalado com ALUNO4)
SELECT pg_temp.adv('ALUNO1-A1', '00000000-0000-0000-0000-000000000001', '2026-09-01 10:00', 'APROVADA', 'ALUNO1-A3');
SELECT pg_temp.adv('ALUNO4-A1', '00000000-0000-0000-0000-000000000004', '2026-09-01 11:00', 'APROVADA', 'ALUNO4-A3');
SELECT pg_temp.adv('ALUNO1-A2', '00000000-0000-0000-0000-000000000001', '2026-09-02 10:00', 'APROVADA', 'ALUNO1-A3');
SELECT pg_temp.adv('ALUNO4-A2', '00000000-0000-0000-0000-000000000004', '2026-09-02 11:00', 'APROVADA', 'ALUNO4-A3');
SELECT pg_temp.adv('ALUNO1-A3', '00000000-0000-0000-0000-000000000001', '2026-09-03 10:00', 'APROVADA', 'ALUNO1-A3');
SELECT pg_temp.adv('ALUNO4-A3', '00000000-0000-0000-0000-000000000004', '2026-09-03 11:00', 'APROVADA', 'ALUNO4-A3');
SELECT pg_temp.susp('ALUNO1-A3', 3, '2026-09-03 12:00');
SELECT pg_temp.susp('ALUNO4-A3', 1, '2026-09-03 13:00');
SELECT pg_temp.adv('ALUNO1-A4', '00000000-0000-0000-0000-000000000001', '2026-09-10 10:00', 'APROVADA', 'ALUNO1-A6');
SELECT pg_temp.adv('ALUNO4-A4', '00000000-0000-0000-0000-000000000004', '2026-09-10 11:00', 'APROVADA', NULL);
SELECT pg_temp.adv('ALUNO1-A5', '00000000-0000-0000-0000-000000000001', '2026-09-11 10:00', 'APROVADA', 'ALUNO1-A6');
SELECT pg_temp.adv('ALUNO1-A6', '00000000-0000-0000-0000-000000000001', '2026-09-12 10:00', 'APROVADA', 'ALUNO1-A6');
SELECT pg_temp.susp('ALUNO1-A6', 5, '2026-09-12 12:00');
SELECT pg_temp.adv('ALUNO1-A7', '00000000-0000-0000-0000-000000000001', '2026-10-01 10:00', 'APROVADA', NULL);

-- ALUNO2: um ciclo completo
SELECT pg_temp.adv('ALUNO2-A1', '00000000-0000-0000-0000-000000000002', '2026-09-05 09:00', 'APROVADA', 'ALUNO2-A3');
SELECT pg_temp.adv('ALUNO2-A2', '00000000-0000-0000-0000-000000000002', '2026-09-06 09:00', 'APROVADA', 'ALUNO2-A3');
SELECT pg_temp.adv('ALUNO2-A3', '00000000-0000-0000-0000-000000000002', '2026-09-07 09:00', 'APROVADA', 'ALUNO2-A3');
SELECT pg_temp.susp('ALUNO2-A3', 3, '2026-09-07 10:00');

-- ALUNO3: ciclo ainda aberto, com solicitacoes que nao geram advertencia
SELECT pg_temp.adv('ALUNO3-A1', '00000000-0000-0000-0000-000000000003', '2026-09-08 09:00', 'APROVADA', NULL);
SELECT pg_temp.adv('ALUNO3-A2', '00000000-0000-0000-0000-000000000003', '2026-09-09 09:00', 'APROVADA', NULL);
SELECT pg_temp.adv('ALUNO3-R1', '00000000-0000-0000-0000-000000000003', '2026-09-09 15:00', 'RECUSADA', NULL);
SELECT pg_temp.adv('ALUNO3-P1', '00000000-0000-0000-0000-000000000003', '2026-09-20 09:00', 'PENDENTE', NULL);

\o
SELECT 'ensaio: dados legados criados' AS resultado,
       (SELECT count(*) FROM suspensoes) AS suspensoes,
       (SELECT count(*) FROM advertencias) AS advertencias,
       (SELECT count(*) FROM solicitacoes_advertencia) AS solicitacoes;
