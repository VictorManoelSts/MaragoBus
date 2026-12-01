# MaragoBus em Docker para a Aula 11

Execute os comandos no PowerShell, a partir de `backend`, com Java 21 e Docker Compose disponíveis. O projeto Compose `maragobus-apresentacao` publica apenas a API, em `http://127.0.0.1:18080` por padrão. A API usa `postgres:5432` na rede interna e o banco usa o volume `maragobus-apresentacao_postgres_apresentacao`.

O Compose faz o Tomcat escutar em `0.0.0.0:8080` dentro do contêiner para receber o tráfego da porta publicada. No host, a publicação continua restrita a `127.0.0.1`.

Os exemplos assumem que `docker` está no `PATH`. Se o Docker Desktop estiver instalado em outro local, use o caminho completo do executável.

## Preparar e iniciar

Gere as credenciais locais uma única vez. Preserve o arquivo `.env.apresentacao`, que é ignorado pelo Git. PostgreSQL usa essas credenciais na primeira inicialização do volume. Se precisar trocar a porta HTTP, adicione `APRESENTACAO_API_PORT` ao arquivo.

```powershell
if (-not (Test-Path -LiteralPath '.env.apresentacao')) {
    $bytes = New-Object byte[] 32
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    @(
        "APRESENTACAO_POSTGRES_PASSWORD=$([guid]::NewGuid().ToString('N'))"
        "APRESENTACAO_JWT_SECRET_BASE64=$([Convert]::ToBase64String($bytes))"
    ) | Set-Content -LiteralPath '.env.apresentacao' -Encoding Ascii
}
```

Gere o JAR padrão com `.\mvnw.cmd package '-DskipTests'` e confirme `spring-boot:repackage` no log. Se já tiver um JAR executável em outro arquivo diretamente em `target`, defina `APRESENTACAO_JAR_FILE` com o caminho relativo ao backend em `.env.apresentacao` e prossiga para o Compose.

```powershell
$compose = @('compose', '--env-file', '.env.apresentacao', '-f', 'compose.apresentacao.yaml')
docker @compose config -q
if ($LASTEXITCODE -ne 0) { throw 'Configuração Compose inválida.' }
docker @compose build api
if ($LASTEXITCODE -ne 0) { throw 'Falha ao construir a imagem da API.' }
docker @compose up -d
docker @compose ps
docker @compose logs --tail 100 api
curl.exe -i http://127.0.0.1:18080/api/cursos
```

Confirme a mensagem `Started MaragobusApplication` antes da requisição. Na primeira inicialização, o Flyway aplica as migrações e o Hibernate valida o esquema. A chamada sem token deve retornar HTTP 401.

O usuário, o banco e o perfil podem ser definidos com `APRESENTACAO_POSTGRES_USER`, `APRESENTACAO_POSTGRES_DB` e `APRESENTACAO_SPRING_PROFILES_ACTIVE`. Use o mesmo arquivo de ambiente em todas as operações com o volume.

## Parar, reiniciar e verificar persistência

Use `docker @compose stop` para parar e `docker @compose up -d` para retomar. Para remover os contêineres da apresentação, execute `docker @compose down` sem opções de remoção de volumes.

Para demonstrar persistência, insira um curso fictício, remova os contêineres, suba o mesmo projeto novamente e consulte o registro.

```powershell
$inserir = "INSERT INTO cursos (id, nome, ativo) VALUES ('aedccf3b-63de-4699-a533-30deaf79f9a7', 'Curso ficticio Aula 11', true) ON CONFLICT (id) DO NOTHING;"
$consultar = "SELECT id, nome, ativo FROM cursos WHERE id = 'aedccf3b-63de-4699-a533-30deaf79f9a7';"

$inserir | docker @compose exec -T postgres sh -c 'psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB"'
if ($LASTEXITCODE -ne 0) { throw 'Falha ao gravar o curso fictício.' }
docker @compose down
docker @compose up -d
$consultar | docker @compose exec -T postgres sh -c 'psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB"'
```

A consulta deve retornar o mesmo UUID e nome. A API volta a aceitar conexões quando a inicialização do Spring Boot terminar.
