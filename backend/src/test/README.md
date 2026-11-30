# Testes com PostgreSQL isolado

## Newman para usuários e perfil do aluno

Com o backend rodando no perfil `curso-local` e conectado a um PostgreSQL
descartável, execute na pasta `backend`:

```powershell
newman run src/test/postman/Usuario.postman_collection.json --folder Seguranca --ignore-redirects
```

A coleção usa `http://127.0.0.1:18080`. Para outra porta local, passe
`--env-var "baseUrl=http://127.0.0.1:8080"`. A pasta `Administracao` usa
uma sessão de ADMIN ativo com principal UUID e dados fictícios em um banco
novo. A pasta `Aluno` usa uma sessão de ALUNO ativo com principal
`AlunoAutenticado` e um `pontoId` válido. Ambas usam `sessionId` e
`csrfToken` da sessão correspondente. O login padrão do Spring Security
em `curso-local` não emite esses principais. Os testes MockMvc fornecem
os principais esperados à cadeia real de segurança, com CSRF habilitado.

## Suíte Maven

Requisitos: Java 21, Docker disponível e acesso às imagens `postgres:15-alpine`
e ao container auxiliar de limpeza do Testcontainers na primeira execução.
As versões das duas dependências de teste são gerenciadas pelo Spring Boot.

Na pasta `backend`, execute no PowerShell:

```powershell
.\mvnw.cmd test
```

Para executar somente os três testes de persistência:

```powershell
.\mvnw.cmd '-Dtest=PersistenciaAlunoIntegrationTest' test
```

`PostgresTestConfiguration` declara um PostgreSQL descartável, sem volume,
sem reutilização e com porta aleatória. O Spring controla seu ciclo de vida
e fornece a conexão por `@ServiceConnection`. O teste de contexto também
importa essa configuração. Se o Docker falhar, os testes falham; não há
alternativa que use o banco de desenvolvimento nem descarte silencioso dos testes.

O `application.properties` do classpath de testes substitui o arquivo principal,
não importa o `.env` e usa `create-drop` apenas no banco isolado. A URL padrão
de testes aponta para uma porta inválida para impedir o uso acidental da URL
principal quando faltar a configuração do container. A aplicação principal
continua com `ddl-auto=update`.

Os testes de persistência não possuem `@Transactional` envolvendo o teste.
Preparação, limpeza e verificações usam `REQUIRES_NEW`; cada chamada de serviço
real termina sua própria transação antes das verificações. Antes da limpeza,
o teste confere a URL JDBC e o catálogo contra o container esperado. Dados são
limpos entre casos exclusivamente nesse banco e descartados junto com o container.

Casos cobertos:

- Commit do cadastro: usuário e perfil são relidos após a chamada do serviço.
- Rollback: um trigger temporário rejeita o INSERT do perfil apenas para o aluno
  do cenário de falha. O trigger confirma que o usuário já está presente na mesma
  transação e inclui seu UUID na exceção PostgreSQL (`23514`). Uma nova transação
  comprova a ausência desse usuário e perfil, mantendo um cadastro já confirmado.
  O trigger e sua função são removidos em `finally`.
- Dirty checking: oferta, semestre e ponto são atualizados pelo serviço existente,
  sem `save()` adicional. Uma nova transação relê os campos persistidos e confirma
  os mesmos IDs de perfil e usuário e a ausência de registros adicionais.

## Newman para datas sem funcionamento

Use o perfil `curso-local` e um PostgreSQL descartável sem volume persistente.
Na pasta `backend`, execute em um terminal:

```powershell
docker run --rm -d --name maragobus-newman-calendario -p 127.0.0.1:15439:5432 -e POSTGRES_DB=maragobus_newman -e POSTGRES_USER=newman -e POSTGRES_PASSWORD=newman_ficticio postgres:15-alpine
docker exec maragobus-newman-calendario pg_isready -h 127.0.0.1 -U newman -d maragobus_newman
$env:SPRING_DATASOURCE_URL='jdbc:postgresql://127.0.0.1:15439/maragobus_newman'
$env:SPRING_DATASOURCE_USERNAME='newman'
$env:SPRING_DATASOURCE_PASSWORD='newman_ficticio'
$env:SPRING_JPA_HIBERNATE_DDL_AUTO='create-drop'
$env:SPRING_SECURITY_USER_NAME='newman'
$env:SPRING_SECURITY_USER_PASSWORD='$2a$10$X/AS2gP5tZVqSHQqsvkkaO/nQC40hw9X73fmmqcS8DY2pONCSt0u2'
$env:SERVER_PORT='18080'
.\mvnw.cmd spring-boot:run '-Dspring-boot.run.profiles=curso-local'
```

Após a inicialização da API, execute em outro terminal na pasta `backend`:

```powershell
newman run src/test/postman/DataSemFuncionamento.postman_collection.json --folder Seguranca --ignore-redirects
```

A pasta `Administracao` exige um administrador ativo fictício no banco isolado,
uma sessão autenticada com papel ADMIN e principal UUID, e o token CSRF dessa
sessão. Preencha `sessionId`, `csrfToken` e uma `dataFutura` útil por variáveis
locais de execução. O usuário padrão do Spring Security não fornece a identidade
exigida. A suíte MockMvc cobre o fluxo administrativo enquanto a autenticação
local estiver pendente.

Ao terminar, encerre a API com Ctrl+C e execute
`docker stop maragobus-newman-calendario` para descartar o banco.

## Snapshot acadêmico das reservas

O histórico e o comprovante expõem `faculdadeId`, `faculdadeNome`, `cursoId`,
`cursoNome`, `cursoOfertadoId`, `modalidadeEnsino` e `semestre` registrados na
reserva. Cada valor ausente aparece como `null`. As novas colunas são
anuláveis para preservar reservas legadas e a criação exige o snapshot completo.
A listagem de passageiros também lê a faculdade da reserva. Quando informado,
o filtro por faculdade compara somente o ID registrado no snapshot.

O resumo do motorista inclui as reservas sem ID de faculdade em um grupo
com `faculdadeId` e `faculdadeNome` nulos, com os totais por ponto de
embarque. O grupo conta em `totalReservas`. `quantidadeFaculdades` conta
somente os IDs de faculdade conhecidos. Reservas legadas permanecem com
os dados gravados originalmente.
