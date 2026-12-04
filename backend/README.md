# MaragoBus · Backend

Entrega final da disciplina **Back-End Frameworks** · 04/12/2026

O MaragoBus centraliza a operação do transporte universitário de Maragogi. Resolve a dispersão das informações sobre quem vai utilizar o transporte, onde embarca e qual motorista atende cada faculdade. A API permite que os alunos reservem o transporte, que os motoristas consultem e organizem a demanda do dia e que a administração gerencie cadastros, calendário, comunicação e ocorrências.

## Funcionalidades por perfil

| Perfil    | Funcionalidades                                                                                                                                                                                                                                                         |
| --------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| ADMIN     | Gerenciar usuários, faculdades, cursos, ofertas e pontos de embarque. Analisar solicitações de cadastro e de advertência, definir duração de suspensões, cadastrar e reativar datas sem funcionamento, publicar e arquivar avisos, consultar distribuição e históricos. |
| ALUNO     | Consultar e editar os campos permitidos do perfil, consultar catálogos ativos, criar reserva, consultar painel e histórico, alterar ponto e cancelar reserva, consultar avisos e marcar leitura, consultar a distribuição publicada para sua reserva confirmada do dia. |
| MOTORISTA | Consultar resumo por faculdade e ponto e lista de passageiros confirmados, solicitar advertência e gerenciar a distribuição diária compartilhada, com rascunho, publicação, reabertura e histórico.                                                                     |

O fluxo público inclui consulta às ofertas de curso e solicitação de cadastro, com confirmação de e-mail e decisão administrativa. A consulta às ofertas também aceita JWT de ALUNO. O catálogo de pontos de embarque exige JWT de ALUNO. Os usuários autenticados têm acesso aos fluxos de sessão e de conta aplicáveis.

## Tecnologias, arquitetura e dados

| Componente           | Uso e versão                                                                                |
| -------------------- | ------------------------------------------------------------------------------------------- |
| Java e Spring Boot   | Java 21 e Spring Boot 4.1.1, com Spring MVC e Actuator.                                     |
| Persistência         | PostgreSQL 15, Spring Data JPA, Hibernate ORM e Flyway com suporte a PostgreSQL.            |
| Segurança            | Spring Security OAuth2 Resource Server, JWT para acesso e BCrypt para hash de senha.        |
| Contrato e validação | Springdoc 3.2.1, Swagger UI, OpenAPI e Jakarta Bean Validation.                             |
| Build e qualidade    | Maven 3.9.16 pelo Wrapper, JUnit, Mockito, Testcontainers, Docker Compose e GitHub Actions. |

O [pom.xml](pom.xml) declara as versões fixadas pelo projeto e herda do Spring Boot as versões gerenciadas das bibliotecas.

`Controller → Service → Repository → PostgreSQL`

Os controllers recebem HTTP e validam DTOs de entrada. Os services decidem regras de negócio e coordenam transações. Os repositories usam Spring Data JPA para consultas e persistência via Hibernate. O Flyway versiona o esquema e o Hibernate o valida na inicialização. A camada de segurança controla acesso por perfil e os services verificam condições como titularidade e vigência. O [código do backend](src/main/java/com/maragogi/maragobus) está organizado nesses pacotes.

| Entidades                                               | Relacionamentos principais                                                                                                                   |
| ------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------- |
| `CursoOfertado`, `Curso`, `Faculdade`                   | Entidade associativa com dois `@ManyToOne` e identidade própria. Cada combinação de curso, faculdade e modalidade é única.                   |
| `Usuario`, `PerfilAluno`, `PontoEmbarque`               | Perfil em relação `@OneToOne` com a conta e `@ManyToOne` com a oferta e o ponto padrão.                                                      |
| `Reserva`, `EventoReserva`                              | A reserva referencia aluno e ponto em `@ManyToOne` e guarda dados acadêmicos da operação como snapshot. Eventos documentam as transições.    |
| `DistribuicaoTransporte`, `ItemDistribuicaoTransporte`  | Cada item referencia distribuição, faculdade e motorista em `@ManyToOne`. O histórico registra as revisões.                                  |
| `AvisoAdministrativo`, `LeituraAvisoAluno`              | O aviso tem autor e pode ter faculdade de destino. A leitura associa aviso e aluno.                                                          |
| `SolicitacaoAdvertencia`, `Advertencia`, `Suspensao`    | A solicitação referencia aluno e motorista. A advertência tem vínculo único com a solicitação aprovada e pode ser vinculada a uma suspensão. |
| `DataSemFuncionamento`, `HistoricoDataSemFuncionamento` | Registram bloqueios de datas e eventos de calendário com autoria administrativa.                                                             |

