# MaragoBus | Guia do backend

## 1. Preparar o computador e o clone

Use os [pré-requisitos e o comando de clone do README](../README.md#1-preparar-e-clonar). No Windows e no macOS, abra o Docker Desktop e aguarde o daemon ficar disponível. No Linux, use Docker Engine com o plugin Compose.

Clone o repositório, abra um terminal no clone e entre em `backend`. Os comandos Docker deste guia partem desse diretório e apontam para o único [Compose principal](../../docker-compose.yaml), na raiz do clone.

```text
cd backend
java -version
docker compose version
docker info
```

Se o Windows não reconhecer `docker`, reabra o terminal após instalar o Docker Desktop. Em uma instalação por usuário, localize `docker.exe` na pasta do Docker Desktop e adicione `resources/bin` ao PATH do terminal. Confira novamente com `docker compose version`.

A entrega usa a porta `18083`, publicada somente em loopback. Se estiver ocupada, libere-a antes de iniciar o projeto.

## 2. Gerar as credenciais locais

Use o bloco de [geração do ambiente no README](../README.md#2-gerar-o-ambiente-local) para o seu terminal. O PostgreSQL lê a senha de inicialização quando o volume está vazio. Conserve o `backend/.env` da mesma instalação para reutilizar o volume.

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

Escolha nome, CPF válido com 11 dígitos, e-mail, endereço, telefone com 10 ou 11 dígitos e senha inicial. Prefira dados fictícios válidos. A senha precisa ter pelo menos 8 caracteres e no máximo 72 bytes em UTF-8. Prepare uma segunda senha diferente para a troca obrigatória.

No PowerShell, leia os dados para a sessão do terminal:

```powershell
$env:MARAGOBUS_BOOTSTRAP_ADMIN_ENABLED = 'true'
$env:MARAGOBUS_BOOTSTRAP_ADMIN_NAME = Read-Host 'Nome'
$env:MARAGOBUS_BOOTSTRAP_ADMIN_CPF = Read-Host 'CPF'
$env:MARAGOBUS_BOOTSTRAP_ADMIN_PHONE = Read-Host 'Telefone'
$env:MARAGOBUS_BOOTSTRAP_ADMIN_ADDRESS = Read-Host 'Endereço'
$env:MARAGOBUS_BOOTSTRAP_ADMIN_EMAIL = Read-Host 'E-mail'
$senha = Read-Host 'Senha inicial' -AsSecureString
$env:MARAGOBUS_BOOTSTRAP_ADMIN_PASSWORD = [Net.NetworkCredential]::new('', $senha).Password
Remove-Variable senha
```

Em Bash, execute:

```bash
export MARAGOBUS_BOOTSTRAP_ADMIN_ENABLED=true
read -rp 'Nome: ' MARAGOBUS_BOOTSTRAP_ADMIN_NAME
read -rp 'CPF: ' MARAGOBUS_BOOTSTRAP_ADMIN_CPF
read -rp 'Telefone: ' MARAGOBUS_BOOTSTRAP_ADMIN_PHONE
read -rp 'Endereço: ' MARAGOBUS_BOOTSTRAP_ADMIN_ADDRESS
read -rp 'E-mail: ' MARAGOBUS_BOOTSTRAP_ADMIN_EMAIL
read -rsp 'Senha inicial: ' MARAGOBUS_BOOTSTRAP_ADMIN_PASSWORD
printf '\n'
export MARAGOBUS_BOOTSTRAP_ADMIN_NAME MARAGOBUS_BOOTSTRAP_ADMIN_CPF MARAGOBUS_BOOTSTRAP_ADMIN_PHONE
export MARAGOBUS_BOOTSTRAP_ADMIN_ADDRESS MARAGOBUS_BOOTSTRAP_ADMIN_EMAIL MARAGOBUS_BOOTSTRAP_ADMIN_PASSWORD
```

Execute a API temporária em primeiro plano. O comando pode ser copiado em uma única linha no PowerShell ou Bash:

```text
docker compose -p docker-compose --env-file .env -f ../docker-compose.yaml run --rm --service-ports -e MARAGOBUS_BOOTSTRAP_ADMIN_ENABLED -e MARAGOBUS_BOOTSTRAP_ADMIN_NAME -e MARAGOBUS_BOOTSTRAP_ADMIN_CPF -e MARAGOBUS_BOOTSTRAP_ADMIN_PHONE -e MARAGOBUS_BOOTSTRAP_ADMIN_ADDRESS -e MARAGOBUS_BOOTSTRAP_ADMIN_EMAIL -e MARAGOBUS_BOOTSTRAP_ADMIN_PASSWORD api
```

Se já houver uma API normal ocupando a porta, use `docker compose -p docker-compose --env-file .env -f ../docker-compose.yaml stop api` antes. Aguarde HTTP `200` com `status: UP` em `http://127.0.0.1:18083/actuator/health`. Em caso de falha de bootstrap, revise os dados e as mensagens do terminal. O bootstrap preserva um ADMIN já existente.

Quando a API temporária estiver saudável, encerre-a com **Ctrl+C**, aguarde a saída e feche o terminal que recebeu os segredos. Abra outro terminal em `backend` e inicie a API normal com o bootstrap desligado. Faça o primeiro login na API normal conforme o roteiro por perfil:

```text
docker compose -p docker-compose --env-file .env -f ../docker-compose.yaml up -d --wait
docker compose -p docker-compose --env-file .env -f ../docker-compose.yaml ps
```

**Fala** — “O bootstrap cria o primeiro administrador com minha senha inicial. Depois, a API diária começa com o bootstrap desligado e exige a troca da senha.”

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

Use CPFs distintos e e-mails livres para os novos cadastros. O login salva o token do perfil e **Authorization** já está configurada para usá-lo. Guarde credenciais, tokens e respostas de login no computador da apresentação.

Envie as operações de escrita individualmente com **Send**. Se usar o **Collection Runner**, selecione somente a pasta **00 — Verificar ambiente**, que contém as consultas públicas. O Swagger está em `http://127.0.0.1:18083/swagger-ui/index.html`.

## 6. Apresentar os fluxos por perfil

1. **Entrar como ADMIN.** Em banco preparado, abra **01 — Login ADMIN** e envie **01.05** com a senha definitiva. Espere `200` e envie **01.06** para conferir o perfil e a sessão liberada. Somente na primeira instalação, siga o procedimento de bootstrap da seção anterior e envie **01.01–01.04** na API normal. Espere `200`, `200` com troca obrigatória, `403` e `204`, respectivamente. Continue em **01.05**.
2. **Preparar os vínculos.** Em **02.01–02.04**, confira os nomes na aba **Body** e envie na ordem. Cada `201` salva um ID. A oferta usa os IDs do curso e da faculdade. Para reaproveitar o catálogo, use **02.05–02.08** e preencha no ambiente `cursoOfertadoId` e `pontoEmbarqueId` de registros ativos.
3. **Cadastrar ALUNO.** Em **03.01 → Body**, ajuste nome, telefone, endereço, e-mail e semestre. Mantenha as referências ao CPF, à senha, à oferta e ao ponto. Clique em **Send** e espere `201`. Envie **03.02** para conferir o aluno pelo ID capturado.
4. **Preparar MOTORISTA.** Se precisar cadastrar, ajuste os dados pessoais em **04.01 → Body**, envie e espere `201`. **04.02** consulta a conta pelo ID capturado e **04.03** lista os usuários. Se já houver motorista, use as credenciais dele no ambiente.
5. **Entrar como ALUNO.** Para um aluno já cadastrado, comece em **05.01** com o CPF e a senha da conta. Após o `200`, envie **05.02**. O script valida e salva `alunoId` a partir de `id` na raiz da resposta. Em `perfilAluno`, lê `cursoOfertadoId`, `cursoId`, `faculdadeId` e `pontoEmbarquePadraoId`, que é salvo como `pontoEmbarqueId`. Os IDs são recuperados mesmo com essas variáveis inicialmente vazias.
6. **Criar reserva.** Envie **06.01** para ver o painel. Dentro da janela de reservas, envie **06.02**. Espere `200` e `statusReserva: CONFIRMADA`. A resposta salva `reservaId` e `dataViagem`. Use **06.03** para ver o histórico.
7. **Visualizar como MOTORISTA.** Envie **07.01** e espere `200`. Envie **08.01** para o resumo e **08.02** para a lista de passageiros. Os filtros usam a data, a faculdade e o ponto da reserva. Confira o nome do aluno e o `reservaId` na resposta.
8. **Demonstrar permissões e encerrar.** **09.01–09.02** retornam `401` sem token e `403` com token de ALUNO na rota do ADMIN. **09.03** exige um CPF de motorista já cadastrado e um e-mail livre para demonstrar `409`. **09.04–09.05** demonstram `400` por dados inválidos. Cada `204` em **10.01–10.03** encerra a sessão do perfil e limpa seu token local.

Se a sessão expirar, reenvie o login do perfil correspondente. Em um erro inesperado, confira o status e a mensagem no corpo da resposta.

## 7. Trabalhar com a janela de reservas

A janela abre **às 17h do dia de transporte anterior**, inclusive, e fecha **às 11h do dia de utilização**, exclusive, no fuso **America/Maceio**. Sábados, domingos e datas cadastradas como sem funcionamento ficam fora do calendário de transporte. Por exemplo, para uma segunda-feira sem bloqueio com a sexta anterior em funcionamento, a janela vai de sexta às 17h até segunda às 11h. A criação usa o horário real do servidor e depende de conta ativa, vínculo e ponto ativos, ausência de suspensão para a data e inexistência de outra reserva confirmada. O POST recebe o ponto e escolhe a data de utilização no servidor.

Fora da janela, apresente cadastros, logins, sessão, perfil, painel, histórico e as validações da pasta 09. Uma tentativa manual de reserva fora da janela com vínculos válidos retorna `409` por regra de negócio. Mostre as consultas do motorista com uma data útil sem bloqueio em `dataViagem`. Um grupo sem reservas confirmadas retorna lista vazia e total zero. Para mostrar um passageiro fora da janela, crie a reserva antes, enquanto a janela estiver aberta, preserve o volume e reutilize a data e os filtros. Para consultar outra data depois de uma reserva, limpe `reservaId` no ambiente para desativar a conferência específica daquele passageiro.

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
