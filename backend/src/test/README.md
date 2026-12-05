# Testes com PostgreSQL isolado

## Newman para JWT, sessões e permissões

Com Java 21, Docker em execução e Node.js disponíveis, rode na pasta `backend`.

~~~powershell
.\mvnw.cmd package '-DskipTests'
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\src\test\postman\run-jwt-newman.ps1 -ApiPort 18084
~~~

O script cria um PostgreSQL descartável em porta aleatória de loopback, gera uma
chave JWT temporária e inicia uma API com Flyway na porta indicada por `-ApiPort`.
Use 18084, a porta padrão do runner, ou informe outra porta livre. A API definitiva usa 18083.
O runner carrega três contas fictícias com BCrypt, executa a [coleção JWT](postman/Jwt.postman_collection.json)
e encerra a API e o contêiner descartáveis. [Ambiente definitivo](../../docs/GUIA_BACKEND.md).
Os logs do processo local são gravados em `target`.

A coleção faz login para ALUNO, MOTORISTA e ADMIN e consulta uma rota autorizada
para cada perfil. Também verifica `401` sem token, `403` em operações proibidas,
rotação, revogação por replay, isolamento entre sessões, logout e logout-all.
As coleções anteriores registram os contratos históricos dos controllers. Use a
coleção JWT para autenticação no backend atual.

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
continua com `ddl-auto=validate`.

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