DTOs de entrada e saída definem o contrato HTTP e controlam os campos expostos. `@Valid`, `@NotNull` e restrições como `@Min` e `@Max` validam campos e parâmetros. O `GlobalExceptionHandler` centraliza a saída de erros da aplicação. A API usa respostas como 400 para entrada inválida, 401 para credencial ausente ou inválida, 403 para acesso negado, 404 para recurso ausente e 409 para conflitos de negócio. Consulte os formatos por rota no [contrato HTTP](docs/API_BACKEND.md).

Listagens usam `page` a partir de 0 e devolvem `content` e metadados em `page`. Catálogos administrativos aceitam `size` de 1 a 100 (padrão 20) e `somenteAtivos`. A oferta também aceita `faculdadeId`. Histórico de reservas e passageiros usam 1 a 50 (padrão 10). Passageiros exigem `data` ISO (`AAAA-MM-DD`) e aceitam `faculdadeId` e `pontoEmbarqueId`. As demais listagens têm filtros e limites definidos em seus contratos.

## Regras de negócio

- **Autenticação.** Login por CPF e senha. O access token vai no Bearer, o refresh token é rotativo e o logout revoga a sessão. O primeiro ADMIN tem troca obrigatória de senha antes de usar as operações administrativas.
- **Reservas e horários.** O relógio usa `America/Maceio`. A janela começa às 17h do dia de transporte anterior, inclusive, e termina às 11h da utilização, exclusive. O aluno precisa de perfil, vínculo acadêmico ativo, ponto ativo e ausência de suspensão para a data. Uma criação repetida na mesma janela devolve a reserva confirmada existente.
- **Alterações e cancelamentos.** O titular pode mudar para um ponto ativo antes das 11h e cancelar antes das 16h da utilização. Repetir um cancelamento já realizado pelo próprio aluno devolve o estado existente. O fechamento trata reservas que ficaram com ponto inativo. Eventos registram o motivo das transições.
- **Calendário.** O transporte considera segunda a sexta, excluindo as datas bloqueadas. O ADMIN cadastra bloqueios e pode reativar datas com histórico. O bloqueio afeta reservas futuras atingidas.
- **Distribuição.** No dia de transporte, a partir das 11h e antes da meia-noite, o MOTORISTA pode editar, publicar e reabrir a distribuição. O serviço usa versão esperada para detectar concorrência. A reabertura preserva a última publicação. Mudanças operacionais podem desatualizá-la. O ADMIN consulta em modo de leitura e o ALUNO vê o estado referente à sua reserva confirmada de hoje.
- **Avisos.** O ADMIN publica, edita, arquiva e consulta versões de avisos gerais ou direcionados a uma faculdade. O ALUNO consulta os avisos aplicáveis e registra leitura.
- **Advertências e suspensões.** O MOTORISTA relata uma ocorrência com data do fato. O ADMIN aprova ou recusa. Três advertências aprovadas e ainda disponíveis geram uma suspensão pendente. O ADMIN define 1, 3 ou 5 dias de transporte efetivo. A aplicação preserva a reserva do próprio dia e cancela reservas futuras atingidas, sem contar fins de semana ou dias bloqueados.
- **Conta e cadastro.** Os fluxos com e-mail usam tokens de ação e outbox. O cadastro público exige verificação de e-mail antes da aprovação pelo ADMIN.

## Instalação

### 1. Pré-requisitos e código-fonte

Instale Git, JDK 21 disponível no `PATH` (confira com `java -version`), Docker com daemon disponível e Docker Compose v2 (`docker compose version`). O Wrapper baixa o Maven e as dependências no primeiro build. O Compose baixa as imagens base. Para o roteiro manual, instale o Postman Desktop.

Use a revisão da entrega no repositório da disciplina. O acesso depende das permissões do GitHub. Em PowerShell ou no terminal Linux/macOS:

