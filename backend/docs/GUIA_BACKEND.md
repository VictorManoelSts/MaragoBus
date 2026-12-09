# MaragoBus | Guia do backend

## 1. Preparar o computador e o clone

Use os [pré-requisitos e o comando de clone do README](../README.md#1-preparar-e-clonar). No Windows e no macOS, abra o Docker Desktop e aguarde o daemon ficar disponível. No Linux, use Docker Engine com o plugin Compose.

Clone o repositório, abra um terminal no clone e entre em `backend`. Os comandos Docker deste guia partem desse diretório e apontam para o [Compose definitivo](../../docker-compose.yaml), na raiz do clone, com o projeto `docker-compose` e o arquivo `backend/.env`.

```text
cd backend
java -version
docker compose version
docker info
```

Se o Windows não reconhecer `docker`, reabra o terminal após instalar o Docker Desktop. Em uma instalação por usuário, localize `docker.exe` na pasta do Docker Desktop e adicione `resources/bin` ao PATH do terminal. Confira novamente com `docker compose version`.

A configuração local usa a porta `18083`, publicada somente em loopback. Se estiver ocupada, libere-a antes de iniciar o projeto.

## 2. Gerar as credenciais locais

Use o bloco de [geração do ambiente no README](../README.md#2-gerar-o-ambiente-local) para o seu terminal. O PostgreSQL usa a senha do ambiente para criar o usuário na primeira inicialização de um volume vazio. Depois disso, a senha do usuário fica registrada no banco persistido no volume. Editar o `backend/.env` ou recriar os contêineres não muda a senha persistida. Guarde o `.env` da instalação junto à referência do volume, em local protegido.

## 3. Construir o JAR, a imagem e iniciar o banco

```powershell
.\mvnw.cmd -DskipTests clean package
docker compose -p docker-compose --env-file .env -f ../docker-compose.yaml config -q
docker compose -p docker-compose --env-file .env -f ../docker-compose.yaml build api
docker compose -p docker-compose --env-file .env -f ../docker-compose.yaml up -d --wait postgres
```

No Linux/macOS, execute o Maven com `./mvnw -DskipTests clean package`. O Dockerfile usa o JAR `target/maragobus-0.0.1-SNAPSHOT.jar` do checkout. A primeira subida da API aplica o Flyway ao banco PostgreSQL 15 e o Hibernate valida o esquema. O PostgreSQL fica na rede interna e grava em `docker-compose_postgres_data`. Se o build reclamar que o JAR não existe, confira a saída do Maven e o diretório atual.

**Fala** — “O mesmo checkout produz o JAR e a imagem. As migrations criam o esquema e o Hibernate valida a estrutura antes de atender requisições.”

## 4. Criar o primeiro ADMIN

Em um banco sem ADMIN, siga o [bootstrap no Docker Compose](BOOTSTRAP_ADMIN.md#provisionar-no-docker-compose). Ele usa um contêiner temporário, depois orienta a iniciar a API normal e fazer o primeiro login. Se o banco já tem ADMIN, suba a API normal com `docker compose -p docker-compose --env-file .env -f ../docker-compose.yaml up -d --wait` e entre com a senha vigente.

## 5. Abrir Swagger e configurar o Postman

1. No Postman Desktop, clique em **Import** e selecione a [coleção](postman/docker-compose.postman_collection.json) e o [ambiente](postman/docker-compose.postman_environment.json). No seletor no alto à direita, escolha **docker-compose**.
2. Abra **Environments → docker-compose**. Confira `baseUrl` (padrão `http://127.0.0.1:18083`) e preencha os valores locais abaixo na coluna **Value** (ou **Current value** nas versões anteriores). Clique em **Save** se aparecer. Mantenha os valores compartilhados vazios.
3. Abra **Collections → MaragoBus | docker-compose**, expanda a pasta, selecione a requisição e clique em **Send**. Abra **Body** para editar o JSON e **Test Results** para conferir os testes. A consulta **00.01** deve retornar `200` com `status: UP`.

| Variáveis | O que preencher |
|---|---|
| `cpfAdmin`, `senhaAdmin` | CPF e senha definitiva. Na primeira instalação, informe aqui a senha nova que vai definir. |
| `senhaAdminInicial` | Senha usada no bootstrap, somente na primeira instalação. |
| `cpfAluno`, `senhaAluno` | CPF válido com 11 dígitos e senha. Use o mesmo par no cadastro e no login. |
| `cpfMotorista`, `senhaMotorista` | CPF válido com 11 dígitos e senha. Use uma conta existente ou cadastre uma na etapa 04. |

Use CPFs distintos e e-mails livres para os novos cadastros. O login salva o token do perfil e **Authorization** já está configurada para usá-lo. Guarde credenciais, tokens e respostas de login no ambiente local.

Envie as operações de escrita individualmente com **Send**. Se usar o **Collection Runner**, selecione somente a pasta **00 — Verificar ambiente**, que contém as consultas públicas. O Swagger está em `http://127.0.0.1:18083/swagger-ui/index.html`.

## 6. Validar os fluxos por perfil

1. **Entrar como ADMIN.** Em banco preparado, abra **01 — Login ADMIN** e envie **01.05** com a senha definitiva. Espere `200` e envie **01.06** para conferir o perfil e a sessão liberada. Somente na primeira instalação, siga o [procedimento de bootstrap](#4-criar-o-primeiro-admin) e envie **01.01–01.04** na API normal. Espere `200`, `200` com troca obrigatória, `403` e `204`, respectivamente. Continue em **01.05**.
2. **Preparar os vínculos.** Em **02.01–02.04**, confira os nomes na aba **Body** e envie na ordem. Cada `201` salva um ID. A oferta usa os IDs do curso e da faculdade. Para reaproveitar o catálogo, use **02.05–02.08** e preencha no ambiente `cursoOfertadoId` e `pontoEmbarqueId` de registros ativos.
3. **Cadastrar ALUNO.** Em **03.01 → Body**, ajuste nome, telefone, endereço, e-mail e semestre. Mantenha as referências ao CPF, à senha, à oferta e ao ponto. Clique em **Send** e espere `201`. Envie **03.02** para conferir o aluno pelo ID capturado.
4. **Preparar MOTORISTA.** Se precisar cadastrar, ajuste os dados pessoais em **04.01 → Body**, envie e espere `201`. **04.02** consulta a conta pelo ID capturado e **04.03** lista os usuários. Se já houver motorista, use as credenciais dele no ambiente.
5. **Entrar como ALUNO.** Para um aluno já cadastrado, comece em **05.01** com o CPF e a senha da conta. Após o `200`, envie **05.02**. O script valida e salva `alunoId` a partir de `id` na raiz da resposta. Em `perfilAluno`, lê `cursoOfertadoId`, `cursoId`, `faculdadeId` e `pontoEmbarquePadraoId`, que é salvo como `pontoEmbarqueId`. Os IDs são recuperados mesmo com essas variáveis inicialmente vazias.
6. **Criar reserva.** Envie **06.01** para ver o painel. Dentro da janela de reservas, envie **06.02**. Espere `200` e `statusReserva: CONFIRMADA`. A resposta salva `reservaId` e `dataViagem`. Use **06.03** para ver o histórico.
7. **Visualizar como MOTORISTA.** Envie **07.01** e espere `200`. Envie **08.01** para o resumo e **08.02** para a lista de passageiros. Os filtros usam a data, a faculdade e o ponto da reserva. Confira o nome do aluno e o `reservaId` na resposta.
8. **Validar permissões e encerrar.** **09.01–09.02** retornam `401` sem token e `403` com token de ALUNO na rota do ADMIN. **09.03** exige um CPF de motorista já cadastrado e um e-mail livre para verificar `409`. **09.04–09.05** retornam `400` por dados inválidos. Cada `204` em **10.01–10.03** encerra a sessão do perfil e limpa seu token local.

Se a sessão expirar, reenvie o login do perfil correspondente. Em um erro inesperado, confira o status e a mensagem no corpo da resposta.

## 7. Trabalhar com a janela de reservas

A janela abre **às 17h do dia de transporte anterior**, inclusive, e fecha **às 11h do dia de utilização**, exclusive, no fuso **America/Maceio**. Sábados, domingos e datas cadastradas como sem funcionamento ficam fora do calendário de transporte. Por exemplo, para uma segunda-feira sem bloqueio com a sexta anterior em funcionamento, a janela vai de sexta às 17h até segunda às 11h. A criação usa o horário real do servidor e depende de conta ativa, vínculo e ponto ativos, ausência de suspensão para a data e inexistência de outra reserva confirmada. O POST recebe o ponto e escolhe a data de utilização no servidor.

Fora da janela, valide cadastros, logins, sessão, perfil, painel, histórico e as validações da pasta 09. Uma tentativa manual de reserva fora da janela com vínculos válidos retorna `409` por regra de negócio. Execute as consultas do motorista com uma data útil sem bloqueio em `dataViagem`. Um grupo sem reservas confirmadas retorna lista vazia e total zero. Para verificar um passageiro fora da janela, crie a reserva antes, enquanto a janela estiver aberta, preserve o volume e reutilize a data e os filtros. Para consultar outra data depois de uma reserva, limpe `reservaId` no ambiente para desativar a conferência específica daquele passageiro.

A v1.3 prevê que uma suspensão aplicada antes das 11h em dia operacional inclua a data corrente. Aplicações a partir das 11h ou em dia sem operação começam no próximo dia operacional. O ambiente deste guia executa o fluxo legado. Consulte o [contrato previsto e as rotas atuais](API_BACKEND.md#suspensões-e-advertências-no-checkout).

## 8. Executar testes, parar e reiniciar

Para rodar a suíte completa, mantenha o daemon Docker disponível. O Testcontainers sobe bancos próprios PostgreSQL 15 para as integrações.

```powershell
.\mvnw.cmd test
```

Em Linux/macOS, use `./mvnw test`. A [documentação de testes](../src/test/README.md) descreve a cobertura.

Para parar e retomar sem perder o banco:

```text
docker compose -p docker-compose --env-file .env -f ../docker-compose.yaml stop
docker compose -p docker-compose --env-file .env -f ../docker-compose.yaml up -d --wait
```

Para remover os contêineres e redes deste projeto com o banco preservado, use `docker compose -p docker-compose --env-file .env -f ../docker-compose.yaml down` sem opções de remoção de volumes. Retome com o mesmo `.env` e o mesmo nome de projeto. Após mudar código, reconstrua o JAR e a imagem antes de subir a API.

## Diagnosticar a instalação

Em `backend`, consulte o estado dos contêineres, inclusive os parados, e os logs recentes.

```text
docker compose -p docker-compose --env-file .env -f ../docker-compose.yaml ps -a
docker compose -p docker-compose --env-file .env -f ../docker-compose.yaml logs --tail=100 postgres api
```

| Sintoma | O que verificar |
| --- | --- |
| `Connection refused` ao acessar a API | Confira se a API está em execução e publica `127.0.0.1:18083`. Se houver conflito de porta, libere-a antes de tentar novamente. Durante o bootstrap, consulte o terminal da API temporária. |
| `Connection refused` na conexão JDBC | No Compose, confira se `postgres` está saudável e se a URL é `jdbc:postgresql://postgres:5432/maragobus`. Na execução local, confira se o banco aceita conexões no host e na porta da URL JDBC. |
| `password authentication failed` | Confira o usuário e a senha da API. No Compose, o usuário é `maragobus`. Restaure o valor de `MARAGOBUS_POSTGRES_PASSWORD` correspondente ao banco persistido e confira se uma variável do terminal está sobrescrevendo o `.env`. O teste `pg_isready` verifica disponibilidade e pode indicar que o banco aceita conexões mesmo com senha incorreta. |
| `Exited (1)` | Leia os logs do serviço que saiu e corrija a causa indicada, como credenciais, erro de migração ou dados de bootstrap inválidos. O contêiner temporário é removido ao sair. Consulte a saída no terminal usado para iniciá-lo. |
| Falha no health | Abra <http://127.0.0.1:18083/actuator/health> e aguarde HTTP `200` com `status: UP`. Se `up --wait` falhar, consulte o estado e os logs. Para HTTP `503` ou `DOWN`, confira a conexão com o banco. Se a API não responder, siga o diagnóstico de `Connection refused`. |

### Recuperar sem perder dados

- Preserve o volume `docker-compose_postgres_data`, o nome do projeto `docker-compose` e uma cópia protegida do `.env` correspondente, incluindo as chaves da aplicação. Antes de intervir no banco, faça um backup e verifique se pode restaurá-lo.
- Se perdeu a senha original, use uma conta autorizada do PostgreSQL para redefinir a senha do usuário `maragobus` de forma interativa, por exemplo com `\password maragobus` no `psql`. Atualize `MARAGOBUS_POSTGRES_PASSWORD` no `.env` com o mesmo valor. Mantenha senhas e tokens fora de chamados e logs compartilhados.
- Após corrigir a configuração, execute novamente `up -d --wait` com o mesmo arquivo e projeto. O Compose pode recriar os contêineres mantendo o volume. Para pausar, use `stop`. Evite opções ou operações que removam o volume.

## Alternativa de execução local com Maven

Para rodar a API diretamente no computador, prepare um PostgreSQL 15 acessível pelo host, com o banco `maragobus` criado e um usuário com permissão para aplicar as migrações e usar o esquema. O PostgreSQL do Compose definitivo fica em rede interna, sem porta publicada no host. Para esta alternativa, use uma instância acessível, como um PostgreSQL instalado localmente.

Em `backend`, defina as variáveis abaixo no ambiente do terminal antes de executar o Wrapper. Para valores não sensíveis, use `$env:NOME = 'valor'` no PowerShell ou `export NOME='valor'` no Bash. Carregue os segredos de forma interativa ou por um gerenciador de segredos. O `backend/.env` do Compose usa nomes próprios para interpolação. Na execução pelo Maven, forneça os nomes que o Spring lê.

| Variável | Valor para a execução local |
| --- | --- |
| `SPRING_DATASOURCE_URL` | `jdbc:postgresql://localhost:5432/maragobus`, ajustada ao host e à porta da instância. |
| `POSTGRES_USER` e `POSTGRES_PASSWORD` | Usuário e senha já configurados no PostgreSQL acessível pelo host. |
| `JWT_SECRET_BASE64` e `ACOES_CONTA_CHAVE_BASE64` | Chaves independentes de 32 bytes em Base64. Use os valores de `MARAGOBUS_JWT_SECRET_BASE64` e `MARAGOBUS_ACOES_CONTA_CHAVE_BASE64` da instalação que está configurando. |
| `SPRING_PROFILES_ACTIVE` | `curso-local,swagger-local` para escutar em loopback e habilitar o Swagger. |
| `SERVER_PORT` | `18083` para usar os mesmos endereços da API e do Postman. Pare a API do Compose antes de usar essa porta. |
| `SPRING_FLYWAY_BASELINE_ON_MIGRATE` | `false` para usar a mesma configuração de migração do Compose. |

No PowerShell, execute `.\mvnw.cmd spring-boot:run`. No Linux ou macOS, use `./mvnw spring-boot:run`. Confira a saúde em <http://127.0.0.1:18083/actuator/health>.

Se o banco local ainda precisar do primeiro ADMIN, use os blocos de PowerShell ou Bash da [seção de bootstrap](BOOTSTRAP_ADMIN.md#provisionar-no-docker-compose) somente para preencher as variáveis temporárias. Inicie a API com o comando Maven acima. Após conferir a saúde, encerre o processo com **Ctrl+C**, feche o terminal e abra outro. Configure novamente as variáveis da tabela, com `MARAGOBUS_BOOTSTRAP_ADMIN_ENABLED=false` e sem as variáveis de cadastro. Inicie a API normal pelo Maven e siga o [primeiro login e a troca de senha](BOOTSTRAP_ADMIN.md#credencial-inicial).
