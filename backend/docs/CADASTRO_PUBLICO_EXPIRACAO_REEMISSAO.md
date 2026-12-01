# Cadastro público: expiração e reemissão do código (card A3)

Fonte normativa: spec v1.1, §14.1 e §14.3 (24h de verificação, 30 dias sem verificação, novo pedido sem prorrogar token).

## Regras implementadas
- **Expiração durável.** `verificarEmail` e `aprovar` gravam `EXPIRADA` em transação própria, que confirma (commit)
  antes de o erro 409 (`CONFLITO_NEGOCIO`) ser lançado. O rollback do erro não desfaz mais a marcação.
- **Liberação de CPF/e-mail.** `EXPIRADA` fica fora dos índices parciais de V1_3. `solicitarCadastro` também expira,
  por UPDATE condicional, solicitações `PENDENTE_VERIFICACAO_EMAIL` vencidas do mesmo CPF/e-mail que ninguém
  consultou. `AGUARDANDO_APROVACAO`, `APROVADA` e `REJEITADA` nunca são tocadas; usuário existente continua bloqueando.
- **Hash do token.** Vencida só pelo token de 24h: o hash é mantido (prova de posse para pedir novo código).
  Vencida pelos 30 dias: o hash é descartado e não há reemissão.

## Reemissão: `POST /api/solicitacoes-cadastro/reemitir-verificacao` (público)
Corpo: `{"token": "<código vencido>"}`. Resposta `202` com `SolicitacaoCadastroResponse` (nunca devolve token).
- Só com o código vencido; 30 dias não são prorrogados; máximo de 3 reemissões por solicitação (`V1_11`).
- Lock de linha pelo hash antigo: reemissões concorrentes resultam em exatamente uma vencedora.
- Novo token aleatório, só o SHA-256 é gravado, prazo de 24h, hash antigo substituído (token antigo passa a dar 404).
- Estado e outbox na mesma transação: falha ao enfileirar desfaz a reemissão inteira.
- 404 token desconhecido/substituído; 409 código ainda válido, limite, 30 dias vencidos, CPF/e-mail ocupados.

## Contrato com o card A1 (entrega por e-mail)
O outbox recebe `tipo_template = VERIFICACAO_EMAIL_CADASTRO` e payload `solicitacaoId=...;expiraEmHoras=24[;reemissao=N]`,
igual ao da solicitação inicial. O token bruto é retornado por `ResultadoSolicitacao.tokenVerificacaoBruto()` (solicitação
e reemissão) para o A1 cifrá-lo no outbox. Atenção: `EmailOutboxWorker` só processa `VERIFICACAO_EMAIL`, e não
`VERIFICACAO_EMAIL_CADASTRO`; alinhar o nome do template no A1 sem alterar este PR.