```shell
git clone https://github.com/lfernandonassau/NBF202602011.git
```

Confira se a revisão fornecida inclui `compose.apresentacao.yaml`, `Dockerfile` e os arquivos de coleção, ambiente e guia em `docs/postman`. No Linux/macOS, use `sh ./mvnw` se o checkout estiver sem permissão de execução. Todos os comandos a seguir partem de `backend`.

### 2. Variáveis de ambiente

| Variável                                                                                | Uso                                                                                                                                                  |
| --------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------- |
| `APRESENTACAO_POSTGRES_PASSWORD`, `APRESENTACAO_JWT_SECRET_BASE64`                      | Obrigatórias no Compose de apresentação. Gere valores locais com os exemplos abaixo.                                                                 |
| `APRESENTACAO_POSTGRES_DB`, `APRESENTACAO_POSTGRES_USER`                                | Opcionais no Compose. Ambos usam `maragobus_apresentacao` por padrão.                                                                                |
| `APRESENTACAO_API_PORT`, `APRESENTACAO_SPRING_PROFILES_ACTIVE`, `APRESENTACAO_JAR_FILE` | Opcionais no Compose. Padrões `18080`, `curso-local` e `target/maragobus-0.0.1-SNAPSHOT.jar`.                                                        |
| `POSTGRES_USER`, `POSTGRES_PASSWORD`, `SPRING_DATASOURCE_URL`                           | Conexão para execução no host. A URL padrão é `jdbc:postgresql://localhost:5432/maragobus`. O Spring também importa opcionalmente `../.env`.         |
| `JWT_SECRET_BASE64`                                                                     | Obrigatória no host. Use Base64 de pelo menos 32 bytes aleatórios.                                                                                   |
| `SPRING_PROFILES_ACTIVE`, `SERVER_ADDRESS`, `SERVER_PORT`                               | Para rodar no host, use `curso-local` e `127.0.0.1`. A porta padrão é `8080`.                                                                        |
| `CORS_ALLOWED_ORIGINS`, `CORS_ALLOW_CREDENTIALS`                                        | Ajustes do navegador. `curso-local` permite por padrão `http://localhost:5173` e `http://localhost:5174`. Sem perfil local, a lista padrão é vazia.  |
| `MARAGOBUS_BOOTSTRAP_ADMIN_*`                                                           | Variáveis temporárias para o primeiro administrador.                                                                                                 |
| `ACOES_CONTA_CHAVE_BASE64`, `EMAIL_OUTBOX_HABILITADO`, `EMAIL_SMTP_*`                   | Configuração adicional das ações por e-mail. A entrega de mensagens fica desabilitada por padrão. [Runbook da outbox](docs/RUNBOOK_EMAIL_OUTBOX.md). |

### 3. Subir API e banco com Docker Compose

Use o [Compose de apresentação](compose.apresentacao.yaml) e o [Dockerfile](Dockerfile) versionados. O build empacota o JAR local em uma imagem com Java 21. O PostgreSQL fica na rede do Compose com volume persistente e somente a API é publicada no loopback do host.

**PowerShell**

```powershell
if (-not (Test-Path -LiteralPath '.env.apresentacao')) {
    $bytes = New-Object byte[] 32
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    @(
        "APRESENTACAO_POSTGRES_PASSWORD=$([guid]::NewGuid().ToString('N'))"
        "APRESENTACAO_JWT_SECRET_BASE64=$([Convert]::ToBase64String($bytes))"
        "APRESENTACAO_SPRING_PROFILES_ACTIVE=curso-local,swagger-local"
    ) | Set-Content -LiteralPath '.env.apresentacao' -Encoding Ascii
}
.\mvnw.cmd package '-DskipTests'
```

**Linux/macOS** (com OpenSSL disponível)

```sh
if [ ! -f .env.apresentacao ]; then
  (
    umask 077
    printf 'APRESENTACAO_POSTGRES_PASSWORD=%s\nAPRESENTACAO_JWT_SECRET_BASE64=%s\nAPRESENTACAO_SPRING_PROFILES_ACTIVE=curso-local,swagger-local\n' \
      "$(openssl rand -hex 32)" "$(openssl rand -base64 32)" > .env.apresentacao
  )
fi
./mvnw package -DskipTests
```

