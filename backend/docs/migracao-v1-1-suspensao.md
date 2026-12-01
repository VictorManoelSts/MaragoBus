# Migration V1_1 (suspensão pendente de duração) em banco existente

Roteiro para levar o PostgreSQL **que já existe** (criado no tempo do `ddl-auto=update`) para o
modelo versionado do Flyway, com a V1_1 aplicada **uma única vez**, com backup, ensaio e verificação.
Complementa o `RUNBOOK_MIGRACAO_FLYWAY.md` (saneamento de reservas e rollback); não o substitui.

## Como a migração acontece hoje

- O backend tem Flyway (`spring.flyway.enabled=true`, `baseline-on-migrate=true`,
  `baseline-version=1.0`) e o Hibernate está em `ddl-auto=validate`.
- Num banco existente **sem** `flyway_schema_history`, na primeira subida o Flyway registra um
  *baseline* na versão 1.0 (a V1_0 **não** roda) e aplica **V1_1 a V1_10 automaticamente** (V1_6 em diante tratam de autenticação, sessões, ações de conta e e-mail).
- Em banco vazio, roda tudo a partir da V1_0.
- Consequência: **não execute a V1_1 à mão** nem em outro caminho. Quem aplica é o backend, e o
  histórico fica em `flyway_schema_history` (versão, checksum, data, sucesso). Misturar SQL manual
  com Flyway sem reconciliar o histórico é proibido pelo card.
- A V1_1 hoje é idempotente (`IF NOT EXISTS`, `AND a.suspensao_id IS NULL`), mas a V1_5 cria índice
  único em reservas e pode falhar se houver dados duplicados (veja a pré-checagem).

## O que a V1_1 faz

1. cria `suspensoes.status` (`PENDENTE_DURACAO` ou `APLICADA`) e `suspensoes.justificativa`;
2. deixa `duracao`, `data_inicio`, `data_fim`, `administrador_responsavel_id` e `data_hora_aplicacao`
   aceitarem `NULL` (a pendência ainda não tem esses dados);
3. cria `advertencias.suspensao_id`, ligando cada advertência à suspensão que a consumiu;
4. liga os dados antigos: cada suspensão antiga fica `APLICADA` e recebe as 3 advertências do seu
   ciclo, na ordem de aprovação, separado por aluno. Nada é apagado.

## O que já foi verificado e o que falta

| Item | Situação |
| --- | --- |
| Estado do banco legado e do banco já migrado é detectado pela pré-checagem | Verificado |
| V1_1 (versão atual do repositório) em PostgreSQL 16 descartável com dados no formato legado (4 suspensões, 16 advertências): 12 vínculos corretos, sem perda | Verificado |
| Executar a V1_1 uma segunda vez não altera nada | Verificado |
| `flyway_schema_history` é mostrada na pré-checagem quando existir | Verificado |
| Baseline do Flyway num banco existente real e execução da V1_2 a V1_10 sobre os dados reais | **PENDENTE** (o ensaio usa tabelas reduzidas; só uma cópia do banco real prova isso) |
| Backup, pré-checagem e subida do backend no PostgreSQL existente da equipe | **PENDENTE.** Exige acesso ao banco real e autorização |
| `.\mvnw.cmd test` e roteiro manual no banco migrado | **PENDENTE.** Fazer na máquina da equipe |

Se a equipe não tiver ambiente existente autorizado, mantenha o card pendente e registre o impedimento
no quadro do fim deste arquivo.

## Arquivos de apoio (`backend/scripts/migracao-v1-1/`)

| Arquivo | Para que serve | Altera dados? |
| --- | --- | --- |
| `00-ensaio-dados-legados.sql` | Cria banco de mentira com a V1_1 ainda não aplicada (formato legado). Só roda em banco com `ensaio` no nome | Só no banco de ensaio |
| `01-pre-checagem.sql` | Estado do banco, histórico do Flyway (se existir), inventário "antes", anomalias e reservas duplicadas (bloqueio da V1_5) | Não |
| `02-pos-verificacao.sql` | Confere o resultado da V1_1 e imprime o inventário "depois". Termina com erro se algo estiver errado | Não |

## Passo a passo

Comandos para o Postgres do `docker-compose.yaml` (container `postgres-maragobus`). Troque `<usuario>` e
`<banco>` pelos valores do seu `.env` (`POSTGRES_USER`, `POSTGRES_DB`). Rode na raiz do repositório, já no
commit que será implantado (anote o SHA: `git rev-parse HEAD`).

