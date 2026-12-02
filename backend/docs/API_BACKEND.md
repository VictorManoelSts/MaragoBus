# Contratos HTTP do backend

Referência para a apresentação do Card #30, reconstruída a partir dos Controllers, DTOs e regras de segurança do checkout `224ea282e2ecfac60adb17f6fa8b210614a03e56`. A [especificação v1.2](MaragoBus_Especificacao_Tecnica_Funcional_Backend_v1_2.md) define as regras de negócio. Os caminhos desta página correspondem à implementação.

## Autenticação e sessão

Envie JSON com `Content-Type: application/json` nas operações com corpo. Envie o access token no cabeçalho `Authorization: Bearer <accessToken>` nas rotas protegidas. A API lê o estado atual da conta e da sessão em cada requisição. O JWT HS256 dura 900 segundos e a sessão tem limite absoluto de 168 horas. [Detalhes de JWT e autorização](AUTENTICACAO_JWT.md).

| Rota | Entrada | Sucesso |
| --- | --- | --- |
| `POST /api/auth/login` | `cpf` e `senha`, sem Bearer | `200` com `accessToken`, `refreshToken`, `tokenType: "Bearer"`, `expiresIn: 900` |
| `GET /api/auth/session` | Bearer comum ou com troca pendente | `200` com `id`, `nome`, `tipoUsuario` e `alteracaoSenhaObrigatoria` |
| `POST /api/auth/alterar-senha` | Bearer com troca pendente, JSON com `senhaAtual` e `novaSenha` | `204`, limpa a pendência e revoga todas as sessões da conta |
| `POST /api/auth/refresh` | JSON com `refreshToken` | `200` com novo par de tokens. Substitua os dois valores. |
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

Com a troca pendente, o token permite consultar a sessão, trocar a senha e encerrar a sessão atual. As rotas de negócio devolvem `403`. Use uma nova senha diferente da atual, com pelo menos 8 caracteres e até 72 bytes UTF-8. Após o `204`, o token anterior recebe `401`. Faça novo login e confirme `alteracaoSenhaObrigatoria: false`. Reutilizar um refresh consumido revoga sua família de tokens e retorna `401`.

| Papel regular | Acesso principal |
| --- | --- |
| `ADMIN` | Catálogos, usuários, calendário, avisos administrativos, decisões de cadastro e disciplina |
| `ALUNO` | Próprio perfil acadêmico, reservas próprias e avisos elegíveis |
| `MOTORISTA` | Consultas operacionais, distribuição e criação de solicitações de advertência |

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

Ofertas, cursos, faculdades e pontos inativos ficam fora do catálogo. Os IDs selecionados correspondem a `cursoOfertadoId` e, conforme o formulário, `pontoEmbarquePadraoId` ou `pontoEmbarqueId`. A seção 19 da v1.2 exige autorização para consultar pontos. O cadastro público já exige o ID do ponto padrão, portanto a seleção de pontos por visitantes depende de uma definição complementar de acesso.

## Usuários e perfil acadêmico

| Rota | Papel | Entrada e sucesso |
| --- | --- | --- |
| `POST /api/usuarios` | ADMIN | `tipoUsuario` e `dadosPessoais` com `nome`, `cpf` (11 dígitos), `email`, `telefone` (10 ou 11 dígitos), `endereco`, `senha`, `foto` opcional. Para ALUNO, inclua na raiz `cursoOfertadoId`, `semestreAtual` positivo e `pontoEmbarquePadraoId`. Retorna `201` com o detalhe e `Location`. |
| `GET /api/usuarios` | ADMIN | `200` paginado, `page=0`, `size=20` por padrão (máximo 100) |
| `GET /api/usuarios/{id}` | ADMIN | `200` com dados pessoais e `perfilAluno` quando houver |
| `PUT /api/usuarios/{id}` | ADMIN | JSON na raiz com `nome`, `cpf`, `telefone`, `endereco`, `foto`, `email` e, quando informado para ALUNO, `perfilAluno` com oferta, semestre e ponto padrão. Retorna `200` com detalhe. |
| `DELETE /api/usuarios/{id}` e `PUT /api/usuarios/{id}/reativacao` | ADMIN | `204`, desativa ou reativa a conta |
| `GET /api/alunos/me/perfil` e `PUT /api/alunos/me/perfil` | ALUNO | `200` com detalhe do próprio usuário. O PUT aceita somente `telefone`, `endereco` e `pontoEmbarquePadraoId`. |