Guarde `.env.apresentacao` localmente. O arquivo é ignorado pelo Git. Reutilize-o ao retomar o mesmo volume. Em um arquivo já existente, ajuste `APRESENTACAO_SPRING_PROFILES_ACTIVE` se desejar Swagger.

Após o build terminar com sucesso, valide a configuração e construa a imagem:

```shell
docker compose --env-file .env.apresentacao -f compose.apresentacao.yaml config -q
docker compose --env-file .env.apresentacao -f compose.apresentacao.yaml build api
```

Para uma instalação nova, execute o bootstrap abaixo antes de iniciar o serviço regular. Se já houver ADMIN no volume, prossiga com:

```shell
docker compose --env-file .env.apresentacao -f compose.apresentacao.yaml up -d
docker compose --env-file .env.apresentacao -f compose.apresentacao.yaml ps
docker compose --env-file .env.apresentacao -f compose.apresentacao.yaml logs --tail 100 api
```

Aguarde `Started MaragobusApplication` e consulte `http://127.0.0.1:18080/actuator/health`. O retorno esperado é HTTP 200 com `"status":"UP"`. Use `curl.exe -i` no PowerShell ou `curl -i` no Linux/macOS, seguido da URL. Em banco novo, Flyway migra o esquema e Hibernate executa `ddl-auto=validate`. O baseline configurado é 1.0. Para banco legado, siga o [runbook Flyway](docs/MIGRACAO_BANCO_LEGADO.md) antes da inicialização.

### 4. Bootstrap oficial do primeiro ADMIN

Com um banco novo, prepare estas variáveis no terminal. Em PowerShell, atribua com `$env:NOME = 'valor'`; no Linux/macOS, use `export NOME='valor'`.

