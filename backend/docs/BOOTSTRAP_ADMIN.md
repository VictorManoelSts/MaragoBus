# Bootstrap do primeiro administrador

O bootstrap é executado na inicialização do backend após as migrações do Flyway. Use-o para provisionar o primeiro administrador de um banco PostgreSQL. Com a opção omitida ou definida como `false`, o bootstrap fica desabilitado.

## Provisionar no Docker Compose

Execute a partir de `backend`, depois de [gerar o ambiente, compilar o JAR, construir a imagem e iniciar o PostgreSQL](../README.md#instalação-com-docker-compose). Use este procedimento somente se o banco ainda precisar do primeiro ADMIN. O contêiner temporário usa o mesmo PostgreSQL e a mesma porta `18083` da API normal.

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
$senha.Dispose()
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

Se já houver uma API normal ocupando a porta, use `docker compose -p docker-compose --env-file .env -f ../docker-compose.yaml stop api` antes. Em outro terminal ou no navegador, aguarde HTTP `200` com `status: UP` em `http://127.0.0.1:18083/actuator/health`. Em caso de falha de bootstrap, revise os dados, as mensagens do terminal e o [diagnóstico de instalação](GUIA_BACKEND.md#diagnosticar-a-instalação). O bootstrap preserva um ADMIN já existente.

Quando a API temporária estiver saudável, encerre-a com **Ctrl+C**, aguarde a saída e feche o terminal que recebeu os segredos. Abra outro terminal em `backend` e inicie a API normal com o bootstrap desligado. O Compose define explicitamente o bootstrap como desabilitado no serviço normal.

```text
docker compose -p docker-compose --env-file .env -f ../docker-compose.yaml up -d --wait
docker compose -p docker-compose --env-file .env -f ../docker-compose.yaml ps
```

Confirme novamente HTTP `200` e `status: UP` em <http://127.0.0.1:18083/actuator/health>. Faça o primeiro login na API normal. No Postman, envie **01.01–01.04** para entrar com a senha inicial, conferir a troca obrigatória e trocar a senha. Envie **01.05–01.06** para entrar com a senha definitiva e conferir a sessão liberada. [Configuração do Postman](GUIA_BACKEND.md#5-abrir-swagger-e-configurar-o-postman)

## Comportamento e auditoria

Quando habilitado, o bootstrap exige configuração válida em cada inicialização. A transação adquire um bloqueio PostgreSQL `SHARE ROW EXCLUSIVE` sobre `usuarios`, que serializa a verificação e a criação, inclusive com a tabela vazia. Qualquer ADMIN existente, inclusive inativo, encerra o procedimento sem alterar a conta. Se for necessário criar o ADMIN e o CPF ou o e-mail já estiver em uso, a inicialização falha. A conta e o evento de auditoria `BOOTSTRAP_ADMIN`, de origem `SISTEMA`, são gravados juntos.

O backend omite os detalhes retornados pelo driver PostgreSQL que podem conter valores da linha rejeitada. Durante o provisionamento, mantenha desativado o registro de parâmetros SQL no backend e no servidor PostgreSQL.

## Credencial inicial

Na API normal, envie o CPF sem pontuação e a senha inicial a `POST /api/auth/login`. A credencial provisionada exige troca de senha. Consulte `GET /api/auth/session` e confirme `alteracaoSenhaObrigatoria: true`. Envie `senhaAtual` e `novaSenha` a `POST /api/auth/alterar-senha` com o Bearer do primeiro login. Após o `204`, faça novo login com a senha definitiva. [Contrato de autenticação](API_BACKEND.md#autenticação-e-sessão).
