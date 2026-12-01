# Operação da outbox de e-mail

O worker envia os e-mails de recuperação de senha, verificação de e-mail, alteração de e-mail, ativação administrativa, verificação do cadastro público e decisão sobre a solicitação de cadastro. Nos fluxos com código, a emissão grava o hash do token e o envelope AES-GCM na mesma transação. O worker lê somente registros confirmados.

Os templates `CADASTRO_APROVADO` e `CADASTRO_REJEITADO` são enfileirados na transação da decisão administrativa com o payload `solicitacaoId=<UUID>;status=<APROVADA|REJEITADA>`. Antes de cada envio, o worker confere o formato, a correspondência entre template e status e a existência de uma solicitação com o mesmo destinatário, o status esperado, a data da decisão e o identificador do administrador. Os textos informam o resultado sem incluir o parecer administrativo, dados da solicitação ou códigos.

## Configuração

Aplique a migration Flyway `V1_10__processamento_email_outbox.sql` e configure as variáveis nas instâncias que vão enviar. Injete a chave e as credenciais pelo gerenciador de segredos.

| Variável | Padrão | Uso |
| --- | --- | --- |
| `EMAIL_OUTBOX_HABILITADO` | `false` | Use `true` para habilitar o agendamento. A emissão transacional continua enfileirando quando o worker está desabilitado. |
| `EMAIL_SMTP_HOST` | vazio | Nome DNS do servidor SMTP, obrigatório ao habilitar. |
| `EMAIL_SMTP_PORTA` | `587` | Porta SMTP com STARTTLS obrigatório, TLS 1.2 ou 1.3 e validação do certificado e do nome do servidor. |
| `EMAIL_SMTP_USUARIO`, `EMAIL_SMTP_SENHA` | vazios | Preencha ambos para autenticação. Deixe ambos vazios para um relay que aceite conexões sem autenticação. |
| `EMAIL_SMTP_REMETENTE` | vazio | Endereço único autorizado pelo relay, obrigatório ao habilitar. |
| `EMAIL_SMTP_TIMEOUT_MS` | `10000` | Limite em milissegundos para cada operação de conexão, leitura ou escrita. |
| `ACOES_CONTA_CHAVE_BASE64` | vazio | Chave AES de 32 bytes em Base64, compartilhada por emissores e consumidores. |
| `EMAIL_OUTBOX_INTERVALO` | `PT15S` | Espera entre o fim de um lote e o início do seguinte. |
| `EMAIL_OUTBOX_TAMANHO_LOTE` | `10` | Máximo de registros elegíveis examinados por ciclo em cada instância. |
| `EMAIL_OUTBOX_MAX_TENTATIVAS` | `5` | Máximo de tentativas, incluindo as interrompidas. Use valores iguais entre réplicas. |
| `EMAIL_OUTBOX_ATRASO_INICIAL` | `PT30S` | Espera após a primeira falha SMTP. Dobra a cada tentativa até o teto configurado. |
| `EMAIL_OUTBOX_ATRASO_MAXIMO` | `PT5M` | Teto do backoff. |
| `EMAIL_OUTBOX_PRAZO_ABANDONO` | `PT2M` | Prazo até uma tentativa interrompida voltar a ficar elegível. |

As durações usam ISO 8601. Cada lote utiliza uma conexão do pool em autocommit. O worker usa um lock de sessão do PostgreSQL por mensagem durante o envio e a confirmação. A conexão deve manter a mesma sessão de ponta a ponta, inclusive quando passar por um pooler. Use conexão direta ou pooling por sessão.

## Diagnóstico

Consulte apenas metadados com acesso operacional ao banco. `processar_apos` representa a próxima tentativa em `PENDENTE` e o início da elegibilidade para recuperação em `PROCESSANDO`.