A coleção usa o cadastro direto em ensaio isolado para conseguir autenticar os três papéis sem serviço de e-mail. A v1.2 prevê definição da senha pelo titular no cadastro administrativo. A API também implementa `POST /api/usuarios/com-ativacao` sem senha e `POST /api/auth/ativacao/confirmacao` com `token` e `novaSenha`. [Fluxo de ativação e demais ações de conta](ACOES_DE_CONTA.md).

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

O comprovante de criação contém `id`, `alunoId`, `dataUtilizacao`, `dataHoraReserva`, `statusReserva`, `pontoEmbarqueId`, `pontoEmbarqueNome`, `dataHoraCancelamento` e snapshot de faculdade, curso, oferta, modalidade e semestre. Exemplo parcial fictício com `statusReserva: "CONFIRMADA"` e `dataUtilizacao: "2026-12-04"` para uma chamada feita em 04/12/2026 às 09h de Maceió.

### Janela de reserva

- O relógio do servidor usa `America/Maceio` para reservas. O transporte funciona de segunda a sexta, excluindo datas bloqueadas no calendário.
- A reserva abre às 17h do dia de transporte anterior (inclusive) e fecha às 11h da data de utilização (exclusive). O servidor tenta primeiro o dia atual e depois o próximo dia de transporte. Fora da janela retorna `409`.
- Alteração de ponto em reserva confirmada exige ponto ativo e ocorre antes das 11h da data de utilização. Cancelamento de confirmada é permitido antes das 16h dessa data.
- Repetir a criação na mesma janela para o mesmo aluno com reserva confirmada retorna a reserva existente. Para mudar de ponto, use o PATCH. Repetir o cancelamento pelo titular de uma reserva já cancelada pelo aluno retorna o estado existente.
- Para criar, o aluno precisa de perfil e vínculo acadêmico ativo e estar sem suspensão vigente para a data. O ponto informado deve estar ativo.

## Distribuição publicada para o aluno

`GET /api/alunos/distribuicao` (ALUNO) consulta a última publicação da distribuição de motoristas do dia, relativa à reserva confirmada do próprio aluno. A rota não recebe parâmetros: o aluno vem do token, a data vem do relógio do servidor (`America/Maceio`) e a faculdade vem do snapshot da reserva confirmada de hoje. Parâmetros como `alunoId`, `faculdadeId` ou `data` são ignorados. Não cria viagem, lotação ou rastreamento e não altera dados.

| Campo | Conteúdo |
| --- | --- |
| `dataUtilizacao` | Data consultada (hoje). |
| `estadoOperacional` | `SEM_PUBLICACAO`, `ATUALIZADA` ou `DESATUALIZADA`. |
| `atualizacaoPendente` | `true` quando a publicação deixou de refletir a operação (equivale a `DESATUALIZADA`). |
| `numeroVersao` | Número da última publicação. Nulo sem publicação. |
| `atribuicaoAtual` | `faculdadeNome` e `motoristaNome`. Só vem preenchida com `atualizacaoPendente: false`. |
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
| `409` | Conta de aluno inativa. |

## Respostas de erro