### 0. Ensaio da V1_1 (banco descartável, antes de tocar no real)

```powershell
docker exec postgres-maragobus createdb -U <usuario> maragobus_ensaio
docker cp backend/scripts/migracao-v1-1 postgres-maragobus:/tmp/
docker cp backend/src/main/resources/db/migration/V1_1__suspensao_pendente_duracao.sql postgres-maragobus:/tmp/
docker exec postgres-maragobus psql -X -q -v ON_ERROR_STOP=1 -U <usuario> -d maragobus_ensaio -f /tmp/migracao-v1-1/00-ensaio-dados-legados.sql
docker exec postgres-maragobus psql -X -q -v ON_ERROR_STOP=1 -U <usuario> -d maragobus_ensaio -f /tmp/migracao-v1-1/01-pre-checagem.sql
docker exec postgres-maragobus psql -X -q -v ON_ERROR_STOP=1 -U <usuario> -d maragobus_ensaio -f /tmp/V1_1__suspensao_pendente_duracao.sql
docker exec postgres-maragobus psql -X -q -v ON_ERROR_STOP=1 -U <usuario> -d maragobus_ensaio -f /tmp/migracao-v1-1/02-pos-verificacao.sql
docker exec postgres-maragobus dropdb -U <usuario> maragobus_ensaio
```

Aqui o SQL é rodado à mão **só no banco descartável** (para provar a lógica). Esperado: tudo `OK`,
inclusive a linha `[ensaio]`; 4 suspensões `APLICADA`, 12 advertências ligadas e 4 livres.

### 1. Pré-checagem no banco existente

```powershell
docker exec postgres-maragobus psql -X -U <usuario> -d <banco> -f /tmp/migracao-v1-1/01-pre-checagem.sql > pre-checagem-AAAA-MM-DD.txt
```

- Seção 1 deve dizer `OK: formato LEGADO`. Se disser `JA MIGRADO` ou `ESTADO PARCIAL`, **pare** e fale com a equipe.
- Seção 2: sem `flyway_schema_history` é o esperado para banco legado. Se existir, o Flyway já rodou:
  veja as versões listadas e **não** repita nada.
- Seções 5 e 6 devem ter 0 linhas. Duplicatas de reservas confirmadas fazem a V1_5 falhar; resolva
  conforme o `RUNBOOK_MIGRACAO_FLYWAY.md` antes de subir o backend.
- Guarde o arquivo: é o "antes".

### 2. Backup verificável (não pule)

Com o backend parado:

```powershell
docker exec postgres-maragobus pg_dump -U <usuario> -Fc -f /tmp/backup-pre-flyway.dump <banco>
docker cp postgres-maragobus:/tmp/backup-pre-flyway.dump ./backup-pre-flyway-AAAA-MM-DD.dump
docker exec postgres-maragobus pg_restore --list /tmp/backup-pre-flyway.dump

docker exec postgres-maragobus createdb -U <usuario> maragobus_conferencia
docker exec postgres-maragobus pg_restore -U <usuario> -d maragobus_conferencia --no-owner /tmp/backup-pre-flyway.dump
docker exec postgres-maragobus psql -U <usuario> -d maragobus_conferencia -c "select (select count(*) from advertencias) advertencias, (select count(*) from suspensoes) suspensoes, (select count(*) from usuarios) usuarios"
docker exec postgres-maragobus dropdb -U <usuario> maragobus_conferencia
```

Use `docker cp` (o `>` do PowerShell corrompe arquivo binário). Os números devem ser iguais aos do inventário
da pré-checagem. Guarde o `.dump` **fora do Git** (tem dados reais).

### 3. Ensaio completo numa cópia do banco real (recomendado)

Restaure o `.dump` num banco separado (como acima, com outro nome) e aponte o backend para ele
(`spring.datasource.url` com o nome da cópia) para ver o Flyway migrar e o Hibernate validar **sem risco**.
Só depois repita no banco real. Se o backend não subir na cópia, o problema aparece aqui e não em produção.

### Pré-requisito para subir o backend: `.env` e `JWT_SECRET_BASE64`

Copie `.env.example` para `.env` na raiz do projeto e preencha `POSTGRES_DB`, `POSTGRES_USER` e
`POSTGRES_PASSWORD` (o `.env` não vai para o Git). Defina também, no PowerShell da mesma sessão em que
subir o backend, uma chave JWT aleatória (apenas para teste local):

