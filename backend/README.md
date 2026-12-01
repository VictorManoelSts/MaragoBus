# MaragoBus · Backend

Guia da entrega acadêmica de 04/12/2026. Consulte os [contratos HTTP](docs/API_BACKEND.md), a [especificação v1.2](docs/MaragoBus_Especificacao_Tecnica_Funcional_Backend_v1_2.md) e o [Card #30](https://trello.com/c/9DIscuZ1).

## Execução local

Use JDK 21 (`java -version`), Docker com daemon em execução e o Maven Wrapper. Execute a API com o perfil `curso-local`, que escuta em `127.0.0.1` e autoriza por padrão as origens locais nas portas 5173 e 5174. A porta HTTP padrão é 8080. Selecione um banco de ensaio e use contas fictícias.

O `docker-compose.yaml` na raiz do repositório sobe somente o PostgreSQL 15. Usa `POSTGRES_DB`, `POSTGRES_USER` e `POSTGRES_PASSWORD` da raiz ou do ambiente, publica a porta 5432 em todas as interfaces e mantém o volume `postgres_data`. Use esse Compose somente em ambiente isolado e se o volume for destinado ao desenvolvimento. O comando abaixo cria uma instância descartável para validação local, com porta restrita ao loopback.

Para a apresentação da Aula 11, use o [roteiro de Docker Compose com PostgreSQL persistente](docs/APRESENTACAO_DOCKER.md). O roteiro descartável desta seção continua disponível para a validação local da API.

Na pasta `backend`, no PowerShell:

```powershell
$env:POSTGRES_DB = 'maragobus'
$env:POSTGRES_USER = 'maragobus_demo'
$aleatorio = [System.Security.Cryptography.RandomNumberGenerator]::Create()
try {
    $bytes = New-Object byte[] 32
    $aleatorio.GetBytes($bytes)
    $env:POSTGRES_PASSWORD = [Convert]::ToBase64String($bytes)
    $aleatorio.GetBytes($bytes)
    $env:JWT_SECRET_BASE64 = [Convert]::ToBase64String($bytes)
} finally {
    $aleatorio.Dispose()
}

docker run --rm -d --name maragobus-card30-db -p 127.0.0.1:15432:5432 -e POSTGRES_DB -e POSTGRES_USER -e POSTGRES_PASSWORD postgres:15
if ($LASTEXITCODE -ne 0) { throw 'Falha ao iniciar o PostgreSQL descartável.' }
docker exec maragobus-card30-db pg_isready -h 127.0.0.1 -U $env:POSTGRES_USER -d $env:POSTGRES_DB
$env:SPRING_DATASOURCE_URL = 'jdbc:postgresql://127.0.0.1:15432/maragobus'
$env:SPRING_PROFILES_ACTIVE = 'curso-local'
$env:SERVER_ADDRESS = '127.0.0.1'
$env:EMAIL_OUTBOX_HABILITADO = 'false'
```

Se `pg_isready` ainda indicar inicialização, repita a verificação até o banco aceitar conexões. Faça o [bootstrap do administrador](docs/BOOTSTRAP_ADMIN.md#configuração-local) na mesma sessão. O último comando do bootstrap inicia a API. O Flyway aplica as migrações e registra o histórico antes do bootstrap. O Hibernate usa `ddl-auto=validate`. Em banco legado, siga o [runbook Flyway](docs/RUNBOOK_MIGRACAO_FLYWAY.md) antes da primeira inicialização. O baseline configurado é 1.0.

| Configuração | Uso |
| --- | --- |
| `POSTGRES_USER`, `POSTGRES_PASSWORD` | Credenciais de conexão. O backend importa opcionalmente `../.env`. As variáveis do processo do roteiro definem a conexão com o banco descartável. |
| `SPRING_DATASOURCE_URL` | Sobrescreve `jdbc:postgresql://localhost:5432/maragobus`. Ajuste a URL se mudar o banco ou a porta. |
| `JWT_SECRET_BASE64` | Base64 de pelo menos 32 bytes aleatórios. A API exige a chave na inicialização. |
| `SPRING_PROFILES_ACTIVE`, `SERVER_PORT` | Perfil e porta HTTP. Ajuste também `baseUrl` no Postman se mudar a porta. |
| `CORS_ALLOWED_ORIGINS`, `CORS_ALLOW_CREDENTIALS` | Origens do navegador e suporte a credenciais CORS. Sem perfil local a lista padrão é vazia. O Postman usa Bearer diretamente. |
| `MARAGOBUS_BOOTSTRAP_ADMIN_*` | Provisionamento inicial. Desabilite após a criação e a rotação da senha. |
| `ACOES_CONTA_CHAVE_BASE64`, `EMAIL_OUTBOX_*`, `EMAIL_SMTP_*` | Ações com e-mail exigem configuração específica. [Runbook da outbox](docs/RUNBOOK_EMAIL_OUTBOX.md) e [contratos de conta](docs/ACOES_DE_CONTA.md). |

Para gerar o artefato de build, execute `.\mvnw.cmd package '-DskipTests'`. Para a suíte, execute `.\mvnw.cmd test` ou `.\mvnw.cmd clean verify`. As integrações usam PostgreSQL 15 gerenciado pelo Testcontainers. [Guia de testes](src/test/README.md) e [CI](CI.md).

## Demonstração no Postman

1. Importe a [coleção v2.1](docs/postman/MaragoBus.postman_collection.json) e o [ambiente local](docs/postman/MaragoBus-local.postman_environment.json). Selecione o ambiente e confira `baseUrl`.
2. Preencha somente nos valores locais do ambiente `adminSenhaInicial` com a senha de bootstrap e `adminSenha`, `alunoSenha` e `motoristaSenha` com senhas distintas para o ensaio. Para interpolação JSON no Postman, use caracteres sem aspas, barras invertidas ou quebras de linha. Os CPFs de exemplo são fixtures de teste e os e-mails usam o domínio reservado `example.test`.
3. Execute as pastas 01 a 04 em ordem. A pasta 01 é de uso único para a conta com troca pendente. Confira o `403` antes da troca, o `401` com o token revogado e faça novo login na pasta 02. O Postman captura os tokens e os UUIDs retornados.
4. Dentro da janela de criação, execute 05, 06 e 07 nessa ordem. O motorista consulta a data retornada pela criação enquanto a reserva está confirmada. Execute a pasta 08 com tokens válidos. A pasta 09 contém operações avulsas de desativação e reativação para depois da demonstração. Refaça o login do papel correspondente se passarem 15 minutos.
5. Confira as asserções no Runner, feche a API e execute `docker stop maragobus-card30-db` para remover o container descartável criado para este roteiro. Limpe os valores locais do Postman antes de compartilhar qualquer exportação. Se repetir a demonstração completa, use outro banco vazio.

Na sexta-feira, 04/12/2026, sem bloqueios no calendário, a criação funciona antes das 11h para o próprio dia ou a partir das 17h para segunda-feira, 07/12. Entre 11h e 17h, faça o login ALUNO da pasta 05 e use a pasta 10 para mostrar o `409`. Se houver uma reserva criada no ensaio, consulte o histórico e preencha `dataUtilizacao` no ambiente para consultar a data com o motorista.

Consulte o [registro de verificação](docs/VERIFICACAO_CARD_30.md) para reproduzir as verificações pendentes.