| HTTP | Exemplo |
| --- | --- |
| `400` | UUID ou data malformada, campo obrigatório ausente, `size=0` |
| `401` | Login inválido ou Bearer ausente, expirado ou revogado |
| `403` | Aluno tenta listar usuários, ou ADMIN com troca pendente tenta acessar o catálogo |
| `404` | Recurso inexistente. Alteração ou cancelamento de reserva de outro aluno tem o mesmo retorno. |
| `409` | Curso duplicado, criação fora da janela, alteração ou cancelamento de reserva confirmada fora do prazo |
| `503` | Emissão de ação de conta quando a chave de cifragem da outbox está indisponível |

O tratamento global usa `ErroApiResponse` com `codigo`, `mensagem`, `instante`, `correlationId` e `detalhes`. Alguns Controllers, como o de reserva e o de curso, devolvem `ProblemDetail` para erros de negócio. Exemplo reduzido de resposta local por conflito:

```json
{"type":"about:blank","title":"Conflict","status":409,"detail":"Já existe um curso com este nome."}
```

## Distribuição de transporte

Há uma distribuição compartilhada por data de transporte. Qualquer MOTORISTA ativo edita, publica e reabre. O ADMIN só consulta. O ALUNO recebe `403` em todas as rotas desta seção. Sem token, a resposta é `401`.

| Rota | Papel | Entrada | Sucesso |
| --- | --- | --- | --- |
| `GET /api/motorista/distribuicoes/{data}` | MOTORISTA | `data` no formato `AAAA-MM-DD` | `200` com `DistribuicaoTransporteResponse` |
| `GET /api/motorista/distribuicoes/{data}/historico` | MOTORISTA | `page` (padrão `0`, mínimo `0`) e `size` (padrão `10`, de `1` a `50`) | `200` com página de `HistoricoDistribuicaoResponse` (`content` e `page`) |
| `PUT /api/motorista/distribuicoes/rascunho` | MOTORISTA | `dataUtilizacao`, `versaoEsperada` (nula na criação) e `itens` com `faculdadeId` e `motoristaId` | `200` com `DistribuicaoTransporteResponse` |
| `POST /api/motorista/distribuicoes/publicacao` | MOTORISTA | `dataUtilizacao` e `versaoEsperada` | `200` com `DistribuicaoTransporteResponse` e nova publicação imutável |
| `POST /api/motorista/distribuicoes/reabertura` | MOTORISTA | `dataUtilizacao` e `versaoEsperada` | `200` com `DistribuicaoTransporteResponse` em `RASCUNHO` |
| `GET /api/admin/distribuicoes/{data}` | ADMIN | igual à consulta do MOTORISTA | `200` com `DistribuicaoTransporteResponse` |
| `GET /api/admin/distribuicoes/{data}/historico` | ADMIN | igual ao histórico do MOTORISTA | `200` com página de `HistoricoDistribuicaoResponse` |

Em `/api/admin/distribuicoes`, qualquer método diferente de `GET` recebe `403`. Edição, publicação e reabertura pelo ADMIN não existem.

Regras reaproveitadas do Service:

- Edição, publicação e reabertura só valem no dia de transporte, a partir das 11h (America/Maceio) até 23:59:59. A partir de 00:00 do dia seguinte a operação é recusada. A consulta não tem janela.
- A reabertura só vale para distribuição `PUBLICADA`. Ela volta o estado para `RASCUNHO` e preserva a última publicação, que nunca é alterada.
- `versaoEsperada` deve ser a `versao` mais recente lida pelo cliente. Se outro motorista alterou antes, a resposta é `409`. Em duas chamadas simultâneas com a mesma versão, só uma vence e a outra recebe `409`.
- Se uma reserva muda ou um motorista atribuído é desativado, a última publicação continua visível, mas `status` e `ultimaPublicacao.estadoOperacional` passam a `DESATUALIZADA`.

| Status | Quando |
| --- | --- |
| `400` | Data inválida, `versaoEsperada` ausente ou paginação fora dos limites |
| `401` | Sem token ou token inválido |
| `403` | Papel sem permissão |
| `404` | Não há distribuição para a data |
| `409` | Janela fechada, conflito de versão, reabertura de distribuição que já está em rascunho ou outra regra de negócio |