```powershell
$b = New-Object byte[] 32
[Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b)
$env:JWT_SECRET_BASE64 = [Convert]::ToBase64String($b)
```

### 4. Aplicar: subir o backend novo (Flyway migra uma única vez)

Antes, configure o `.env` (copie o `.env.example`) e a variável `JWT_SECRET_BASE64` (veja abaixo): sem ela o backend **não sobe**. Suba o backend. Confira no log o Flyway migrando de 1.0 para 1.10 e a aplicação iniciando sem erro de validação.
Depois consulte o histórico e registre no quadro final:

```powershell
docker exec postgres-maragobus psql -U <usuario> -d <banco> -c "select installed_rank, version, description, checksum, installed_on, success from flyway_schema_history order by installed_rank"
```

Esperado: baseline 1.0 e versões 1.1 a 1.10, todas com `success = t`.

### 5. Verificar

```powershell
docker exec postgres-maragobus psql -X -v ON_ERROR_STOP=1 -U <usuario> -d <banco> -f /tmp/migracao-v1-1/02-pos-verificacao.sql > pos-verificacao-AAAA-MM-DD.txt
```

Tudo `OK` e o comando termina sem erro. `ATENCAO` em "suspensões com menos de 3 advertências" pode
acontecer se o legado tinha ciclos incompletos: revise caso a caso. O inventário depois deve ter os mesmos
totais de advertências, solicitações e suspensões do "antes".

### 6. Testar o backend no banco migrado

1. Na pasta `backend`: `.\mvnw.cmd test` (precisa do Docker aberto para o Testcontainers). Registre o resultado.
2. Roteiro manual com dados fictícios, só em loopback (sem expor endpoints publicamente). A API agora exige
   login: veja `AUTENTICACAO_JWT.md` e `BOOTSTRAP_ADMIN.md`. Resumo: crie o primeiro ADMIN com o bootstrap,
   faça `POST /api/auth/login` (CPF e senha) e envie `Authorization: Bearer <accessToken>` nas chamadas
   abaixo (ADMIN para aprovar e definir duração; MOTORISTA para solicitar advertência):
   - aprovar a 3ª advertência de um aluno (`POST /api/solicitacoes-advertencia/{id}/aprovar`): nasce **uma** suspensão `PENDENTE_DURACAO` e **nenhuma reserva é cancelada**;
   - `GET /api/suspensoes` mostra a pendência;
   - como ADMIN, `POST /api/suspensoes/{id}/duracao`: vira `APLICADA`, reservas do período são canceladas com evento;
   - repetir a definição: esperado `409`.

## Se algo der errado

| Situação | O que fazer |
| --- | --- |
| Pré-checagem diz `ESTADO PARCIAL` ou `JA MIGRADO` sem histórico do Flyway | Não suba o backend novo. Reconciliar com a equipe (quem mexeu no banco e com qual versão) |
| O backend não sobe e o Flyway acusa falha numa versão | Leia o erro. Se a migration falhou, o banco volta ao estado anterior daquela versão (transação). Corrija a causa (ex.: duplicata de reservas) e suba de novo. Não apague linhas de `flyway_schema_history` sem a equipe |
| A verificação deu `FALHA` | Restaure o backup (abaixo), investigue e refaça |

Restaurar o backup (desfaz **tudo** gravado depois dele; backend parado):

```powershell
docker exec postgres-maragobus dropdb -U <usuario> <banco>
docker exec postgres-maragobus createdb -U <usuario> <banco>
docker exec postgres-maragobus pg_restore -U <usuario> -d <banco> --no-owner /tmp/backup-pre-flyway.dump
```

## Registro da execução (preencher)

| Campo | Valor |
| --- | --- |
| Data e hora | |
| Responsável | |
| Ambiente / banco | |
| SHA do repositório | |
| Versões aplicadas pelo Flyway (1.1 a 1.10) | |
| Checksums (de `flyway_schema_history`) | |
| Arquivo de backup e local | |
| Backup verificado (listagem e restauração)? | |
| Pré-checagem (arquivo) | |
| Pós-verificação (arquivo) | |
| Resultado do `.\mvnw.cmd test` | |
| Roteiro manual da etapa 6 | |
| Impedimento / observações | |
