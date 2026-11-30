# Bootstrap do primeiro administrador

O bootstrap é executado na inicialização do backend após as migrações do Flyway. Use-o para provisionar o primeiro administrador de um banco PostgreSQL. Com a opção omitida ou definida como `false`, o bootstrap fica desabilitado.

## Configuração local

Com o PostgreSQL em execução, prepare a configuração usual de conexão e do JWT. Na pasta `backend`, defina as variáveis abaixo no ambiente do processo. Os valores de cadastro são fictícios.

| Variável obrigatória | Valor ou exemplo |
| --- | --- |
| `MARAGOBUS_BOOTSTRAP_ADMIN_ENABLED` | `true` |
| `MARAGOBUS_BOOTSTRAP_ADMIN_NAME` | `Administrador Fictício` |
| `MARAGOBUS_BOOTSTRAP_ADMIN_CPF` | `529.982.247-25` |
| `MARAGOBUS_BOOTSTRAP_ADMIN_EMAIL` | `administrador@example.invalid` |
| `MARAGOBUS_BOOTSTRAP_ADMIN_PHONE` | `82900000000` |
| `MARAGOBUS_BOOTSTRAP_ADMIN_ADDRESS` | `Rua Fictícia, 100` |
| `MARAGOBUS_BOOTSTRAP_ADMIN_PASSWORD` | Senha exclusiva gerada para a conta, de pelo menos 8 caracteres e até 72 bytes em UTF-8 |

Injete a senha pelo gerenciador de segredos do ambiente. Para um teste local em PowerShell, leia a senha sem eco e execute o backend na mesma sessão.

```powershell
$env:MARAGOBUS_BOOTSTRAP_ADMIN_ENABLED = 'true'
$env:MARAGOBUS_BOOTSTRAP_ADMIN_NAME = 'Administrador Fictício'
$env:MARAGOBUS_BOOTSTRAP_ADMIN_CPF = '529.982.247-25'
$env:MARAGOBUS_BOOTSTRAP_ADMIN_EMAIL = 'administrador@example.invalid'
$env:MARAGOBUS_BOOTSTRAP_ADMIN_PHONE = '82900000000'
$env:MARAGOBUS_BOOTSTRAP_ADMIN_ADDRESS = 'Rua Fictícia, 100'
$senhaBootstrap = Read-Host 'Senha da conta fictícia' -AsSecureString
try {
    $env:MARAGOBUS_BOOTSTRAP_ADMIN_PASSWORD = [System.Net.NetworkCredential]::new('', $senhaBootstrap).Password
    .\mvnw.cmd spring-boot:run
} finally {
    Remove-Item Env:MARAGOBUS_BOOTSTRAP_ADMIN_PASSWORD
    $senhaBootstrap.Dispose()
}
```

Após confirmar a criação e o login em `POST /api/auth/login` com o CPF sem pontuação, encerre o processo, defina `MARAGOBUS_BOOTSTRAP_ADMIN_ENABLED=false`, remova as variáveis de cadastro e reinicie. Em uma implantação com várias instâncias, desabilite o bootstrap em todas elas e remova a senha da configuração de implantação.

## Comportamento e auditoria

Quando habilitado, o bootstrap exige configuração válida em cada inicialização. A transação adquire um bloqueio PostgreSQL `SHARE ROW EXCLUSIVE` sobre `usuarios`, que serializa a verificação e a criação, inclusive com a tabela vazia. Qualquer ADMIN existente, inclusive inativo, encerra o procedimento sem alterar a conta. Se for necessário criar o ADMIN e o CPF ou o e-mail já estiver em uso, a inicialização falha. A conta e o evento de auditoria `BOOTSTRAP_ADMIN`, de origem `SISTEMA`, são gravados juntos.

O backend omite os detalhes retornados pelo driver PostgreSQL que podem conter valores da linha rejeitada. Durante o provisionamento, mantenha desativado o registro de parâmetros SQL no backend e no servidor PostgreSQL.

## Credencial inicial

A credencial provisionada funciona no login normal. O backend possui `UsuarioService.alterarSenha`, que valida a senha atual e aplica BCrypt à nova senha, mas esse serviço não está exposto pela API e não há controle de troca obrigatória no primeiro acesso. Uma extensão mínima para permitir rotação seria ligar esse serviço a uma rota autenticada de autoatendimento. Tornar a troca obrigatória exigiria também persistir o estado da credencial e restringir o acesso até a troca. Esta entrega mantém o fluxo JWT atual.
