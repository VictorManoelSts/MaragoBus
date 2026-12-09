# Migração de banco PostgreSQL legado do MaragoBus

## Objetivo e escopo

Adotar o Flyway em bancos criados com Hibernate `ddl-auto=update` e atualizar bancos já versionados. O procedimento operacional depende de backup restaurado, comparação do esquema e ensaio da cadeia na cópia. O ambiente de referência atual usa **PostgreSQL 15**, conforme o [Compose principal](../../docker-compose.yaml). O ensaio histórico da V1_1 usou **PostgreSQL 16**, esquema reduzido e dados sintéticos. Os resultados desse ensaio constam ao fim do guia. A execução no banco da equipe continua sem comprovação nas fontes.

Para uma **primeira instalação com volume vazio**, siga a [instalação do backend](../README.md#instalação-com-docker-compose). A API aplica as migrations automaticamente desde a V1_0. O inventário, os backups e as decisões de baseline deste runbook se destinam a bancos preexistentes.

As etapas até a V1_14 abaixo documentam o esquema executável atual e os ensaios históricos. A retirada das advertências está planejada na [transição da v1.3](#transição-prevista-da-v13).

## Pré-requisitos

- Tenha autorização, janela de manutenção, responsáveis pela aplicação e pelo banco, espaço para dump e restauração, e um destino isolado com PostgreSQL compatível para o ensaio. Use ferramentas cliente compatíveis com as versões de origem e destino. Ensaiar na mesma versão principal do alvo é parte da validação.
- Identifique o artefato a implantar e registre o SHA (`git rev-parse HEAD`). Confira URL JDBC efetiva, servidor, porta, banco, usuário, schema, perfis e sobrescritas do datasource e do Flyway. Os scripts de apoio pressupõem as tabelas em `public` e resolução dos nomes sem qualificação nesse mesmo schema.
- Garanta que a conta de migração tenha os privilégios e a titularidade necessários para alterar objetos existentes e criar os novos. Reserve acesso de restauração e mapeie owners, roles, grants e extensões.
- Se o destino verificado estiver no Compose definitivo, use a configuração do [`backend/.env.example`](../.env.example) conforme o [README](../README.md#2-gerar-o-ambiente-local). O Compose configura o banco e o usuário como `maragobus` e a URL JDBC interna como `jdbc:postgresql://postgres:5432/maragobus`. Para um ensaio com a API local em um destino isolado, configure a URL JDBC desse destino em `SPRING_DATASOURCE_URL` e gere uma chave `JWT_SECRET_BASE64` exclusiva na sessão que iniciará a API.

  ```powershell
  $bytesJwtEnsaio = New-Object byte[] 32
  [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytesJwtEnsaio)
  $env:JWT_SECRET_BASE64 = [Convert]::ToBase64String($bytesJwtEnsaio)
  ```

- Isole a cópia, restrinja a API a loopback nos testes locais e desabilite o consumidor de e-mail (`EMAIL_OUTBOX_HABILITADO=false`) e integrações externas. Confirme que a aplicação de ensaio aponta exclusivamente para a cópia.

## Identificação do estado do banco legado

Confirme a identidade da conexão antes de qualquer operação. Compare um dump somente de esquema com uma referência V1_0 criada em ambiente isolado a partir do mesmo artefato. Inventarie também objetos já existentes de versões posteriores. Compare tabelas, tipos, nulabilidade, defaults, sequências, chaves, checks, índices, funções e triggers. Investigue qualquer diferença material antes de seguir.

```sql
SELECT current_database(), current_user, current_schema(),
       inet_server_addr(), inet_server_port(), current_setting('server_version');
SHOW search_path;
SELECT to_regclass('public.flyway_schema_history') AS historico;
```

Se o histórico existir no schema efetivo, confira o tipo da entrada (baseline ou migration SQL), a descrição, os checksums, o sucesso e a ordem de instalação.

```sql
SELECT installed_rank, version, type, description, checksum, installed_on, success
FROM public.flyway_schema_history
ORDER BY installed_rank;
```

| Estado observado | Decisão |
| --- | --- |
| Schema de destino vazio e sem histórico | Criação nova. O Flyway começa pela V1_0. |
| Schema não vazio, sem histórico e compatível com V1_0 | Candidato a baseline 1.0, condicionado às verificações e ao ensaio. |
| Histórico coerente com o artefato e com o esquema | Valide o histórico e aplique somente as versões pendentes. |
| Histórico ausente com objetos posteriores, V1_1 parcial, histórico vazio ou divergente, falhas ou tabelas esperadas ausentes | Suspenda a subida. Determine quais mudanças ocorreram, de onde vieram e qual estado o esquema e os dados realmente representam. Reconcilie com a equipe e ensaie a correção. |

A seção 1 da pré-checagem identifica ausência, presença parcial ou presença das três colunas `suspensoes.status`, `suspensoes.justificativa` e `advertencias.suspensao_id`. As mensagens `OK: formato LEGADO` e `JA MIGRADO` se referem a esse recorte. A ausência do histórico também pode ocorrer em um schema vazio ou criado por outro processo. Se as tabelas esperadas estiverem ausentes, confirme o alvo antes de rodar o restante do script.

## Backup e verificação de restauração

Faça um primeiro backup para ensaio. Na janela final, pare o backend e os demais escritores, confirme a identidade da origem e repita o inventário e o backup para capturar o estado final antes de qualquer saneamento ou migração. Dimensione a janela para restaurar e validar o banco. Preserve também a configuração do ambiente e a versão anterior do backend.

Use `pg_dump -Fc -f`, confira o código de saída e preserve uma cópia protegida fora do banco e do Git. Se a origem verificada for o serviço `postgres` do Compose, execute `pg_dump` com `docker compose exec -T postgres`, grave o dump no contêiner e transfira com `docker compose cp postgres:/caminho/do/dump ./arquivo.dump`. Em ambos os casos, use o mesmo projeto e os mesmos argumentos de Compose do exemplo da próxima seção. Evite redirecionamento binário com `>` no PowerShell. Use credenciais por canal seguro.

```text
pg_dump -h <host-origem> -U <usuario> -d <banco-origem> -Fc -f <arquivo.dump>
pg_restore --list <arquivo.dump>
createdb -h <host-isolado> -U <usuario> -T template0 <banco-conferencia>
pg_restore --exit-on-error -h <host-isolado> -U <usuario> -d <banco-conferencia> --no-owner <arquivo.dump>
```

Substitua os valores entre `< >` antes de usar exemplos de comandos neste guia. Use um banco novo para a conferência. `--list` verifica a leitura do catálogo do arquivo. A prova operacional exige restaurar, conferir o código de saída e comparar esquema e dados com o inventário capturado no mesmo estado da origem. `--no-owner` é uma conveniência da cópia. Verifique separadamente a estratégia de owners e grants para o ambiente real. Roles e tablespaces são objetos do cluster e exigem tratamento próprio quando usados.

```sql
SELECT (SELECT count(*) FROM advertencias) AS advertencias,
       (SELECT count(*) FROM suspensoes) AS suspensoes,
       (SELECT count(*) FROM usuarios) AS usuarios;
```

Compare também solicitações por status, reservas, eventos e outros dados críticos. Dê à cópia de migração um nome distinto e preserve o dump original. Limpe os bancos descartáveis apenas após confirmar o destino e guardar as evidências necessárias.

## Pré-checagens de integridade

Execute a partir de `backend`, com o cliente `psql` apontado para o destino verificado. Use o comando abaixo quando o cliente tiver acesso ao banco pela rede e o script estiver disponível no sistema de arquivos local.

```text
psql -X -v ON_ERROR_STOP=1 -h <host> -U <usuario> -d <banco> -f scripts/migracao-v1-1/01-pre-checagem.sql
```

Se o destino verificado for o banco `maragobus` do Compose definitivo, execute os comandos a seguir a partir de `backend`. O primeiro copia a pré-checagem para o serviço `postgres` e o segundo usa o cliente do próprio serviço:

```text
docker compose -p docker-compose --env-file .env -f ../docker-compose.yaml cp scripts/migracao-v1-1/01-pre-checagem.sql postgres:/tmp/01-pre-checagem.sql
docker compose -p docker-compose --env-file .env -f ../docker-compose.yaml exec -T postgres psql -X -v ON_ERROR_STOP=1 -U maragobus -d maragobus -f /tmp/01-pre-checagem.sql
```

Guarde a saída e confira o status do processo. A [pré-checagem](../scripts/migracao-v1-1/01-pre-checagem.sql) é de leitura e usa metacomandos do `psql`. Ela inclui histórico, totais de usuários, solicitações por status, advertências e suspensões por duração, além do inventário por aluno. A seção 5 lista origens de suspensão sem aprovação, ciclos com saldo fora de 0 a 2 e advertências aprovadas sem data de análise. A seção 6 contém a consulta integral do runbook antigo, reproduzida aqui por ser um bloqueio da V1_5.

```sql
SELECT aluno_id, data_utilizacao, count(*)
FROM reservas
WHERE status_reserva = 'CONFIRMADA'
GROUP BY aluno_id, data_utilizacao
HAVING count(*) > 1;
```

Espere zero linhas nas seções 5 e 6. O script pode terminar com sucesso mesmo quando lista anomalias. A seção 6 pula a consulta se `reservas` estiver ausente. Verifique a existência da tabela antes de interpretar a saída. Os agregados de ciclos usam solicitações aprovadas como aproximação. Confirme que cada aprovação tem a advertência esperada, que as origens e referências existem e que a ordem cronológica sustenta os vínculos.

Verifique unicidade de CPF e da combinação curso, faculdade e modalidade, nulabilidade e referências dos objetos de V1_0. Confira contra os valores aceitos na V1_5 os status das reservas e eventos, tipos de evento e ações do histórico da distribuição. Revise publicações legadas com data de publicação e autor ausente, itens sem referências e snapshots esperados. Se já existirem tabelas de cadastro ou outbox, verifique o esquema e o histórico antes de consultar seus dados. Revise colisões de cadastro aberto nos predicados da V1_3 e a compatibilidade de estados e campos com a V1_10.

Cheque também colisões de e-mail em `usuarios` pela expressão exata do índice da V1_9. A consulta abaixo retorna somente totais por grupo em conflito.

```sql
SELECT count(*) AS total
FROM usuarios
GROUP BY lower(btrim(email))
HAVING count(*) > 1;
```

Confira se os bloqueios de calendário têm data, motivo, autor válido e instante de cadastro para o backfill da V1_14. Registre achados, decisões e nova pré-checagem após o saneamento.

## Estratégia de baseline Flyway

A [configuração principal](../src/main/resources/application.properties) habilita Flyway em `classpath:db/migration`, com `baseline-on-migrate=true`, `baseline-version=1.0` e Hibernate `ddl-auto=validate`. Confira as propriedades efetivas no ambiente. A configuração padrão da [suíte de testes](../src/test/resources/application.properties) usa Flyway desabilitado e `create-drop`, com overrides em testes específicos. Execute os testes com datasource dedicado, pois o perfil de testes pode recriar o schema.

Em schema legado não vazio, compatível com V1_0 e sem histórico, a primeira inicialização registra o baseline em 1.0, pula o SQL da V1_0 e aplica V1_1 a V1_14. O baseline registra um ponto de partida e pressupõe que os objetos e dados que a cadeia usa já estão presentes e compatíveis. Em schema vazio, a V1_0 é executada como migration SQL. Em banco versionado, use o histórico existente para determinar as pendências e valide-o com o mesmo conjunto de migrations e configuração do deploy.

Deixe a aplicação do SQL versionado a cargo do Flyway. Preserve os arquivos já aplicados e seus checksums. Qualquer divergência de histórico ou schema exige investigação e plano revisado na cópia antes de uma intervenção. Evite criar baseline artificial mais alto, executar migrations à mão no legado ou editar entradas de histórico para forçar a subida.

## Ordem das migrations existentes

A ordem abaixo segue as versões numéricas do Flyway. Os arquivos estão em [db/migration](../src/main/resources/db/migration/).

| Versão | Efeito |
| --- | --- |
| V1_0 | Schema inicial de usuários, catálogo, perfis, calendário, reservas e eventos, disciplina, avisos e distribuição. |
| V1_1 | Modelo de suspensão pendente de duração e vínculos legados das advertências. |
| V1_2 | Auditoria administrativa com eventos imutáveis. |
| V1_3 | Cadastro público e outbox de e-mail, com unicidade parcial para solicitações abertas. |
| V1_4 | Data do fato opcional na solicitação de advertência. |
| V1_5 | Checks de reservas, eventos e ações de distribuição, índice único parcial de reservas confirmadas, eventos e publicações imutáveis, backfill de publicações e triggers de revisão operacional. |
| V1_6 | Estado de autenticação do usuário, com flags de habilitação e bloqueio. |
| V1_7 | Sessões autenticadas, refresh tokens e revogação de sessões por indisponibilidade da conta. |
| V1_8 | Flag de alteração obrigatória de senha. |
| V1_9 | Verificação de e-mail, estado de ativação, unicidade de e-mail normalizado, backfill do e-mail verificado quando há cadastro aprovado correspondente, tokens de ações de conta e tentativas de recuperação. |
| V1_10 | Processamento da outbox, com tentativas, agendamento e estado terminal. Limpa destinatário e payload de registros terminais legados e converte `FALHA` em `FALHA_DEFINITIVA`. |
| V1_11 | Limite de três reemissões e índice para solicitações pendentes vencidas. |
| V1_12 | Curso ofertado, semestre positivo e ponto de embarque opcionais no cadastro. |
| V1_13 | Senha pode ser nula apenas com ativação pendente. |
| V1_14 | Estado e versão do bloqueio de calendário, reativação e histórico imutável. Cria um evento `BLOQUEIO` para cada registro legado existente. Exclusões físicas anteriores ficam fora do backfill. |

A V1_1 adiciona `suspensoes.status` (modelo com `APLICADA` e `PENDENTE_DURACAO`) e `justificativa`. Inicializa o status legado como `APLICADA` e remove o default usado nessa inicialização. Torna opcionais `duracao`, `data_inicio`, `data_fim`, `administrador_responsavel_id` e `data_hora_aplicacao`. Adiciona a FK `advertencias.suspensao_id`, vincula a advertência de origem e tenta associar as duas aprovações restantes por ciclo e por aluno, sem apagar linhas. O SQL ordena ciclos por data de aplicação e ID, e as demais advertências por data de análise e ID. O vínculo exige data de análise até a aprovação da origem. Inconsistências cronológicas exigem revisão dos vínculos.

## Tratamento de dados incompatíveis

- Para reservas confirmadas duplicadas, identifique o estado correto de cada reserva a partir da evidência operacional. Planeje o ajuste com a equipe, registre a decisão e preserve o histórico e os eventos correspondentes. Evite exclusão em massa ou escolha automática pela primeira linha.
- Para solicitações ou ciclos inconsistentes, valide origem, aluno, aprovações e datas. Corrija somente com evidência e autorização. Registre exceções e critérios de aceite para legados incompletos.
- Investigue colisões de identidade e e-mail com os responsáveis. Revise valores fora dos CHECKs, referências órfãs, campos obrigatórios da outbox e lacunas de autoria do calendário com as regras de domínio e os SQLs da versão correspondente. A manutenção de tabelas imutáveis exige um plano que preserve a trilha de auditoria.
- Ensaie cada correção em uma cópia restaurada. Registre o antes e o depois, a quantidade de linhas afetadas e a aprovação. Aplique ao alvo somente sob manutenção e com backup restaurável. Repita as consultas. Guarde um novo ponto de restauração após o saneamento se ele fizer parte do plano de recuperação.

## Procedimento de migração

1. Restaure uma cópia isolada do legado e execute as pré-checagens. Com a aplicação da versão a implantar, ensaie o saneamento, o baseline ou a retomada de versões e a cadeia completa de pendências. Colete os logs do Flyway, a validação do Hibernate, o histórico e os resultados funcionais. Corrija problemas na cópia antes de autorizar o alvo.
2. Durante a janela no alvo autorizado, bloqueie escritores e consumidores, confirme origem, artefato e propriedades, capture a pré-checagem final e obtenha o backup com restauração verificada. Aplique somente o saneamento já aprovado e ensaiado. Compare o estado final com as condições validadas na cópia.
3. Inicialize uma instância controlada do backend com Flyway habilitado e Hibernate em validação. Mantenha tráfego e efeitos externos suspensos. Durante a conferência, desabilite o consumidor de e-mail e configure `maragobus.reservas.fechamento-ponto-inativo.cron=-` para impedir cancelamentos pelo agendamento. Acompanhe código de saída ou estado da instância, logs, versões aplicadas e health. Banco legado compatível sem histórico deve registrar baseline 1.0 seguido das migrations 1.1 a 1.14 com sucesso.
4. Execute as verificações posteriores. Libere a operação somente após os critérios de aceite. Registre as evidências e a decisão.

## Verificações posteriores

- Repita a consulta de histórico. Confira versões, tipo, ordem, data, sucesso e checksums esperados, considerando a diferença entre baseline e execução SQL. Confirme a validação do Flyway e a inicialização com Hibernate em `validate`.
- Para uma migração a partir do estado pré-V1_1, rode a [pós-verificação](../scripts/migracao-v1-1/02-pos-verificacao.sql) antes de liberar escritas. O script usa tabela temporária, exige permissão para criá-la e usa sessões com resolução em `public`. Ele verifica colunas, FK para suspensões, preservação das suspensões aplicadas e de seus dados, vínculos das origens, limites de advertências por suspensão, ausência de cruzamentos entre alunos e aprovação das advertências vinculadas. Em banco já operado com V1_1, a validação de que todas as suspensões são `APLICADA` pode reprovar pendências legítimas. Nessa situação, compare apenas a população legada usando o inventário correspondente e revise os demais invariantes.

  ```text
  psql -X -v ON_ERROR_STOP=1 -h <host> -U <usuario> -d <banco> -f scripts/migracao-v1-1/02-pos-verificacao.sql
  ```

- Registre a saída e o código de retorno. `FALHA` aborta com `ON_ERROR_STOP`. Revise cada `ATENCAO` por ciclo incompleto antes de aceitar. Compare os totais de solicitações, advertências, suspensões e usuários com o antes, descontando somente mudanças autorizadas e registradas. Compare também distribuição de vínculos e valores preservados. O script é dirigido à V1_1, por isso verifique adicionalmente índices, CHECKs, FKs, triggers e backfills das versões aplicadas. Repita a consulta de duplicatas confirmadas e confira, quando aplicável, publicações versionadas, e-mails normalizados, estados terminais da outbox e eventos de bloqueio da V1_14.
- Execute `.\mvnw.cmd test` a partir de `backend`, com Docker disponível para Testcontainers e configuração isolada. Registre o resultado. A suíte não substitui o ensaio end-to-end na cópia do legado.
- Na cópia migrada, com dados fictícios e API local, use o [bootstrap de ADMIN](BOOTSTRAP_ADMIN.md) se necessário. Faça `POST /api/auth/login` com CPF e senha e use `Authorization: Bearer <accessToken>` conforme o [guia de autenticação](AUTENTICACAO_JWT.md). Como MOTORISTA, solicite uma advertência. Como ADMIN, aprove a terceira com `POST /api/solicitacoes-advertencia/{id}/aprovar`. Confira uma suspensão `PENDENTE_DURACAO` em `GET /api/suspensoes` e nenhum cancelamento nessa etapa. Aplique a duração com `POST /api/suspensoes/{id}/duracao`, confirme o estado `APLICADA` e os cancelamentos com eventos no período. Repita a definição e espere HTTP 409.

## Recuperação em caso de falha

Mantenha a aplicação e os escritores parados. Preserve logs, inventários e histórico, identifique a migration ou etapa que falhou e confirme o estado real. O PostgreSQL reverte alterações de uma migration transacional com falha dentro da própria transação. Baseline, versões anteriores já concluídas e outras etapas da operação podem permanecer. Uma falha do Hibernate também pode ocorrer depois de concluídas as migrations.

Corrija a causa na cópia e só retome se o esquema, os dados e o histórico forem coerentes e a retomada tiver sido ensaiada. Em caso de checksum divergente, histórico parcial ou verificação funcional reprovada, suspenda a liberação e decida com a equipe entre correção auditada e restauração. Evite `repair` ou alteração manual do histórico como resposta automática.

Para voltar ao ponto anterior, restaure o dump verificado em um banco novo com a estratégia de owners e grants do ambiente. Preserve o banco que falhou para análise, quando viável. Valide a restauração, aponte para ela a versão anterior compatível da aplicação e confirme saúde e inventário antes de liberar tráfego. A restauração retorna ao instante do dump. Se houve gravações posteriores, preserve-as e delibere sobre sua reconciliação antes do corte. A recriação destrutiva do banco original exige autorização específica e verificação de alvo, backup e conexões.

## Cuidados com credenciais e dados pessoais

Mantenha `.env`, JWT, tokens, senhas, dumps e saídas brutas fora do Git. Use armazenamento cifrado, acesso restrito e a retenção autorizada. Dumps e logs podem conter nomes, CPFs, endereços, identificadores, hashes e conteúdo de outbox. O inventário por aluno contém nomes. Guarde evidências detalhadas em canal restrito, compartilhe apenas totais e evidências com dados pessoais e segredos suprimidos, e descarte cópias temporárias conforme a política do ambiente.

## Evidências históricas do ensaio V1_1

O guia histórico da V1_1 registra execução manual da V1_1 em **PostgreSQL 16 descartável**. A [massa sintética](../scripts/migracao-v1-1/00-ensaio-dados-legados.sql) reduz o esquema às tabelas relevantes, usa quatro alunos, intercala horários de dois alunos, cobre ciclos completos e abertos e inclui pedidos recusado e pendente. O script executa `DROP TABLE ... CASCADE` e só verifica se o nome do banco contém `ensaio`. Use exclusivamente uma instância isolada e um banco descartável, com o destino confirmado.

Para reproduzir esse ensaio isolado, crie um banco descartável como `maragobus_ensaio`, execute via `psql -X -v ON_ERROR_STOP=1 -f` a massa sintética, a pré-checagem, o [SQL da V1_1](../src/main/resources/db/migration/V1_1__suspensao_pendente_duracao.sql) e a pós-verificação, nessa ordem. A tabela `ensaio_esperado` permite conferir o vínculo de cada advertência. Repita a V1_1 e a pós-verificação se for reproduzir o teste de reaplicação descrito na origem. A execução manual deste SQL destina-se apenas a esse ensaio isolado.

| Evidência | Situação |
| --- | --- |
| Detecção do formato legado e das colunas pós-V1_1 e exibição do histórico quando presente | Verificada segundo o guia histórico. |
| Aplicação isolada da V1_1 | Verificada no PostgreSQL 16 com quatro suspensões `APLICADA`, 16 advertências, 12 vínculos corretos, quatro livres e nenhuma perda registrada. |
| Segunda execução do SQL da V1_1 na mesma massa | Sem alteração observada no ensaio histórico. Esse resultado é específico da massa e do estado ensaiado. |
| Baseline e cadeia completa sobre cópia fiel do banco da equipe, restauração operacional e execução real | Procedimentos documentados. As fontes não registram sua conclusão. O histórico antigo aponta pendência para V1_2 a V1_10 e para a subida no banco da equipe. A cadeia de referência deste guia vai até V1_14. |
| Suíte Maven e roteiro funcional no contexto da migração da equipe | Pendentes no registro histórico. |

### Registro de uma execução futura

| Campo | Preenchimento |
| --- | --- |
| Data, hora, responsável e janela | |
| Ambiente, banco, schema e versão do PostgreSQL | |
| SHA e artefato implantado | |
| Backup, local protegido, horário do ponto de recuperação e resultado da listagem e restauração | |
| Inventário e pré-checagem, achados, saneamento e aprovação | |
| Baseline, versões aplicadas, checksums e resultado da validação | |
| Pós-verificação, health, testes Maven e roteiro funcional | |
| Decisão de liberação ou recuperação, impedimentos e observações | |

## Proveniência da consolidação

Os dois documentos de origem podem ser consultados no histórico local do Git.

```text
git show 24222817d1cd7ce6ca15a9812b47c57e890b5ea8:backend/docs/migracao-v1-1-suspensao.md
git show 24222817d1cd7ce6ca15a9812b47c57e890b5ea8:backend/docs/RUNBOOK_MIGRACAO_FLYWAY.md
```

O runbook anterior termina após a consulta de duplicatas. O procedimento de recuperação veio do guia histórico e foi adaptado para restauração em destino novo.

## Transição prevista da v1.3

A `V1_15` é a etapa de expansão. Ela cria `suspensoes_administrativas`, `dias_suspensao` e `eventos_suspensao` em paralelo a `suspensoes`. O fluxo atual continua gravando apenas nas tabelas legadas. A visão `suspensoes_legadas_para_corte` resolve o aluno e o administrador das suspensões aplicadas e reflete as gravações feitas até o corte. A visão preserva o valor original da duração e só fornece o valor normalizado para durações conhecidas. Ausência de dados e durações fora do intervalo, como `QUINZE_DIAS`, exigem reconciliação antes da importação. A expansão mantém os eventos de reserva e o histórico nas tabelas de origem.

Realizar a importação e a retirada das advertências em uma migration posterior à `V1_15`. Pausar as escritas do fluxo legado antes de ler a visão para o backfill. O instante de corte e o histórico do calendário são necessários para reconstruir estados e dias cumpridos. Essa separação evita manter duas cópias operacionais da mesma suspensão durante a transição. Antes de remover as tabelas de origem, remover também a visão de inventário e validar que cada suspensão aplicada tem um destino auditado.

O índice parcial impede duas suspensões abertas para o mesmo aluno. A coluna `versao` protege atualizações concorrentes do registro principal. Na etapa de integração, gravar mudanças nas datas e nos eventos na mesma transação da suspensão e proteger o agregado com o lock do aluno. Verificações de conta ativa, papel do usuário e calendário permanecem nos comandos de aplicação e recálculo.

Preservar os checksums de todas as migrations publicadas, inclusive em instalações do zero. Uma falha de DDL na expansão deve reverter a transação da Flyway. Após a expansão bem-sucedida, o binário anterior continua compatível com as tabelas legadas. Após o corte destrutivo, o retorno exige recuperar o banco e o binário correspondentes conforme o plano de restauração.

1. **Inventariar em cópia restaurável.** Conferir tabelas, FKs, constraints, índices, views, triggers e dependências ORM, além de ensaios, fixtures e auditoria de advertências. Inventariar cada suspensão com aluno e administrador originais, estado, duração, datas, justificativa, eventos e cancelamentos relacionados. Fixar o instante de corte e conferir o calendário e seu histórico. Identificar a massa de teste por procedência verificável. Ambiguidades de identidade, datas, atribuição ou coexistência de suspensões devem bloquear a transição até reconciliação auditada.
2. **Transformar suspensões antes de retirar vínculos.** Preservar IDs, aluno, autoria, instantes e justificativas disponíveis de suspensões `APLICADA`. Classificá-las no corte como `PROGRAMADA`, `ATIVA` ou `ENCERRADA` conforme as datas efetivas, usando as fronteiras da v1.3 sem recalcular retroativamente os dias já cumpridos nem aplicar novos cancelamentos de períodos passados. Para períodos em aberto, preservar o início legítimo e recompor apenas o saldo quando necessário para satisfazer as novas regras. Registrar a importação como evento de origem SISTEMA, com proveniência e mudança de estado, sem atribuir ações inexistentes a um administrador. Lacunas históricas devem ser resolvidas com fontes verificáveis ou manter o dado ausente explicitamente na projeção histórica, sem preencher justificativas ou autoria fictícias. Pendências `PENDENTE_DURACAO` nunca aplicadas saem da operação e da consulta do aluno. Preservar seu registro de descontinuação apenas na auditoria de migração de suspensões, sem referências ou conteúdo de advertência.
3. **Instalar as novas garantias.** Criar o armazenamento de datas operacionais e eventos imutáveis, backfill, chaves e índices previstos no §16 da especificação. Verificar duração, reconciliação do saldo, unicidade de suspensão programada ou ativa e integridade do histórico antes de remover o vínculo de origem. Preservar eventos e estados das reservas já canceladas.
4. **Retirar advertências.** Remover FK, unicidade e coluna `suspensoes.advertencia_origem_id` após o backfill. Remover `advertencias` antes de `solicitacoes_advertencia` e eliminar dependências restantes explicitamente. Inventariar e remover também eventos exclusivos do fluxo de advertências, como `DECISAO_ADVERTENCIA`, e referências em eventos correlatos, preservando os fatos das suspensões e a auditoria dos demais módulos. Para a trilha protegida, planejar transformação pontual dentro da migration e restabelecer as proteções append-only na mesma transação. Remover registros de teste de advertências junto com os dados legados. Retirar as rotas, mapeamentos, regras, contadores, geração automática e dados de teste do pacote de implementação. Os ensaios antigos permanecem reproduzíveis pela revisão correspondente no Git.
5. **Verificar e liberar.** Ensaiar instalação do zero e upgrade sobre cópia representativa, incluindo suspensões passadas, em curso, futuras, pendências e massa sintética. Conferir checksums e ausência de objetos ou registros de advertências no esquema operacional. Comparar as suspensões aplicadas e eventos de reserva antes e depois, validar os invariantes e executar os [critérios de aceite da v1.3](MaragoBus_Especificacao_Tecnica_Funcional_Backend_v1_3.md#23-estratégia-de-testes). Em falha durante o DDL transacional, reverter a operação e corrigir o diagnóstico. Após a retirada dos dados, eventual retorno à aplicação anterior depende de restauração coordenada do backup e do binário compatível. Ensaiar a restauração antes da liberação.