Os erros usam o envelope `ErroApiResponse` (por exemplo `codigo: "CONFLITO_NEGOCIO"`).

`DistribuicaoTransporteResponse`: `id`, `dataUtilizacao`, `status` (`RASCUNHO`, `PUBLICADA` ou `DESATUALIZADA`), `versao`, `numeroRevisao`, `ultimoEditorId`, `ultimoEditorNome`, `dataHoraUltimaEdicao`, `publicadoPorId`, `publicadoPorNome`, `dataHoraPublicacao`, `itens` (`faculdadeId`, `faculdadeNome`, `motoristaId`, `motoristaNome`) e `ultimaPublicacao` (`numeroVersao`, `autorId`, `autorNome`, `publicadaEm`, `atribuicoes`, `estadoOperacional`).

`HistoricoDistribuicaoResponse`: `id`, `numeroRevisao`, `acao` (`CRIACAO`, `EDICAO`, `PUBLICACAO`, `REABERTURA` ou `TRANSFERENCIA`), `motoristaResponsavelId`, `motoristaResponsavelNome`, `dataHora` e `resumoAlteracao`.

A consulta do ALUNO (última publicação e pendência) tem card próprio e não faz parte desta seção.

## Demais módulos

| Módulo | Rotas implementadas |
| --- | --- |
| Calendário | ADMIN usa `POST` e `GET /api/datas-sem-funcionamento`, `GET /api/datas-sem-funcionamento/{id}` e `PUT /api/datas-sem-funcionamento/{id}/reativacao`. |
| Distribuição | MOTORISTA usa `GET /api/motorista/distribuicoes/{data}`, `PUT /api/motorista/distribuicoes/rascunho` e `POST /api/motorista/distribuicoes/publicacao`. ALUNO usa `GET /api/alunos/distribuicao`, descrito em [Distribuição publicada para o aluno](#distribuição-publicada-para-o-aluno). |
| Distribuição | MOTORISTA usa `GET /api/motorista/distribuicoes/{data}`, `GET /api/motorista/distribuicoes/{data}/historico`, `PUT /api/motorista/distribuicoes/rascunho`, `POST /api/motorista/distribuicoes/publicacao` e `POST /api/motorista/distribuicoes/reabertura`. ADMIN consulta, somente leitura, em `GET /api/admin/distribuicoes/{data}` e `GET /api/admin/distribuicoes/{data}/historico`. Detalhes em [Distribuição de transporte](#distribuição-de-transporte). |
| Advertências | MOTORISTA usa `POST /api/solicitacoes-advertencia`. ADMIN usa `GET /api/solicitacoes-advertencia/pendentes` e `POST /api/solicitacoes-advertencia/{id}/aprovar` ou `/{id}/recusar`. |
| Suspensões | ADMIN usa `GET /api/suspensoes`, `GET /api/suspensoes/alunos/{alunoId}` e `POST /api/suspensoes/{id}/duracao`. |
| Avisos | ADMIN usa `POST` e `GET /api/avisos`, `PUT /api/avisos/{id}`, `GET /api/avisos/{id}/historico` e `POST /api/avisos/{id}/arquivar`. ALUNO usa `GET /api/avisos/aluno` e `POST /api/avisos/{id}/leitura`. |
| Cadastro público | O público usa `POST /api/solicitacoes-cadastro`, `POST /api/solicitacoes-cadastro/verificar-email?token=…` e `POST /api/solicitacoes-cadastro/reemitir-verificacao`. ADMIN usa `GET /api/solicitacoes-cadastro` e `POST /api/solicitacoes-cadastro/{id}/aprovar` ou `/{id}/rejeitar`. [Expiração e reemissão](CADASTRO_PUBLICO_EXPIRACAO_REEMISSAO.md). |
| Ações de conta | Consulte os métodos, papéis e corpos de ativação, recuperação e e-mail em [Ações de conta](ACOES_DE_CONTA.md). |