| Variável                             | Valor local                                                                                                 |
| ------------------------------------ | ----------------------------------------------------------------------------------------------------------- |
| `MARAGOBUS_BOOTSTRAP_ADMIN_ENABLED`  | `true`                                                                                                      |
| `MARAGOBUS_BOOTSTRAP_ADMIN_NAME`     | `Administrador Fictício`                                                                                    |
| `MARAGOBUS_BOOTSTRAP_ADMIN_CPF`      | CPF sintético aceito pelo validador, conforme o [guia oficial](docs/BOOTSTRAP_ADMIN.md#configuração-local). |
| `MARAGOBUS_BOOTSTRAP_ADMIN_EMAIL`    | `administrador@example.invalid`                                                                             |
| `MARAGOBUS_BOOTSTRAP_ADMIN_PHONE`    | `82900000000`                                                                                               |
| `MARAGOBUS_BOOTSTRAP_ADMIN_ADDRESS`  | `Rua Fictícia, 100`                                                                                         |
| `MARAGOBUS_BOOTSTRAP_ADMIN_PASSWORD` | Senha exclusiva com pelo menos 8 caracteres e até 72 bytes em UTF-8.                                        |

Leia a senha sem eco. Em PowerShell, use `$senhaBootstrap = Read-Host 'Senha inicial' -AsSecureString` e `$env:MARAGOBUS_BOOTSTRAP_ADMIN_PASSWORD = [System.Net.NetworkCredential]::new('', $senhaBootstrap).Password`. Em Bash ou Zsh, use `read -rs MARAGOBUS_BOOTSTRAP_ADMIN_PASSWORD` e depois `export MARAGOBUS_BOOTSTRAP_ADMIN_PASSWORD`.

No Compose, se a API regular já estiver usando a porta publicada, pare somente o serviço `api` com `stop api` e os mesmos argumentos de projeto. Execute a API em contêiner temporário, incluindo as variáveis do terminal:

```shell
docker compose --env-file .env.apresentacao -f compose.apresentacao.yaml run --rm --service-ports -e MARAGOBUS_BOOTSTRAP_ADMIN_ENABLED -e MARAGOBUS_BOOTSTRAP_ADMIN_NAME -e MARAGOBUS_BOOTSTRAP_ADMIN_CPF -e MARAGOBUS_BOOTSTRAP_ADMIN_EMAIL -e MARAGOBUS_BOOTSTRAP_ADMIN_PHONE -e MARAGOBUS_BOOTSTRAP_ADMIN_ADDRESS -e MARAGOBUS_BOOTSTRAP_ADMIN_PASSWORD api
```

Na execução pelo host, inicie o Wrapper ou JAR com as mesmas variáveis. O bootstrap roda após as migrações, cria a primeira conta e grava um evento de auditoria. A presença de qualquer ADMIN, inclusive inativo, encerra o provisionamento sem redefinir a conta.

1. Com a API disponível, envie `POST /api/auth/login` com `cpf` sem pontuação e `senha`. Use o `accessToken` em `GET /api/auth/session` e confirme `alteracaoSenhaObrigatoria: true`.
2. Envie `POST /api/auth/alterar-senha` com Bearer e JSON contendo `senhaAtual` e `novaSenha`. Após o HTTP 204, faça login com a senha definitiva.
3. Encerre a API temporária com Ctrl+C. Defina `MARAGOBUS_BOOTSTRAP_ADMIN_ENABLED=false` e remova as variáveis de cadastro, em especial a senha (`Remove-Item Env:MARAGOBUS_BOOTSTRAP_ADMIN_PASSWORD` em PowerShell ou `unset MARAGOBUS_BOOTSTRAP_ADMIN_PASSWORD` em Bash/Zsh). No Compose, suba os serviços com `up -d` conforme a etapa 3. No host, inicie novamente o Wrapper ou o JAR.

### 5. Alternativa com PostgreSQL no Docker e API no host

Esta opção usa um banco separado para desenvolvimento. O contêiner publica PostgreSQL apenas no loopback, na porta 15432. Defina as variáveis de conexão e mantenha o mesmo terminal para iniciar a API.

**PowerShell**

```powershell
$env:POSTGRES_DB = 'maragobus'
$env:POSTGRES_USER = 'maragobus_demo'
$env:POSTGRES_PASSWORD = [guid]::NewGuid().ToString('N')
$bytes = New-Object byte[] 32
$rng = [Security.Cryptography.RandomNumberGenerator]::Create()
try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
$env:JWT_SECRET_BASE64 = [Convert]::ToBase64String($bytes)
$env:SPRING_DATASOURCE_URL = 'jdbc:postgresql://127.0.0.1:15432/maragobus'
$env:SPRING_PROFILES_ACTIVE = 'curso-local,swagger-local'
$env:SERVER_ADDRESS = '127.0.0.1'
$env:EMAIL_OUTBOX_HABILITADO = 'false'
```

**Linux/macOS**

```sh
export POSTGRES_DB=maragobus POSTGRES_USER=maragobus_demo
export POSTGRES_PASSWORD="$(openssl rand -hex 32)"
export JWT_SECRET_BASE64="$(openssl rand -base64 32)"
export SPRING_DATASOURCE_URL=jdbc:postgresql://127.0.0.1:15432/maragobus
export SPRING_PROFILES_ACTIVE=curso-local,swagger-local
export SERVER_ADDRESS=127.0.0.1 EMAIL_OUTBOX_HABILITADO=false
```

Execute uma vez para criar o contêiner e confira a prontidão. Repita apenas `pg_isready` até aceitar conexões.

```shell
docker run -d --name maragobus-local-db -p 127.0.0.1:15432:5432 -e POSTGRES_DB -e POSTGRES_USER -e POSTGRES_PASSWORD -v maragobus-local-db:/var/lib/postgresql/data postgres:15
docker exec maragobus-local-db pg_isready -h 127.0.0.1 -U maragobus_demo -d maragobus
```

Aplique o bootstrap da etapa 4 e inicie com `.\mvnw.cmd spring-boot:run` no PowerShell ou `./mvnw spring-boot:run` no Linux/macOS. A API responde em `http://127.0.0.1:8080` por padrão.

O [Compose da raiz](../docker-compose.yaml) também é versionado e sobe somente PostgreSQL 15 em `5432`, com volume `postgres_data` e porta publicada em todas as interfaces. Use-o em ambiente isolado, com as variáveis `POSTGRES_DB`, `POSTGRES_USER` e `POSTGRES_PASSWORD` e a URL JDBC correspondente.

### 6. Parar, reiniciar e preservar o banco

- No Compose de apresentação, use `docker compose --env-file .env.apresentacao -f compose.apresentacao.yaml stop` para parar e o mesmo comando com `up -d` para retomar. `down` remove os contêineres e preserva o volume nomeado `maragobus-apresentacao_postgres_apresentacao`. Evite `down -v` se precisar dos dados.
- Com a API no host, encerre-a com Ctrl+C. Use `docker stop maragobus-local-db` e depois `docker start maragobus-local-db`. Preserve o volume nomeado e restaure as mesmas credenciais antes de reiniciar a API. Use os comandos de geração de senha somente no primeiro provisionamento do volume.
- O Compose de ensaio em `http://127.0.0.1:18081` referencia uma imagem local com `pull_policy: never`. Para instalação em outro computador, use o Compose de apresentação ou a execução no host.

### 7. Construir e executar o JAR fora da IDE

No PowerShell, execute `.\mvnw.cmd package '-DskipTests'`. No Linux/macOS, execute `./mvnw package -DskipTests`. Confirme o `spring-boot:repackage` no log. Com o PostgreSQL disponível e as variáveis de execução no host definidas, rode:

```shell
java -jar target/maragobus-0.0.1-SNAPSHOT.jar
```

Use a etapa 4 no primeiro acesso e consulte o health na porta configurada. `-DskipTests` serve ao empacotamento rápido. Para validar a entrega, execute a suíte abaixo.

## Swagger e Postman

### Swagger e JWT Bearer

Ative `curso-local,swagger-local` ou `dev,swagger-local`. No Compose de apresentação, use `APRESENTACAO_SPRING_PROFILES_ACTIVE` e aplique com `up -d`; no host, use `SPRING_PROFILES_ACTIVE`. Swagger fica desabilitado na configuração padrão e a configuração local exclui `prod` e `production`.

1. Abra `/swagger-ui/index.html` ou consulte o documento em `/v3/api-docs` na URL da API.
2. Em `POST /api/auth/login`, use **Try it out** e informe CPF sintético e senha da conta local. Copie o `accessToken` retornado.
3. Em **Authorize → bearerAuth**, cole só o token. O Swagger envia `Authorization: Bearer <accessToken>`. Use um token do perfil exigido pela operação. Consulte [Autenticação JWT](docs/AUTENTICACAO_JWT.md).

### Postman

1. Importe a [coleção](docs/postman/MaragoBus.postman_collection.json) e o [ambiente local](docs/postman/MaragoBus-local.postman_environment.json) no Postman Desktop. Selecione o ambiente e ajuste `baseUrl` para a sua API (`http://127.0.0.1:18080` no Compose de apresentação ou `http://127.0.0.1:8080` no host).
2. Faça o bootstrap e a troca de senha do ADMIN. Em um banco novo, crie faculdade, curso, oferta e ponto ativos pelo Swagger ou pelas requisições manuais. Cadastre um ALUNO com oferta, semestre e ponto padrão e um MOTORISTA pelo `POST /api/usuarios` com dados fictícios. Os contratos descrevem os [catálogos e usuários](docs/API_BACKEND.md).
3. Preencha os valores locais de `adminCpf`, `adminSenha`, `alunoCpf`, `alunoSenha`, `motoristaCpf` e `motoristaSenha`. Escolha `dataViagem` em um dia de transporte. Para mostrar passageiros, use uma data com reservas confirmadas; uma página vazia também é válida. Mantenha `executarEscrita` vazio no roteiro essencial.
4. Abra o Runner na pasta **Apresentação — Fluxos essenciais** e execute as 17 requisições em ordem, em uma iteração. O fluxo verifica health, catálogos ADMIN, perfil e reservas do ALUNO e consultas do MOTORISTA. Os scripts armazenam access e refresh tokens localmente. Cada perfil encerra a sessão antes do seguinte.
5. Confira **Test Results**. Se interromper após um login, envie o logout daquele perfil. Limpe os valores privados antes de exportar o ambiente.

A coleção da entrega tem **77 requisições** (17 essenciais, 28 complementares e 32 na pasta manual). Execute escritas individualmente em ambiente isolado, após conferir IDs e credenciais. [Guia da coleção Postman](docs/postman/README.md).

## Principais endpoints REST

| Perfil      | Método e rota                                                                                                                                                                                                                                |
| ----------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Público     | `GET /actuator/health`; `POST /api/auth/login`; `POST /api/auth/refresh`; `GET /api/catalogo/cursos-ofertados`; `POST /api/solicitacoes-cadastro` e `POST /api/solicitacoes-cadastro/verificar-email`.                                       |
| Autenticado | `GET /api/auth/session`; `POST /api/auth/alterar-senha`; `POST /api/auth/logout`; `POST /api/auth/logout-all`.                                                                                                                               |
| ADMIN       | `GET` e `POST` em `/api/usuarios`, `/api/faculdades`, `/api/cursos`, `/api/cursos-ofertados` e `/api/pontos-embarque`.                                                                                                                       |
| ADMIN       | `GET /api/solicitacoes-cadastro`; `POST /api/solicitacoes-cadastro/{id}/aprovar`; `POST /api/solicitacoes-cadastro/{id}/rejeitar`.                                                                                                           |
| ADMIN       | `GET` e `POST /api/datas-sem-funcionamento`; `PUT /api/datas-sem-funcionamento/{id}/reativacao`; `GET /api/datas-sem-funcionamento/{id}/historico`.                                                                                          |
| ADMIN       | `GET` e `POST /api/avisos`; `PUT /api/avisos/{id}`; `POST /api/avisos/{id}/arquivar`; `GET /api/avisos/{id}/historico`.                                                                                                                      |
| ADMIN       | `GET /api/solicitacoes-advertencia/pendentes`; `POST /api/solicitacoes-advertencia/{id}/aprovar`; `POST /api/solicitacoes-advertencia/{id}/recusar`; `GET /api/suspensoes`; `POST /api/suspensoes/{id}/duracao`.                             |
| ADMIN       | `GET /api/admin/distribuicoes/{data}`; `GET /api/admin/distribuicoes/{data}/historico`.                                                                                                                                                      |
| ALUNO       | `GET /api/catalogo/pontos-embarque`; `GET` e `PUT /api/alunos/me/perfil`; `POST /api/reservas`; `GET /api/reservas/atual`; `GET /api/reservas/historico`; `PATCH /api/reservas/{id}/ponto`; `POST /api/reservas/{id}/cancelamento`.          |
| ALUNO       | `GET /api/alunos/distribuicao`; `GET /api/avisos/aluno`; `POST /api/avisos/{id}/leitura`.                                                                                                                                                    |
| MOTORISTA   | `GET /api/motorista/reservas/resumo`; `GET /api/motorista/reservas/passageiros`; `POST /api/solicitacoes-advertencia`.                                                                                                                       |
| MOTORISTA   | `GET /api/motorista/distribuicoes/{data}`; `GET /api/motorista/distribuicoes/{data}/historico`; `PUT /api/motorista/distribuicoes/rascunho`; `POST /api/motorista/distribuicoes/publicacao`; `POST /api/motorista/distribuicoes/reabertura`. |

## Testes e integração contínua

Com Java 21 e Docker disponível, execute a partir de `backend`. O Testcontainers sobe `postgres:15-alpine` para as integrações. A suíte dispensa o Compose de desenvolvimento e usa as credenciais de teste do projeto.

| Sistema              | Suíte             | Verificação usada no CI   |
| -------------------- | ----------------- | ------------------------- |
| Windows / PowerShell | `.\mvnw.cmd test` | `.\mvnw.cmd clean verify` |
| Linux / macOS        | `./mvnw test`     | `./mvnw clean verify`     |

Os relatórios de uma validação local anterior, em `target/surefire-reports`, registram **1.243 testes aprovados**, com zero falhas, erros e testes ignorados. [Guia de testes](src/test/README.md) · [Configuração do CI](CI.md).

O job **Backend Maven Verify** passou na execução **Backend CI #18** do repositório de origem, para o commit `9a410d8d86214179fd0ab17a54ebfcfb60fcbe5e`. A aprovação da revisão final da entrega permanece sem comprovação. [Execução Backend CI #18](https://github.com/VictorManoelSts/MaragoBus/actions/runs/46905071453).

## Integrantes e contribuições

| Nome completo | Matrícula | Perfil GitHub |
| --- | --- | --- |
| Victor Manoel dos Santos | 01774375 | [VictorManoelSts](https://github.com/VictorManoelSts) |
| Leonardo José Mendes da Silva Filho | 01801283 | [Leonardo1730](https://github.com/Leonardo1730) |
| João Pedro Rodrigues Araújo | 01775975 | [joaopedro123-svg](https://github.com/joaopedro123-svg) |
| Jonas Paulo da Silva | 01788350 | [jonaspds2004-svg](https://github.com/jonaspds2004-svg) |
| Fabrício Henrique de Araújo Mangueira | 01778475 | [Jok4rr](https://github.com/Jok4rr) |
| Pedro Henrique Mendes de Oliveira | 01798100 | [Ikky07](https://github.com/Ikky07) |
| Eduardo dos Santos Silva | 01793964 | A confirmar com o grupo |

Os nomes e as matrículas seguem a identificação registrada nesta entrega. Os perfis vinculados foram conferidos pela autoria no GitHub.

Exemplos de contribuições identificadas no histórico do backend pelos nomes e identificadores de autoria registrados nos commits:

- Victor Manoel configurou Swagger e OpenAPI. [Commit 2422281](https://github.com/lfernandonassau/NBF202602011/commit/24222817d1cd7ce6ca15a9812b47c57e890b5ea8).
- Jonas Paulo preparou o Compose persistente de apresentação. [Commit adc23ac](https://github.com/lfernandonassau/NBF202602011/commit/adc23aca362fb9ab571b8d439554f77d28d0d2f6).
- João Pedro adicionou migrações Flyway e validação do esquema. [Commit fc88b66](https://github.com/lfernandonassau/NBF202602011/commit/fc88b667bfc6e7863bab797f80c0c5935ed003d0).
- Fabricio Henrique tratou o fechamento de reservas com ponto inativo. [Commit 162dfa7](https://github.com/lfernandonassau/NBF202602011/commit/162dfa75728f6474c75d6ccaa5ea968602640190).
- Ikky07 preservou o histórico na reativação de datas. [Commit 9c69eff](https://github.com/lfernandonassau/NBF202602011/commit/9c69effcd51a157b62c0211dfd1531e3bc378c10).
- leonardo1730 implementou reabertura, histórico e consulta ADMIN da distribuição. [Commit a3ea479](https://github.com/lfernandonassau/NBF202602011/commit/a3ea4793fb1fe8d2112705869c75db8343802200).
- es518881-byte expôs a distribuição publicada para o aluno. [Commit 12a6c5d](https://github.com/lfernandonassau/NBF202602011/commit/12a6c5dfd66f6492dbb49efb74acb927edf98447).

## Limitações conhecidas

- A distribuição implementada é manual, por faculdade e motorista. GPS, otimização de rota, assentos, lotação e atribuição de veículos físicos estão fora do escopo.
- A revisão ou anulação de suspensões e a sinalização de possíveis advertências duplicadas constam da especificação como capacidades pendentes nesta revisão.
- O roteiro Postman cobre uma parte da API. Distribuição, calendário, avisos e suspensões podem ser explorados pelo Swagger ou pelos testes de integração.
- Os fluxos que dependem de receber e-mail exigem chave para ações de conta e SMTP configurado. Os demais fluxos podem ser reproduzidos com bootstrap e cadastro administrativo direto.

## Documentação complementar

- [Contratos HTTP e exemplos](docs/API_BACKEND.md) · [Especificação técnica e funcional v1.2](docs/MaragoBus_Especificacao_Tecnica_Funcional_Backend_v1_2.md)
- [Bootstrap ADMIN](docs/BOOTSTRAP_ADMIN.md) · [Migrações Flyway](docs/MIGRACAO_BANCO_LEGADO.md)
- [Ações de conta](docs/ACOES_DE_CONTA.md) · [Cadastro público e reemissão](docs/API_BACKEND.md#cadastro-público) · [Outbox](docs/RUNBOOK_EMAIL_OUTBOX.md)

### Documentos históricos

- [Especificação técnica e funcional v1.1](docs/arquivo/MaragoBus_Especificacao_Tecnica_Funcional_Backend_v1_1.md), base histórica da v1.2.
- [Roteiro Docker da Aula 11](docs/arquivo/APRESENTACAO_DOCKER.md), preservado como registro da apresentação. Para executar a entrega, siga [Subir API e banco com Docker Compose](#3-subir-api-e-banco-com-docker-compose) neste README.
