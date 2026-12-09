# Contratos HTTP do backend

Guia de integração do frontend com o backend MaragoBus. Consulte os esquemas e a lista de operações no [Swagger/OpenAPI](../README.md#swagger-e-postman) e as decisões de negócio na [especificação v1.3](MaragoBus_Especificacao_Tecnica_Funcional_Backend_v1_3.md). Para experimentar os fluxos documentados, consulte o [guia Postman](postman/README.md).

## Autenticação e sessão

Envie JSON com `Content-Type: application/json` nas operações com corpo. Envie o access token no cabeçalho `Authorization: Bearer <accessToken>` nas rotas protegidas. A API lê o estado atual da conta e da sessão em cada requisição. O JWT HS256 dura 900 segundos e a sessão tem limite absoluto de 168 horas. [Detalhes de JWT e autorização](AUTENTICACAO_JWT.md).

| Rota | Entrada | Sucesso |
| --- | --- | --- |
| `POST /api/auth/login` | `cpf` e `senha`, sem Bearer | `200` com `accessToken`, `refreshToken`, `tokenType: "Bearer"`, `expiresIn: 900` |
| `GET /api/auth/session` | Bearer comum ou com troca pendente | `200` com `id`, `nome`, `tipoUsuario` e `alteracaoSenhaObrigatoria` |
| `POST /api/auth/alterar-senha` | Bearer com troca pendente, JSON com `senhaAtual` e `novaSenha` | `204`, limpa a pendência e revoga todas as sessões da conta |
| `POST /api/auth/refresh` | JSON com `refreshToken`. O servidor ignora o Bearer nesta operação. | `200` com novo par de tokens. Substitua os dois valores. |
| `POST /api/auth/logout` | Bearer comum ou com troca pendente | `204`, revoga a sessão atual |
| `POST /api/auth/logout-all` | Bearer regular | `204`, revoga todas as sessões da conta |

Exemplo fictício de `GET /api/auth/session` após o bootstrap:

```json
{
  "id": "10000000-0000-4000-8000-000000000003",
  "nome": "Administrador Fictício",
  "tipoUsuario": "ADMIN",
  "alteracaoSenhaObrigatoria": true
}
```

Com a troca pendente, o token permite consultar a sessão, trocar a senha e encerrar a sessão atual. As operações que exigem papel regular, inclusive `logout-all`, devolvem `403`. A rota `alterar-senha` exige a autorização de troca obrigatória e devolve `403` para uma sessão regular. Use uma nova senha diferente da atual, com pelo menos 8 caracteres e até 72 bytes UTF-8. Após o `204`, o token anterior recebe `401`. Faça novo login e confirme `alteracaoSenhaObrigatoria: false`. Serialize o refresh por sessão. Reutilizar um refresh consumido revoga sua família de tokens e retorna `401`.

| Papel regular | Acesso principal |
| --- | --- |
| `ADMIN` | Catálogos, usuários, calendário, avisos administrativos, decisões de cadastro e gestão de suspensões legadas, consulta da distribuição e do histórico |
| `ALUNO` | Catálogos ativos, próprio perfil acadêmico, reservas próprias, avisos elegíveis e distribuição publicada para sua reserva confirmada de hoje |
| `MOTORISTA` | Consultas operacionais e distribuição. O fluxo de advertências ainda existe no checkout |

## Catálogos ADMIN

| Recurso | Base | JSON para criar ou atualizar |
| --- | --- | --- |
| Faculdade | `/api/faculdades` | `{"nome":"Faculdade Fictícia"}` |
| Curso | `/api/cursos` | `{"nome":"Curso Fictício"}` |
| Oferta | `/api/cursos-ofertados` | `cursoId`, `faculdadeId` (UUIDs existentes) e `modalidadeEnsino` (`PRESENCIAL`, `HIBRIDO` ou `EAD`) |
| Ponto de embarque | `/api/pontos-embarque` | `{"nome":"Praça Fictícia","descricao":"Em frente ao marco fictício"}` |

Para cada base, use `POST` para criar (`201`, corpo e `Location`), `GET` para listar (`200` paginado), `GET /{id}` para consultar (`200`), `PUT /{id}` para atualizar (`200`) e `DELETE /{id}` para desativar (`204`). Faculdade, oferta e ponto têm `PUT /{id}/reativacao` (`204`). As respostas individuais incluem `id` e `ativo`. Ofertas incluem também os nomes do curso e da faculdade. A combinação curso, faculdade e modalidade identifica a oferta. A reativação da oferta exige curso e faculdade ativos.

Listagens aceitam `page` a partir de 0, `size` de 1 a 100 (padrão 20) e `somenteAtivos` (padrão `false`). A oferta também aceita `faculdadeId`, por exemplo `GET /api/cursos-ofertados?page=0&size=10&somenteAtivos=true&faculdadeId=10000000-0000-4000-8000-000000000010`. Resposta paginada ilustrativa de uma consulta sem correspondências:

```json
{"content":[],"page":{"size":10,"number":0,"totalElements":0,"totalPages":0}}
```

## Catálogo para cadastro e alunos

| Rota | Acesso | Filtro opcional | Campos de cada item |
| --- | --- | --- | --- |
| `GET /api/catalogo/cursos-ofertados` | Sem autenticação ou com JWT de ALUNO | `faculdadeId` (UUID) | `id` da oferta, `cursoNome`, `faculdadeId`, `faculdadeNome`, `modalidadeEnsino` |
| `GET /api/catalogo/pontos-embarque` | JWT de ALUNO | `nome` (trecho, sem distinção entre maiúsculas e minúsculas) | `id`, `nome`, `descricao` |

As duas consultas retornam `content` e `page`. Use `page` a partir de 0 e `size` de 1 a 100, com padrão 20. A ordem das ofertas é por nome do curso, nome da faculdade, modalidade e ID. A ordem dos pontos é por nome e ID.

Ofertas, cursos, faculdades e pontos inativos ficam fora do catálogo. Os IDs selecionados correspondem a `cursoOfertadoId` e, conforme o formulário, `pontoEmbarquePadraoId` ou `pontoEmbarqueId`. O cadastro público exige o ID de um ponto padrão ativo, mas a API atual não fornece uma listagem pública de pontos. Para consultar ofertas como visitante, envie a requisição sem Bearer. ADMIN e MOTORISTA autenticados recebem `403` nessa rota de catálogo.

## Usuários e perfil acadêmico

| Rota | Papel | Entrada e sucesso |
| --- | --- | --- |
| `POST /api/usuarios` | ADMIN | `tipoUsuario` e `dadosPessoais` com `nome`, `cpf` (11 dígitos), `email`, `telefone` (10 ou 11 dígitos), `endereco`, `senha`, `foto` opcional. Para ALUNO, inclua na raiz `cursoOfertadoId`, `semestreAtual` positivo e `pontoEmbarquePadraoId`. Retorna `201` com o detalhe e `Location`. |
| `GET /api/usuarios` | ADMIN | `200` paginado, `page=0`, `size=20` por padrão (máximo 100) |
| `GET /api/usuarios/{id}` | ADMIN | `200` com dados pessoais e `perfilAluno` quando houver |
| `PUT /api/usuarios/{id}` | ADMIN | JSON com `nome`, `cpf`, `telefone`, `endereco`, `foto` opcional e, para ALUNO, `perfilAluno` opcional com oferta, semestre e ponto padrão. Retorna `200` com detalhe. O campo opcional `email` gera `409` se divergir do endereço atual. Para trocar o endereço, o titular usa o fluxo de confirmação por e-mail. |
| `DELETE /api/usuarios/{id}` e `PUT /api/usuarios/{id}/reativacao` | ADMIN | `204`, desativa ou reativa a conta |
| `GET /api/alunos/me/perfil` e `PUT /api/alunos/me/perfil` | ALUNO | `200` com detalhe do próprio usuário. O PUT aceita somente `telefone`, `endereco` e `pontoEmbarquePadraoId`. |

A API oferece cadastro direto com senha e [cadastro com ativação](#ações-de-conta), em que o titular define a senha. A coleção Postman usa o cadastro direto em ensaio isolado para autenticar os três papéis sem depender da entrega de e-mail.

## Reservas e motorista

| Rota | Papel | Entrada e sucesso |
| --- | --- | --- |
| `POST /api/reservas` | ALUNO | JSON com `pontoEmbarqueId` (UUID de ponto ativo). A API deriva aluno e data. Retorna `200` com a reserva. |
| `GET /api/reservas/atual` | ALUNO | `200` com `reservaAtual` e `proximaReserva`, que podem ser nulos. A próxima contém `dataUtilizacao` e `statusReserva`. |
| `GET /api/reservas/historico` | ALUNO | `200` paginado com reservas próprias, incluindo cancelamentos. |
| `PATCH /api/reservas/{id}/ponto` | ALUNO | JSON com `pontoEmbarqueId`, retorna a reserva atualizada com `200`. |
| `POST /api/reservas/{id}/cancelamento` | ALUNO | Sem corpo. Retorna `200` com `statusReserva: "CANCELADA_PELO_ALUNO"` e data/hora de cancelamento. |
| `GET /api/motorista/reservas/resumo` | MOTORISTA | `data` (AAAA-MM-DD). Retorna `200` com `dataUtilizacao`, `totalReservas`, `quantidadeFaculdades` e `faculdades` com totais por faculdade e ponto. |
| `GET /api/motorista/reservas/passageiros` | MOTORISTA | `data` obrigatória, filtros opcionais `faculdadeId` e `pontoEmbarqueId`. Retorna `200` paginado com `reservaId`, `alunoId`, `alunoNome`, `dataUtilizacao` e identificadores e nomes de faculdade e ponto. |

Histórico e passageiros aceitam `page=0` e `size=10` por padrão, com `size` entre 1 e 50. As consultas do motorista consideram reservas `CONFIRMADA`. O filtro de faculdade usa o ID salvo na reserva. Registros legados sem faculdade entram no total do resumo em um grupo de faculdade nula.

O comprovante de criação contém `id`, `alunoId`, `dataUtilizacao`, `dataHoraReserva`, `statusReserva`, `pontoEmbarqueId`, `pontoEmbarqueNome`, `dataHoraCancelamento` e os dados acadêmicos registrados na reserva. Campos acadêmicos de reservas legadas podem ser nulos. Use o `id` da resposta para alterar o ponto ou cancelar e a `dataUtilizacao` para conferir a data no painel.

### Janela de reserva

- O relógio do servidor usa `America/Maceio` para reservas. O transporte funciona de segunda a sexta, excluindo datas bloqueadas no calendário.
- A reserva abre às 17h do dia de transporte anterior (inclusive) e fecha às 11h da data de utilização (exclusive). O servidor tenta primeiro o dia atual e depois o próximo dia de transporte. Fora da janela retorna `409`.
- Alteração de ponto em reserva confirmada exige ponto ativo e ocorre antes das 11h da data de utilização. Cancelamento de confirmada é permitido antes das 16h dessa data.
- Repetir a criação na mesma janela para o mesmo aluno com reserva confirmada retorna a reserva existente, mesmo se o corpo indicar outro ponto. Para mudar de ponto, use o PATCH. A v1.2 prevê `409` para repetição com ponto diferente. Repetir o cancelamento pelo titular de uma reserva já cancelada pelo aluno retorna o estado existente.
- Para criar, o aluno precisa de perfil e vínculo acadêmico ativo e estar sem suspensão vigente para a data. O ponto informado deve estar ativo.

## Distribuição publicada para o aluno

`GET /api/alunos/distribuicao` (ALUNO) consulta a última publicação da distribuição de motoristas do dia, relativa à reserva confirmada do próprio aluno. A rota não recebe parâmetros: o aluno vem do token, a data vem do relógio do servidor (`America/Maceio`) e a faculdade vem do snapshot da reserva confirmada de hoje. Parâmetros como `alunoId`, `faculdadeId` ou `data` são ignorados. Não cria viagem, lotação ou rastreamento e não altera dados.

| Campo | Conteúdo |
| --- | --- |
| `dataUtilizacao` | Data consultada (hoje). |
| `estadoOperacional` | `SEM_PUBLICACAO`, `ATUALIZADA` ou `DESATUALIZADA`. |
| `atualizacaoPendente` | `true` quando a publicação deixou de refletir a operação (equivale a `DESATUALIZADA`). |
| `numeroVersao` | Número da última publicação. Nulo sem publicação. |
| `atribuicaoAtual` | `faculdadeNome` e `motoristaNome` quando o estado é `ATUALIZADA`. |
| `ultimaAtribuicaoPublicada` | Mesmo formato, somente com `atualizacaoPendente: true` e se a faculdade constava da última publicação. É informação histórica e não confirma o motorista responsável hoje. |
| `mensagem` | Texto de apoio para a tela. |

Comportamento:

- Antes da primeira publicação: `SEM_PUBLICACAO`, sem atribuição. Um rascunho nunca é exibido nem sinalizado.
- Durante a reabertura para correção: a última publicação continua visível. Só passa a `DESATUALIZADA` se houver mudança operacional.
- Mudança operacional depois da publicação (nova reserva, cancelamento, alteração de ponto, mudança de faculdade ou motorista desativado) marca `atualizacaoPendente: true` para a data. Um motorista que deixou de estar elegível (inativo, bloqueado, desabilitado ou com ativação pendente) também nunca aparece em `atribuicaoAtual`.
- Faculdade da reserva ausente da publicação, ou reserva legada sem faculdade: `atualizacaoPendente: true` e sem motorista.
- Troca de motorista publicada: a nova versão substitui a anterior na consulta. As publicações antigas permanecem imutáveis no banco.
- Minimização: a resposta traz apenas nomes. Não inclui identificadores de motorista, autor ou horário da publicação, horário da última atualização, rascunho nem atribuições de outras faculdades. A indicação do motorista é informativa e não garante o transporte.

| HTTP | Situação |
| --- | --- |
| `200` | Consulta válida, inclusive sem publicação ou com atualização pendente. |
| `401` | Bearer ausente, inválido, expirado ou revogado. |
| `403` | Perfil diferente de ALUNO. |
| `404` | O aluno não tem reserva confirmada para hoje (inclui reserva cancelada). |
| `409` | A conta tornou-se inelegível entre a autenticação e a consulta. Um Bearer já recusado pelo filtro recebe `401`. |

## Respostas de erro

| HTTP | Exemplo |
| --- | --- |
| `400` | UUID ou data malformada, campo obrigatório ausente, `size=0` |
| `401` | Login inválido ou Bearer ausente, expirado ou revogado |
| `403` | Aluno tenta listar usuários, ou ADMIN com troca pendente tenta acessar o catálogo |
| `404` | Recurso inexistente. Alteração ou cancelamento de reserva de outro aluno tem o mesmo retorno. |
| `409` | Curso duplicado, criação fora da janela, alteração ou cancelamento de reserva confirmada fora do prazo |
| `415` | Tipo de mídia incompatível com a operação |
| `503` | Emissão de ação de conta ou de código de cadastro quando a chave de cifragem da outbox está indisponível |

O tratamento global usa `ErroApiResponse` com `codigo`, `mensagem`, `instante`, `correlationId` e `detalhes`. Exemplos de códigos são `VALIDACAO_INVALIDA`, `PAYLOAD_INVALIDO`, `PARAMETRO_INVALIDO`, `NAO_AUTENTICADO`, `ACESSO_NEGADO`, `RECURSO_NAO_ENCONTRADO` e `CONFLITO_NEGOCIO`. Alguns controllers, como os de reserva, curso e calendário, devolvem `ProblemDetail` para conflitos. No frontend, use o status HTTP e leia `mensagem` ou `detail` conforme o corpo disponível. Exemplo reduzido de resposta local por conflito:

```json
{"type":"about:blank","title":"Conflict","status":409,"detail":"Já existe um curso com este nome."}
```

## Distribuição de transporte

Há uma distribuição compartilhada por data de transporte. O MOTORISTA autenticado com sessão regular edita, publica e reabre. O ADMIN consulta pelas rotas administrativas. Para o ALUNO, use a [consulta da última publicação](#distribuição-publicada-para-o-aluno).

| Rota | Papel | Entrada | Sucesso |
| --- | --- | --- | --- |
| `GET /api/motorista/distribuicoes/{data}` | MOTORISTA | `data` no formato `AAAA-MM-DD` | `200` com `DistribuicaoTransporteResponse` |
| `GET /api/motorista/distribuicoes/{data}/historico` | MOTORISTA | `page` (padrão `0`, mínimo `0`) e `size` (padrão `10`, de `1` a `50`) | `200` com página de `HistoricoDistribuicaoResponse` (`content` e `page`) |
| `PUT /api/motorista/distribuicoes/rascunho` | MOTORISTA | `dataUtilizacao`, `versaoEsperada` (omitida ou nula na criação) e a lista completa de `itens` com `faculdadeId` e `motoristaId` | `200` com `DistribuicaoTransporteResponse` |
| `POST /api/motorista/distribuicoes/publicacao` | MOTORISTA | `dataUtilizacao` e `versaoEsperada` | `200` com `DistribuicaoTransporteResponse` e nova publicação imutável |
| `POST /api/motorista/distribuicoes/reabertura` | MOTORISTA | `dataUtilizacao` e `versaoEsperada` | `200` com `DistribuicaoTransporteResponse` em `RASCUNHO` |
| `GET /api/admin/distribuicoes/{data}` | ADMIN | igual à consulta do MOTORISTA | `200` com `DistribuicaoTransporteResponse` |
| `GET /api/admin/distribuicoes/{data}/historico` | ADMIN | igual ao histórico do MOTORISTA | `200` com página de `HistoricoDistribuicaoResponse` |

As consultas e os históricos ficam disponíveis fora da janela de escrita. Edição, publicação e reabertura exigem um dia de transporte no calendário e só são aceitas das 11h (inclusive) até a meia-noite (exclusive) desse dia, em `America/Maceio`.

- Salvar o rascunho substitui a lista de atribuições. Cada faculdade pode aparecer uma vez. Salvar sobre uma distribuição publicada também reabre o rascunho e registra a transição no histórico.
- Publicar exige cobertura de todas as faculdades com reservas confirmadas. Uma reserva confirmada sem faculdade no snapshot impede a publicação. Cada publicação cria uma versão imutável.
- Reabrir explicitamente muda uma distribuição publicada para `RASCUNHO`. A última publicação continua disponível em `ultimaPublicacao`. Se a operação mudar, o snapshot pode ficar `DESATUALIZADA` enquanto o objeto principal segue em `RASCUNHO`. Por isso, use `ultimaPublicacao.estadoOperacional` para indicar a validade da última publicação.
- Envie a `versao` mais recente como `versaoEsperada`. Em caso de `409` por versão, recarregue a distribuição e reapresente as alterações ao usuário antes de reenviar.

| Status | Quando |
| --- | --- |
| `400` | Data malformada, `versaoEsperada` ausente na publicação ou reabertura, ou paginação fora dos limites |
| `401` | Sem token ou token inválido |
| `403` | Papel sem permissão |
| `404` | Não há distribuição para a data |
| `409` | Janela fechada, conflito de versão (inclusive versão omitida ao atualizar um rascunho existente), reabertura de distribuição que já está em rascunho ou publicação sem cobertura |

Os erros usam o envelope `ErroApiResponse` (por exemplo `codigo: "CONFLITO_NEGOCIO"`).

Use `itens` para exibir as atribuições editáveis e `ultimaPublicacao.atribuicoes` para mostrar o snapshot publicado. `ultimaPublicacao` é nula antes da primeira publicação. O histórico registra `CRIACAO`, `EDICAO`, `PUBLICACAO`, `REABERTURA` e `TRANSFERENCIA`, com o responsável, a revisão e o resumo da alteração. As revisões e os horários mais recentes vêm primeiro.

## Calendário de funcionamento

Todas as operações exigem sessão regular de ADMIN. Use a data no formato `AAAA-MM-DD` e o UUID do registro nas rotas com `{id}`.

| Rota | Entrada | Sucesso |
| --- | --- | --- |
| `POST /api/datas-sem-funcionamento` | JSON com `data` e `motivo` obrigatório (até 500 caracteres) | `201`, com o registro e `Location`. Se a data estava reativada, o bloqueio reutiliza o ID. |
| `GET /api/datas-sem-funcionamento` | Filtro opcional `estado=ATIVA` ou `estado=REATIVADA`. Sem filtro, retorna ambos. | `200` com `content` e `page` |
| `GET /api/datas-sem-funcionamento/{id}` | UUID do registro | `200` com o detalhe, inclusive após reativação |
| `GET /api/datas-sem-funcionamento/{id}/historico` | UUID do registro e paginação | `200` com `content` e `page`, por sequência crescente de evento |
| `PUT /api/datas-sem-funcionamento/{id}/reativacao` | Corpo opcional com `motivo` (até 500 caracteres). O serviço usa um motivo padrão se o campo estiver ausente ou em branco. | `204` |

A listagem e o histórico usam `page=0` e `size=10` por padrão, com `size` de 1 a 50. O histórico registra `BLOQUEIO`, `REATIVACAO` e `REBLOQUEIO`. Cada item identifica o evento e a data, traz `estadoAnterior`, `estadoNovo`, `motivo`, `motivoAnterior`, `autorId`, `autorNome`, `instante`, `reservasCanceladas` e `suspensoesEstendidas`. O estado anterior pode ser nulo no primeiro bloqueio.

Um ID inexistente recebe `404`. UUID, filtro ou paginação inválidos recebem `400`. Bloquear uma data já ativa ou reativar uma data passada ou já reativada recebe `409`. A reativação preserva o registro e seus eventos. Reservas canceladas pelo bloqueio permanecem canceladas.

## Cadastro público

| Rota | Acesso | Entrada e sucesso |
| --- | --- | --- |
| `POST /api/solicitacoes-cadastro` | Público | JSON com `nome`, `cpf`, `telefone`, `endereco`, `email`, `senha`, `cursoOfertadoId`, `semestreAtual` (inteiro positivo) e `pontoEmbarquePadraoId`. Retorna `201` com a solicitação em `PENDENTE_VERIFICACAO_EMAIL`. |
| `POST /api/solicitacoes-cadastro/verificar-email?token=…` | Público, com o código | Envie `token` no parâmetro de consulta. Retorna `200` com a solicitação em `AGUARDANDO_APROVACAO`. |
| `POST /api/solicitacoes-cadastro/reemitir-verificacao` | Público, com o código vencido | JSON com `token`. Retorna `202` com a solicitação. O novo código segue por e-mail. |
| `GET /api/solicitacoes-cadastro` | ADMIN | `status` (padrão `AGUARDANDO_APROVACAO`), `page=0` e `size=10` por padrão, com `size` de 1 a 50. Retorna `200` com `content` e `page`. |
| `POST /api/solicitacoes-cadastro/{id}/aprovar` e `POST /api/solicitacoes-cadastro/{id}/rejeitar` | ADMIN | UUID da solicitação e JSON com `motivo` obrigatório (até 500 caracteres). Retorna `200` com o estado da decisão. |

A oferta e o ponto padrão precisam estar ativos. A conta passa a existir após a aprovação. O `SolicitacaoCadastroResponse` inclui `expiraEm` (prazo da solicitação) e omite o código e seu hash.

### Prazos e liberação de CPF e e-mail

- O código inicial vale 24 horas. Ao atingir o vencimento do código, a verificação retorna `409` e a solicitação permanece em `PENDENTE_VERIFICACAO_EMAIL`. O backend mantém o hash para comprovar a posse do código na reemissão e mantém CPF e e-mail reservados (DEC-006).
- Ao atingir 30 dias desde a criação sem verificar o e-mail, a solicitação perde a elegibilidade para verificação e reemissão. Verificar ou reemitir com o hash ainda registrado, ou tentar aprovar a pendência pelo ID, grava `EXPIRADA` e limpa o hash e o prazo do código. A transação confirma antes de a API retornar `409` (`CONFLITO_NEGOCIO`). Depois da remoção do hash, consultas pelo mesmo código retornam `404`.
- Uma nova solicitação também pode liberar a identidade. Na transação de criação, um UPDATE condicional expira pendências de verificação que já atingiram os 30 dias e tenham o mesmo CPF ou e-mail. Os índices únicos parciais da V1_3 cobrem `PENDENTE_VERIFICACAO_EMAIL` e `AGUARDANDO_APROVACAO`, liberando a identidade quando o estado passa a `EXPIRADA`. A atualização preserva solicitações já verificadas ou decididas e é revertida se a criação falhar. Uma conta existente, inclusive inativa, continua bloqueando o cadastro.
- A listagem administrativa filtra pelo estado persistido. Uma solicitação vencida pode aparecer no filtro `PENDENTE_VERIFICACAO_EMAIL` até uma operação gravar `EXPIRADA`. A DEC-007 prevê refletir a expiração efetiva na fila e no histórico mesmo antes dessa gravação.

### Reemissão, concorrência e entrega

- São permitidas até três reemissões por solicitação (V1_11). O novo código vale até o primeiro dos dois prazos: 24 horas após a reemissão ou o `expiraEm` original.
- A reemissão retorna `404` para código desconhecido ou cujo hash já foi removido ou substituído. Retorna `409` se o código ainda estiver válido, se o prazo da solicitação tiver acabado com o hash ainda registrado, se o limite tiver sido atingido ou se o CPF ou e-mail estiver vinculado a uma conta ou a outra solicitação aberta.
- A reemissão bloqueia a linha pelo hash atual. Quando duas chamadas concorrem com o mesmo código e uma confirma, a outra recebe `404`. O backend gera um código aleatório, substitui o hash armazenado pelo SHA-256 do novo código e incrementa o contador. Uma verificação bem-sucedida consome o código e limpa seu hash e seu prazo.
- A emissão inicial e a reemissão gravam a solicitação e enfileiram o código em envelope AES-GCM na mesma transação, com o template `VERIFICACAO_EMAIL_CADASTRO`. Falha ao enfileirar desfaz a operação, inclusive a troca de hash e o incremento na reemissão. Após o commit, o worker só envia se o hash corresponder ao código vigente, o destinatário corresponder ao e-mail e a solicitação ainda estiver pendente de verificação, com ambos os prazos em aberto. Consulte o [runbook da outbox](RUNBOOK_EMAIL_OUTBOX.md).

A DEC-048 prevê verificação por corpo JSON. Até essa mudança, use o parâmetro de consulta e evite registrar a URL com o código em logs ou telemetria. As decisões DEC-006, DEC-007 e DEC-048 e a regra de outbox estão no [§14 da especificação v1.3](MaragoBus_Especificacao_Tecnica_Funcional_Backend_v1_3.md#14-cadastro-público-e-comunicação).

## Ações de conta

| Operação (`POST`) | Acesso | Entrada e sucesso |
| --- | --- | --- |
| `/api/auth/recuperacao-senha` | Público | JSON com `identificador` (CPF ou e-mail). Retorna `202` sem corpo, inclusive para conta inexistente, indisponível ou quando a solicitação é limitada. |
| `/api/auth/verificacao-email` | Sessão regular | Sem corpo. Retorna `202`. |
| `/api/auth/alteracao-email` | Sessão regular | JSON com `email`. Retorna `202`. O endereço atual vale até a confirmação. |
| `/api/usuarios/com-ativacao` | ADMIN | Dados de cadastro sem senha. Retorna `201`, com detalhe e `Location`. A conta aguarda ativação antes do login. |
| `/api/usuarios/{id}/ativacao` | ADMIN | Sem corpo. Retorna `202` ao reenviar a ativação para uma conta elegível. |

As confirmações públicas em `POST /api/auth/recuperacao-senha/confirmacao`, `POST /api/auth/verificacao-email/confirmacao`, `POST /api/auth/alteracao-email/confirmacao` e `POST /api/auth/ativacao/confirmacao` recebem `token` no JSON. Inclua `novaSenha` na recuperação e na ativação. O sucesso retorna `204`. Token inválido, expirado, consumido ou de outra finalidade recebe `400`. A redefinição de senha revoga as sessões da conta. Consulte os prazos, regras de emissão e exemplos em [Ações de conta](ACOES_DE_CONTA.md).

## Demais módulos

| Módulo | Rotas implementadas |
| --- | --- |
| Avisos | ADMIN usa `POST` e `GET /api/avisos`, `PUT /api/avisos/{id}`, `GET /api/avisos/{id}/historico` e `POST /api/avisos/{id}/arquivar`. ALUNO usa `GET /api/avisos/aluno` e `POST /api/avisos/{id}/leitura`. |

As listagens de avisos usam `page=0` e `size=10` por padrão, com `size` de 1 a 50. A listagem ADMIN exclui avisos arquivados por padrão e aceita `incluirArquivados=true`. O histórico de um aviso retorna uma lista sem paginação.

A interface de avisos publica diretamente e oferece edição, histórico, arquivamento e leitura. O fluxo de rascunhos previsto na v1.2 e a prontidão para retorno do transporte ainda não têm operações HTTP.

## Suspensões e advertências no checkout

Até a implementação da v1.3, MOTORISTA registra solicitações em `POST /api/solicitacoes-advertencia`. ADMIN consulta `GET /api/solicitacoes-advertencia/pendentes` e decide com `POST /api/solicitacoes-advertencia/{id}/aprovar` ou `/{id}/recusar`. A API legada de suspensão oferece a ADMIN `GET /api/suspensoes`, `GET /api/suspensoes/alunos/{alunoId}` e `POST /api/suspensoes/{id}/duracao`. As rotas de advertência e de definição inicial de duração serão retiradas junto com o fluxo legado.

## Suspensões previstas na v1.3

**Contrato previsto.** Regras no [§8 da especificação](MaragoBus_Especificacao_Tecnica_Funcional_Backend_v1_3.md#8-suspensões-administrativas).

| Método e rota | Perfil | Entrada e sucesso |
|---|---|---|
| `POST /api/suspensoes` | ADMIN | `{"alunoId":"<uuid>","duracaoDias":3,"justificativa":"<motivo>"}`. Retorna `201`, `Location: /api/suspensoes/{id}` e detalhe administrativo. |
| `GET /api/suspensoes` | ADMIN | Lista paginada de suspensões. Filtro opcional `status`. |
| `GET /api/suspensoes/alunos/{alunoId}` | ADMIN | Histórico paginado do aluno indicado. |
| `GET /api/suspensoes/{id}` | ADMIN | Detalhe de uma suspensão. |
| `GET /api/suspensoes/{id}/eventos` | ADMIN | Eventos paginados com autoria e correlação. |
| `PATCH /api/suspensoes/{id}/duracao` | ADMIN | `{"duracaoDias":2,"justificativa":"<motivo>","versao":1}`. Retorna `200` com detalhe atualizado. |
| `POST /api/suspensoes/{id}/anulacao` | ADMIN | `{"justificativa":"<motivo>","versao":2}`. Retorna `200` com detalhe atualizado. |
| `GET /api/alunos/me/suspensoes` | ALUNO | Histórico paginado do titular, derivado da sessão. |
| `GET /api/alunos/me/suspensoes/aviso` | ALUNO | `200` com aviso vigente ou `204` quando ausente. |

As listagens seguem `page=0`, `size=10` e limite de 50 itens, com ordenação por instante decrescente e ID como desempate. Listas vazias retornam `200`. Detalhe e histórico retornam `id`, `status`, `duracaoDias`, `diasCumpridos`, `justificativaAplicacao`, `aplicadaEm`, `dataInicio`, `dataFimPrevista`, `previsaoRetorno` e `finalizadaEm`. Datas usam ISO 8601 e instantes incluem fuso ou offset. O detalhe ADMIN acrescenta `alunoId`, `administradorAplicadorId` e `versao`. A projeção do aluno inclui as revisões e a eventual anulação com motivo, instante e alteração relevante. A trilha de autoria é exclusiva da consulta administrativa. O aviso apresenta o ID da suspensão, estado, justificativa de aplicação, duração e previsão de retorno.

Erros seguem `ProblemDetail`. Retornar `400` para corpo inválido, duração fora de 1 a 5 ou justificativa ausente ou vazia, `401` para falta de autenticação, `403` para perfil proibido, `404` para suspensão ou aluno inexistente e `409` para aluno inelegível, suspensão programada ou ativa preexistente, estado terminal, total abaixo dos dias cumpridos ou versão obsoleta. Uma reserva para data abrangida retorna `409` mesmo quando a suspensão ainda estiver programada.
