# Operação da outbox de e-mail

O worker envia os e-mails de recuperação de senha, verificação de e-mail, alteração de e-mail e ativação administrativa. As ações gravam o token e o envelope AES-GCM na mesma transação. O worker lê somente registros confirmados. Os templates legados de cadastro público ficam fora do consumo deste worker.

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
                        'ALTERACAO_EMAIL', 'ATIVACAO_ADMINISTRATIVA')
  AND status IN ('PENDENTE', 'PROCESSANDO', 'FALHA_DEFINITIVA')
ORDER BY criado_em DESC
LIMIT 100;
```

`SMTP` indica erro de entrega com retentativa agendada. `LIMITE_TENTATIVAS` indica que o orçamento terminou, inclusive em processamento interrompido. `TOKEN_INVALIDO` cobre token expirado, revogado, consumido ou ausente. `ENVELOPE_INVALIDO` indica falha de validação criptográfica ou de formato. `FALHA_LEGADA` identifica estado terminal convertido pela migration. Os estados terminais removem o envelope e o destinatário. As mensagens do worker registram somente identificadores e contadores operacionais, sem exceções SMTP. Mantenha desativados o trace de protocolo SMTP e o log de parâmetros SQL.

## Recuperação após interrupção

1. Restabeleça o acesso ao PostgreSQL e ao relay. Valide DNS, STARTTLS, confiança no certificado, remetente e credenciais. Mantenha a chave que cifrou os envelopes pendentes.
2. Habilite o worker e reinicie a aplicação. O PostgreSQL libera o lock ao encerrar a sessão original. Depois do prazo de abandono, registros em `PROCESSANDO` voltam a ser elegíveis. Enquanto a sessão original mantiver o lock, outra instância pula o registro.
3. Verifique a queda do volume pendente e a evolução dos estados pela consulta. Valores antigos em `PROCESSANDO` podem indicar uma sessão antiga ainda aberta. Confirme que o worker original parou e que o PostgreSQL encerrou a sessão antes de intervir.
4. Se a linha estiver em falha definitiva, solicite nova emissão pelo fluxo de conta correspondente, conforme as regras daquele fluxo. As retentativas preservam a validade original do token. Antes de trocar a chave, drene os envelopes vigentes ou coordene sua expiração com as instâncias que os cifraram.

## Aceite SMTP e deduplicação

`ENVIADO` indica aceite pelo relay. Problemas posteriores de entrega podem gerar devoluções no provedor. Um worker que perde a sessão do PostgreSQL enquanto o SMTP está em andamento pode ter o envio aceito mesmo sem conseguir confirmar o estado no banco. Após o prazo de abandono outro worker pode reenviar, se o token ainda estiver válido e houver tentativas disponíveis.

Cada tentativa reutiliza o `Message-ID` `<ID-DA-OUTBOX@outbox.maragobus.invalid>`. Se o provedor oferecer deduplicação por esse cabeçalho, habilite-a no relay. SMTP padrão não garante deduplicação nem entrega exatamente uma vez. Entre a verificação do token e o aceite SMTP, a validade pode mudar. O endpoint de confirmação continua verificando validade, revogação e consumo.