```sql
SELECT id, tipo_template, status, tentativas, criado_em, processar_apos,
       finalizado_em, motivo_falha
FROM email_outbox
WHERE tipo_template IN ('RECUPERACAO_SENHA', 'VERIFICACAO_EMAIL',
                        'ALTERACAO_EMAIL', 'ATIVACAO_ADMINISTRATIVA',
                        'VERIFICACAO_EMAIL_CADASTRO', 'CADASTRO_APROVADO', 'CADASTRO_REJEITADO')
  AND status IN ('PENDENTE', 'PROCESSANDO', 'FALHA_DEFINITIVA')
ORDER BY criado_em DESC
LIMIT 100;
```

`PAYLOAD_INVALIDO` indica que os metadados da notificação de decisão não seguem o formato esperado ou divergem do template. `DECISAO_INVALIDA` indica que a solicitação está ausente ou que o destinatário, o status ou os campos da decisão administrativa não conferem. Ambos encerram a mensagem sem envio. As notificações de decisão usam o mesmo backoff, limite de tentativas e limpeza terminal dos demais e-mails.

`SMTP` indica erro de entrega com retentativa agendada. `LIMITE_TENTATIVAS` indica que o orçamento terminou, inclusive em processamento interrompido. `TOKEN_INVALIDO` cobre token expirado, revogado, consumido ou ausente. `ENVELOPE_INVALIDO` indica falha de validação criptográfica ou de formato. `FALHA_LEGADA` identifica estado terminal convertido pela migration. Os estados terminais removem o envelope e o destinatário. As mensagens do worker registram somente identificadores e contadores operacionais, sem exceções SMTP. Mantenha desativados o trace de protocolo SMTP e o log de parâmetros SQL.

A solicitação de cadastro e a reemissão do código retornam HTTP 503 se a chave de criptografia estiver ausente. Mensagens de verificação gravadas antes da correção tinham apenas metadados e terminam com `ENVELOPE_INVALIDO`. O hash da solicitação é unidirecional e o código dessas mensagens é irrecuperável. O encerramento da mensagem na outbox não altera a solicitação. Ao receber um novo pedido, o cadastro público libera o CPF e o e-mail de solicitações pendentes vencidas.

## Recuperação após interrupção

1. Restabeleça o acesso ao PostgreSQL e ao relay. Valide DNS, STARTTLS, confiança no certificado, remetente e credenciais. Mantenha a chave que cifrou os envelopes pendentes.
2. Habilite o worker e reinicie a aplicação. O PostgreSQL libera o lock ao encerrar a sessão original. Depois do prazo de abandono, registros em `PROCESSANDO` voltam a ser elegíveis. Enquanto a sessão original mantiver o lock, outra instância pula o registro.
3. Verifique a queda do volume pendente e a evolução dos estados pela consulta. Valores antigos em `PROCESSANDO` podem indicar uma sessão antiga ainda aberta. Confirme que o worker original parou e que o PostgreSQL encerrou a sessão antes de intervir.
4. Se a linha estiver em falha definitiva, solicite nova emissão pelo fluxo de conta correspondente, conforme as regras daquele fluxo. As retentativas preservam a validade original do token. Antes de trocar a chave, drene os envelopes vigentes ou coordene sua expiração com as instâncias que os cifraram.

## Aceite SMTP e deduplicação

`ENVIADO` indica aceite pelo relay. Problemas posteriores de entrega podem gerar devoluções no provedor. Um worker que perde a sessão do PostgreSQL enquanto o SMTP está em andamento pode ter o envio aceito mesmo sem conseguir confirmar o estado no banco. Após o prazo de abandono outro worker pode reenviar se a validação do template passar novamente e houver tentativas disponíveis.

Cada tentativa reutiliza o `Message-ID` `<ID-DA-OUTBOX@outbox.maragobus.invalid>`. Se o provedor oferecer deduplicação por esse cabeçalho, habilite-a no relay. SMTP padrão não garante deduplicação nem entrega exatamente uma vez. Entre a verificação do token e o aceite SMTP, a validade pode mudar. O endpoint de confirmação continua verificando validade, revogação e consumo.
