# Recuperação de senha, verificação de e-mail e ativação

Todos os endpoints abaixo usam `POST`. As confirmações recebem o token no corpo JSON, sobre HTTPS fora do ambiente local.

| Rota | Autorização | Corpo | Sucesso |
| --- | --- | --- | --- |
| `/api/auth/recuperacao-senha` | Pública | `{"identificador":"conta@example.test"}` ou CPF | `202` sem corpo |
| `/api/auth/recuperacao-senha/confirmacao` | Token de recuperação | `{"token":"…","novaSenha":"…"}` | `204` |
| `/api/auth/verificacao-email` | Sessão JWT regular | Vazio | `202` |
| `/api/auth/verificacao-email/confirmacao` | Token de verificação | `{"token":"…"}` | `204` |
| `/api/auth/alteracao-email` | Sessão JWT regular | `{"email":"novo@example.test"}` | `202` |
| `/api/auth/alteracao-email/confirmacao` | Token de alteração | `{"token":"…"}` | `204` |
| `/api/usuarios/com-ativacao` | Administrador | Estrutura de `POST /api/usuarios` com dados pessoais sem senha | `201` |
| `/api/usuarios/{id}/ativacao` | Administrador | Vazio | `202` |
| `/api/auth/ativacao/confirmacao` | Token de ativação | `{"token":"…","novaSenha":"…"}` | `204` |

A recuperação devolve o mesmo `202` para CPF ou e-mail inexistente, conta indisponível ou solicitação limitada. Em uma janela móvel de 60 minutos, o PostgreSQL limita a três emissões por conta, inclusive entre CPF e e-mail alternados. O limite de tentativas aceita até seis por identificador normalizado, 20 por IP e 300 ao todo, por janela. O servidor usa o endereço remoto do servlet. Em deployments com proxy, use encaminhamento de IP apenas de proxies confiáveis que sobrescrevam os cabeçalhos externos.

O token de recuperação expira em 30 minutos. Os tokens de verificação, alteração e ativação expiram em 24 horas. A confirmação na hora exata da expiração retorna `400`, assim como token revogado, consumido ou de outra finalidade. A redefinição aplica o validador de senha atual, rejeita a senha vigente e revoga todas as sessões da conta. Senha inválida ou reutilizada retorna `409` e preserva o token para correção.

O pedido de alteração normaliza e reserva o destino enquanto o token estiver vigente. A confirmação troca o endereço e registra a comprovação. Um pedido novo substitui o anterior, e o endereço vigente é usado até a confirmação. Conflitos de e-mail retornam `409`. As sessões abertas seguem a política vigente. As confirmações geram auditoria sem endereços, CPF ou credenciais.

O cadastro com ativação exige aprovação pelo administrador que cria a conta e registra a solicitação em auditoria. A conta fica impedida de autenticar enquanto a ativação estiver pendente. O reenvio exige administrador e conta elegível. O token confirma o e-mail e encerra a pendência quando a conta está ativa administrativamente, habilitada e desbloqueada. O checkout atual também exige ausência de suspensão vigente. Na regra prevista da v1.3, a suspensão de transporte deixa de condicionar a confirmação por token, conforme a [especificação vigente](MaragoBus_Especificacao_Tecnica_Funcional_Backend_v1_3.md#84-visibilidade-e-auditoria). O cadastro administrativo existente continua disponível. A aprovação do cadastro público existente preserva a data de verificação já comprovada.

## Configuração e contrato com a outbox

Configure `ACOES_CONTA_CHAVE_BASE64` com 32 bytes criptograficamente aleatórios em Base64, em configuração secreta separada da chave JWT e compartilhada pelas instâncias autorizadas. Sem a chave, solicitações que precisam emitir mensagens retornam `503`. A migration `V1_9` exige unicidade de e-mail sem distinção de maiúsculas ou espaços externos. Resolva colisões legadas antes de aplicar a migration.

A emissão do token e a inserção em `email_outbox` ocorrem na mesma transação. A tabela de tokens guarda SHA-256, finalidade, titular, destino e as datas de emissão, expiração, consumo e revogação. Os quatro templates têm os mesmos nomes das finalidades. Para eles, `payload_seguro` usa o formato `v1.` seguido de Base64 URL-safe sem padding contendo nonce de 12 bytes, texto cifrado e tag GCM de 16 bytes. A chave permanece fora do banco. O `correlation_id` é o identificador do registro de token.

O worker da outbox verifica o registro correlacionado antes de abrir o envelope, envia o código por SMTP com STARTTLS obrigatório e limpa o conteúdo ao finalizar. Consulte [o runbook da outbox](RUNBOOK_EMAIL_OUTBOX.md) para configuração, recuperação e limites de entrega.

## Testes locais em conta fictícia

Os comandos abaixo usam Docker e Node.js a partir da pasta backend.

```powershell
.\mvnw.cmd clean verify
.\src\test\postman\run-jwt-newman.ps1 -AcoesConta
```

O script inicia PostgreSQL descartável e a API em loopback, carrega as contas fictícias e executa a coleção `AcaoConta.postman_collection.json`. O executor lê os envelopes da outbox desse banco e transfere cada credencial em memória para o Newman. A saída apresenta apenas o resultado por pasta e o total de requisições e asserções. A mesma coleção pode ser importada no Postman e executada por pasta com variáveis locais de sessão e de confirmação.
