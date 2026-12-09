# MaragoBus · Backend

O MaragoBus centraliza a operação do transporte universitário de Maragogi. Resolve a dispersão das informações sobre quem vai utilizar o transporte, onde embarca e qual motorista atende cada faculdade. A API permite que os alunos reservem o transporte, que os motoristas consultem e organizem a demanda do dia e que a administração gerencie cadastros, calendário, comunicação e ocorrências.

## Funcionalidades por perfil

| Perfil    | Funcionalidades                                                                                                                                                                                                                                                         |
| --------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| ADMIN     | Gerenciar usuários, faculdades, cursos, ofertas e pontos de embarque. Analisar solicitações de cadastro, cadastrar e reativar datas sem funcionamento, publicar e arquivar avisos, consultar distribuição e históricos. |
| ALUNO     | Consultar e editar os campos permitidos do perfil, consultar catálogos ativos, criar reserva, consultar painel e histórico, alterar ponto e cancelar reserva, consultar avisos e marcar leitura, consultar a distribuição publicada para sua reserva confirmada do dia. |
| MOTORISTA | Consultar resumo por faculdade e ponto e lista de passageiros confirmados, gerenciar a distribuição diária compartilhada, com rascunho, publicação, reabertura e histórico.                                                                     |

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
| `Suspensao` | Legado implementado: aplicação a partir de pendência vinculada a advertências. A v1.3 prevê vínculo direto ao aluno, com datas operacionais e eventos próprios. |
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
- **Suspensões.** O checkout ainda usa o fluxo legado de advertências. A aplicação direta por ADMIN, os novos estados e o autoatendimento são previstos na [especificação v1.3](docs/MaragoBus_Especificacao_Tecnica_Funcional_Backend_v1_3.md#8-suspensões-administrativas).
- **Conta e cadastro.** Os fluxos com e-mail usam tokens de ação e outbox. O cadastro público exige verificação de e-mail antes da aprovação pelo ADMIN.

## Estrutura de diretórios

| Caminho a partir de `backend` | Conteúdo |
| --- | --- |
| `src/main/java/com/maragogi/maragobus/` | Controllers, services, repositories, entidades, DTOs e configuração. |
| `src/main/resources/` | Configuração Spring Boot e migrations em `db/migration/`. |
| `src/test/` | Testes automatizados e documentação da suíte. |
| `docs/` e `docs/postman/` | Guia de instalação, contratos e arquivos Postman do backend. |
| `Dockerfile` e `../docker-compose.yaml` | Imagem da API e ambiente integrado. |

## Instalação com Docker Compose

### 1. Preparar e clonar

Use Git, JDK 21 e Docker Desktop (Windows/macOS) ou Docker Engine com o plugin Compose (Linux). O Compose deve ser v2 com suporte a `up --wait`. Use o Postman Desktop para o roteiro de validação local e OpenSSL caso gere o ambiente pelo terminal Linux/macOS. O primeiro build precisa de acesso ao Maven, ao registro de imagens e ao repositório de pacotes da imagem base.

No terminal, a partir do diretório onde deseja guardar o projeto, clone o [repositório de origem](https://github.com/lfernandonassau/NBF202602011) e entre em `backend`:

```text
git clone --branch main https://github.com/lfernandonassau/NBF202602011.git MaragoBus
cd MaragoBus/backend
java -version
docker compose version
docker info
```

O procedimento principal usa o [Compose definitivo](../docker-compose.yaml) na raiz do clone, com projeto `docker-compose` e API em `http://127.0.0.1:18083`. Execute os demais comandos deste README a partir de `backend`. Inicie o Docker se `docker info` indicar que o daemon está indisponível.

### 2. Gerar o ambiente local

Use o [`.env.example`](.env.example) como modelo para gerar `backend/.env`. Os três segredos são obrigatórios e gerados independentemente. Se já houver um volume inicializado, reutilize o `.env` correspondente. O PostgreSQL registra a senha do usuário no volume na primeira inicialização. Editar o `.env` depois disso não altera a senha do banco. O Git ignora o `.env` e o procedimento só precisa do modelo do clone.

**Windows PowerShell**

```powershell
if (Test-Path -LiteralPath .env) { throw 'Já existe um .env. Reutilize-o.' }
$rng = [Security.Cryptography.RandomNumberGenerator]::Create()
try {
    Get-Content -LiteralPath .env.example | ForEach-Object {
        if ($_ -match '^(MARAGOBUS_POSTGRES_PASSWORD|MARAGOBUS_JWT_SECRET_BASE64|MARAGOBUS_ACOES_CONTA_CHAVE_BASE64)=$') {
            $bytes = New-Object byte[] 32
            $rng.GetBytes($bytes)
            "$([string]$Matches[1])=$([Convert]::ToBase64String($bytes))"
        } else {
            $_
        }
    } | Set-Content -LiteralPath .env -Encoding Ascii
} finally {
    $rng.Dispose()
}
```

**Linux/macOS, em Bash ou Zsh**

```bash
(
  set -eu
  if [ -e .env ]; then
    printf '%s\n' 'Já existe um .env. Reutilize-o.' >&2
    exit 1
  fi
  umask 077
  banco=$(openssl rand -base64 32)
  jwt=$(openssl rand -base64 32)
  acoes=$(openssl rand -base64 32)
  tr -d '\015' < .env.example |
  sed -e "s|^MARAGOBUS_POSTGRES_PASSWORD=$|MARAGOBUS_POSTGRES_PASSWORD=$banco|" \
      -e "s|^MARAGOBUS_JWT_SECRET_BASE64=$|MARAGOBUS_JWT_SECRET_BASE64=$jwt|" \
      -e "s|^MARAGOBUS_ACOES_CONTA_CHAVE_BASE64=$|MARAGOBUS_ACOES_CONTA_CHAVE_BASE64=$acoes|" \
      > .env
)
```

### 3. Compilar, construir a imagem e subir o PostgreSQL

No Windows PowerShell, execute `.\mvnw.cmd -DskipTests clean package`. No Linux/macOS, execute `./mvnw -DskipTests clean package`. O [Dockerfile](Dockerfile) copia o JAR resultante de `target/maragobus-0.0.1-SNAPSHOT.jar`.

```text
docker compose -p docker-compose --env-file .env -f ../docker-compose.yaml config -q
docker compose -p docker-compose --env-file .env -f ../docker-compose.yaml build api
docker compose -p docker-compose --env-file .env -f ../docker-compose.yaml up -d --wait postgres
```

O [Compose definitivo](../docker-compose.yaml) mantém o PostgreSQL 15 na rede interna e grava no volume `docker-compose_postgres_data`. Ao iniciar, a API aplica automaticamente as migrations Flyway. Em um banco vazio, a cadeia começa na V1_0. O Hibernate valida o esquema em seguida.

### 4. Criar o primeiro ADMIN e iniciar a API

Se o banco ainda não tem ADMIN, siga o [bootstrap no Docker Compose](docs/BOOTSTRAP_ADMIN.md#provisionar-no-docker-compose). O procedimento sobe a API temporária, verifica a saúde, encerra o contêiner com o bootstrap habilitado e inicia a API normal para o primeiro login e a troca da senha inicial.

Se o banco já tem ADMIN, inicie a API normal e entre com a senha vigente.

```text
docker compose -p docker-compose --env-file .env -f ../docker-compose.yaml up -d --wait
```

Confirme HTTP `200` com `status: UP` em <http://127.0.0.1:18083/actuator/health>. Consulte o [diagnóstico de instalação](docs/GUIA_BACKEND.md#diagnosticar-a-instalação) se houver falha. Para executar fora de contêiner, consulte a [alternativa local com Maven](docs/GUIA_BACKEND.md#alternativa-de-execução-local-com-maven).

## Swagger e Postman

Abra o [Swagger UI](http://127.0.0.1:18083/swagger-ui/index.html). No Postman Desktop, use **Import** para carregar a [coleção guiada](docs/postman/docker-compose.postman_collection.json) e o [ambiente docker-compose](docs/postman/docker-compose.postman_environment.json). Selecione **docker-compose**, mantenha `baseUrl` como `http://127.0.0.1:18083` e preencha localmente os CPFs e senhas dos três perfis, incluindo `senhaAdminInicial` para o primeiro login na API normal. Envie **00.01** para conferir a saúde da API.

### Validação local com Postman

Envie as requisições individualmente com **Send**. Os logins salvam os tokens no ambiente e os cadastros capturam os IDs usados nos passos seguintes. [Configuração detalhada do Postman](docs/GUIA_BACKEND.md#5-abrir-swagger-e-configurar-o-postman)

1. **ADMIN.** Entre em **01.05**. Em banco vazio, crie faculdade, curso, oferta e ponto de embarque em **02.01–02.04**. Cadastre o ALUNO em **03.01** e o MOTORISTA em **04.01**, usando CPFs distintos e e-mails disponíveis.
2. **ALUNO.** Entre em **05.01**, confira o perfil em **05.02** e consulte o painel em **06.01**.
3. **RESERVA.** Envie **06.02** dentro da janela descrita em [Regras de negócio](#regras-de-negócio). Espere HTTP `200` e `statusReserva: CONFIRMADA`. A coleção captura a data de utilização. Use **06.03** para ver o histórico.
4. **MOTORISTA.** Entre em **07.01**. Consulte o resumo em **08.01** e confirme o passageiro em **08.02**, com a data e os filtros da reserva.

Fora da janela, uma nova reserva retorna `409`. Para validar a consulta de passageiros nesse horário, prepare a reserva dentro da janela e preserve o volume e os filtros. [Roteiro por perfil](docs/GUIA_BACKEND.md#6-validar-os-fluxos-por-perfil)

## Parar e retomar

```text
docker compose -p docker-compose --env-file .env -f ../docker-compose.yaml stop
docker compose -p docker-compose --env-file .env -f ../docker-compose.yaml up -d --wait
```

Use `stop` para parar e `up -d --wait` para iniciar novamente com o mesmo volume. Mantenha o `.env` e o nome do projeto associados ao volume. Se precisar remover os contêineres e as redes, use `down` sem `--volumes`. Após mudanças no código, compile novamente o JAR e suba com `up -d --build --wait`.

## Principais endpoints REST

| Perfil      | Método e rota                                                                                                                                                                                                                                |
| ----------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Público     | `GET /actuator/health`; `POST /api/auth/login`; `POST /api/auth/refresh`; `GET /api/catalogo/cursos-ofertados`; `POST /api/solicitacoes-cadastro` e `POST /api/solicitacoes-cadastro/verificar-email`.                                       |
| Autenticado | `GET /api/auth/session`; `POST /api/auth/alterar-senha`; `POST /api/auth/logout`; `POST /api/auth/logout-all`.                                                                                                                               |
| ADMIN       | `GET` e `POST` em `/api/usuarios`, `/api/faculdades`, `/api/cursos`, `/api/cursos-ofertados` e `/api/pontos-embarque`.                                                                                                                       |
| ADMIN       | `GET /api/solicitacoes-cadastro`; `POST /api/solicitacoes-cadastro/{id}/aprovar`; `POST /api/solicitacoes-cadastro/{id}/rejeitar`.                                                                                                           |
| ADMIN       | `GET` e `POST /api/datas-sem-funcionamento`; `PUT /api/datas-sem-funcionamento/{id}/reativacao`; `GET /api/datas-sem-funcionamento/{id}/historico`.                                                                                          |
| ADMIN       | `GET` e `POST /api/avisos`; `PUT /api/avisos/{id}`; `POST /api/avisos/{id}/arquivar`; `GET /api/avisos/{id}/historico`.                                                                                                                      |
| ADMIN       | `GET /api/admin/distribuicoes/{data}`; `GET /api/admin/distribuicoes/{data}/historico`.                                                                                                                                                      |
| ALUNO       | `GET /api/catalogo/pontos-embarque`; `GET` e `PUT /api/alunos/me/perfil`; `POST /api/reservas`; `GET /api/reservas/atual`; `GET /api/reservas/historico`; `PATCH /api/reservas/{id}/ponto`; `POST /api/reservas/{id}/cancelamento`.          |
| ALUNO       | `GET /api/alunos/distribuicao`; `GET /api/avisos/aluno`; `POST /api/avisos/{id}/leitura`.                                                                                                                                                    |
| MOTORISTA   | `GET /api/motorista/reservas/resumo`; `GET /api/motorista/reservas/passageiros`.                                                                                                                       |
| MOTORISTA   | `GET /api/motorista/distribuicoes/{data}`; `GET /api/motorista/distribuicoes/{data}/historico`; `PUT /api/motorista/distribuicoes/rascunho`; `POST /api/motorista/distribuicoes/publicacao`; `POST /api/motorista/distribuicoes/reabertura`. |

## Testes e integração contínua

Com Java 21 e Docker disponível, execute a partir de `backend`. O Testcontainers sobe `postgres:15-alpine` para as integrações. A suíte dispensa o Compose de desenvolvimento e usa as credenciais de teste do projeto.

| Sistema              | Suíte             | Verificação completa      |
| -------------------- | ----------------- | ------------------------- |
| Windows / PowerShell | `.\mvnw.cmd test` | `.\mvnw.cmd clean verify` |
| Linux / macOS        | `./mvnw test`     | `./mvnw clean verify`     |

O CI executa `./mvnw clean verify` em Linux.

Em 04/12/2026, os 72 relatórios XML locais em `target/surefire-reports` somavam **1.257 testes**, com zero falhas, erros e ignorados. Os relatórios incluem `ReservasRestricoesPostgresConfigTest`, cujo fonte estava fora do Git na árvore de trabalho baseada em `78b10f8f9f400f915ee197609fab37454e6f0fb6`. O estado exato testado não foi registrado em um commit. [Guia de testes](src/test/README.md) · [Configuração do CI](CI.md)

O job **Backend Maven Verify** passou na execução **Backend CI #18** do repositório de origem, para o commit `9a410d8d86214179fd0ab17a54ebfcfb60fcbe5e`. A revisão final ainda precisa de um `clean verify` com relatório vinculado ao seu SHA. A instalação também precisa ser executada em ambiente isolado, com clone e volume novos. [Execução Backend CI #18](https://github.com/VictorManoelSts/MaragoBus/actions/runs/46905071453)

## Contribuições

| Nome | Perfil GitHub |
| --- | --- |
| Victor Manoel dos Santos | [VictorManoelSts](https://github.com/VictorManoelSts) |
| Leonardo José Mendes da Silva Filho | [Leonardo1730](https://github.com/Leonardo1730) |
| João Pedro Rodrigues Araújo | [joaopedro123-svg](https://github.com/joaopedro123-svg) |
| Jonas Paulo da Silva | [jonaspds2004-svg](https://github.com/jonaspds2004-svg) |
| Fabrício Henrique de Araújo Mangueira | [Jok4rr](https://github.com/Jok4rr) |
| Pedro Henrique Mendes de Oliveira | [Ikky07](https://github.com/Ikky07) |
| Eduardo dos Santos Silva | es518881-byte |

Exemplos de contribuições identificadas no histórico do backend pelos nomes e identificadores de autoria registrados nos commits:

- Victor Manoel configurou Swagger e OpenAPI. [Commit 2422281](https://github.com/lfernandonassau/NBF202602011/commit/24222817d1cd7ce6ca15a9812b47c57e890b5ea8).
- Jonas Paulo preparou o ambiente persistente com Docker Compose. [Commit adc23ac](https://github.com/lfernandonassau/NBF202602011/commit/adc23aca362fb9ab571b8d439554f77d28d0d2f6).
- João Pedro adicionou migrações Flyway e validação do esquema. [Commit fc88b66](https://github.com/lfernandonassau/NBF202602011/commit/fc88b667bfc6e7863bab797f80c0c5935ed003d0).
- Fabricio Henrique tratou o fechamento de reservas com ponto inativo. [Commit 162dfa7](https://github.com/lfernandonassau/NBF202602011/commit/162dfa75728f6474c75d6ccaa5ea968602640190).
- Ikky07 preservou o histórico na reativação de datas. [Commit 9c69eff](https://github.com/lfernandonassau/NBF202602011/commit/9c69effcd51a157b62c0211dfd1531e3bc378c10).
- leonardo1730 implementou reabertura, histórico e consulta ADMIN da distribuição. [Commit a3ea479](https://github.com/lfernandonassau/NBF202602011/commit/a3ea4793fb1fe8d2112705869c75db8343802200).
- es518881-byte expôs a distribuição publicada para o aluno. [Commit 12a6c5d](https://github.com/lfernandonassau/NBF202602011/commit/12a6c5dfd66f6492dbb49efb74acb927edf98447).

## Limitações conhecidas

- A distribuição implementada é manual, por faculdade e motorista. GPS, otimização de rota, assentos, lotação e atribuição de veículos físicos estão fora do escopo.
- A [API legada de suspensões](docs/API_BACKEND.md#suspensões-e-advertências-no-checkout) está disponível no checkout. O [contrato v1.3](docs/API_BACKEND.md#suspensões-previstas-na-v13) descreve a substituição planejada.
- O roteiro Postman cobre uma parte da API. Distribuição, calendário, avisos e suspensões podem ser explorados pelo Swagger ou pelos testes de integração.
- Os fluxos que dependem de receber e-mail exigem chave para ações de conta e SMTP configurado. Os demais fluxos podem ser reproduzidos com bootstrap e cadastro administrativo direto.

## Documentação complementar

- [Contratos HTTP e exemplos](docs/API_BACKEND.md) · [Especificação técnica e funcional v1.3](docs/MaragoBus_Especificacao_Tecnica_Funcional_Backend_v1_3.md)
- [Bootstrap ADMIN no Compose](docs/BOOTSTRAP_ADMIN.md#provisionar-no-docker-compose) · [Runbook de migração de bancos legados](docs/MIGRACAO_BANCO_LEGADO.md)
- [Ações de conta](docs/ACOES_DE_CONTA.md) · [Cadastro público e reemissão](docs/API_BACKEND.md#cadastro-público) · [Outbox](docs/RUNBOOK_EMAIL_OUTBOX.md)

### Documentos históricos

- [Especificação técnica e funcional v1.1](docs/arquivo/MaragoBus_Especificacao_Tecnica_Funcional_Backend_v1_1.md), base histórica da v1.2.
