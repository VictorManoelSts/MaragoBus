# MaragoBus no Postman — apresentação de 04/12/2026

## Importar e executar

1. No Postman Desktop, importe a [coleção v2.1](MaragoBus.postman_collection.json) e o [ambiente local](MaragoBus-local.postman_environment.json). Selecione o ambiente importado.
2. Ajuste `baseUrl` à instância em uso (`http://127.0.0.1:18080` no Compose de apresentação, `http://127.0.0.1:8080` na execução pelo host ou `http://127.0.0.1:18081` no ensaio). Confira `dataViagem` (padrão `2026-12-04`). Para mostrar passageiros, selecione uma data de transporte com reservas confirmadas. Uma página vazia é válida. O resumo rejeita datas sem transporte.
3. Na edição do ambiente, preencha a coluna **Value** (ou **Current value**, conforme a versão) com os valores privados. Deixe os valores compartilhados vazios e evite exportar o ambiente preenchido.

   | Conta existente | Variáveis locais |
   | --- | --- |
   | ADMIN com senha regular | `adminCpf`, `adminSenha` |
   | ALUNO A | `alunoCpf`, `alunoSenha` |
   | MOTORISTA | `motoristaCpf`, `motoristaSenha` |

4. Abra o Runner pela pasta **Apresentação — Fluxos essenciais**, confirme as 17 requisições na ordem exibida e execute uma iteração. Também é possível enviá-las uma a uma. O roteiro verifica a disponibilidade, percorre os catálogos ADMIN, consulta perfil e reservas do ALUNO A e termina com a visão do MOTORISTA. Cada papel encerra sua sessão antes de iniciar o próximo.
5. Confira os resultados em **Test Results**. Em caso de interrupção após um login, envie o logout daquele papel com a sessão ainda ativa. Ao terminar, limpe os valores privados antes de compartilhar qualquer exportação. Durante a projeção, prefira mostrar os resultados das asserções nas requisições de login e perfil, pois os corpos podem conter dados da conta e tokens.

Os logins serializam CPF e senha como JSON, validam o contrato do par de tokens e guardam `accessToken` e `refreshToken` no ambiente local. O Bearer usa o access token. O logout exige `204` sem corpo e limpa os tokens locais após `204` ou `401`. As sessões complementares possuem tokens separados por papel e podem ser encerradas nas respectivas subpastas.

As asserções do roteiro cobrem `UP`, sessão ADMIN regular, perfil ALUNO ativo, paginação, itens ativos de catálogo, painel de reserva com campos que aceitam nulo e respostas do MOTORISTA para a data escolhida. Para demonstrar `401`, `403` e `400`, use **Erros de autenticação, autorização e paginação** na pasta complementar. Faça login complementar de ALUNO para o `403` e de ADMIN para o teste de paginação. Use o logout correspondente ao terminar.

## Operações de escrita — execução manual

Esta pasta contém cenários para um ambiente de teste isolado. Mantenha `executarEscrita` vazio durante a apresentação. Para um envio manual em ambiente isolado, obtenha o Bearer na sessão complementar do papel correspondente, prepare os dados de teste e defina `executarEscrita` com o nome exato da requisição. Use **Send**. O script consome a variável antes do envio e bloqueia operações de escrita quando ela está vazia ou contém outro nome.

| Grupo | Cenários e preparação |
| --- | --- |
| Primeiro acesso ADMIN | Login com `adminSenhaInicial`, sessão com troca pendente, bloqueio do catálogo, troca obrigatória e checagem da revogação. Use uma conta de teste com troca pendente. |
| Catálogos ADMIN | Criar e atualizar faculdade, curso, oferta e ponto. A criação captura seus UUIDs. Use `cenario` para distinguir registros fictícios e confira os IDs antes de atualizar, desativar ou reativar. |
| Usuários ADMIN | Cadastrar ALUNO ou MOTORISTA com `cadastroCpf`, `cadastroSenha` e `cadastroTelefone` privados, usando dados de teste. Para atualizar, preencha `usuarioId`, o CPF e o telefone do usuário de teste. Para criar ALUNO, preencha também `cursoOfertadoId`, `pontoEmbarqueId` e `semestreAtual`. |
| Reservas ALUNO | Criar com `pontoEmbarqueId`, repetir criação, alterar para `pontoAlternativoId`, cancelar e repetir cancelamento. A criação preenche `reservaId` e `dataUtilizacao`. Confirme que o ID é de uma reserva descartável do aluno autenticado. |
| Conflitos e transições | Curso duplicado, reserva inexistente, criação fora da janela e desativação/reativação de catálogos, conforme os métodos disponíveis. |

Os horários de reserva seguem o servidor em `America/Maceio`. A janela vai das 17h do dia de transporte anterior às 11h da utilização. Alteração de ponto em reserva confirmada é permitida antes das 11h e cancelamento antes das 16h. A consulta filtrada do MOTORISTA no cenário complementar usa `dataUtilizacao`, `faculdadeId`, `pontoAlternativoId` e `reservaId` capturado, e espera que a reserva esteja confirmada. [Contratos e regras de negócio](../API_BACKEND.md).

## Cobertura e validação

### Cobertura documentada e inspeção estática

A coleção tem **77 requisições**. São 17 essenciais, 28 complementares e 32 na pasta manual, incluindo as consultas de apoio do primeiro acesso. Os métodos e caminhos representam **40 das 88 operações** da API descritas pelo OpenAPI 3.1.0, além de `GET /actuator/health`. A cobertura inclui autenticação, quatro catálogos administrativos, usuários, perfil ALUNO, ciclo de reserva e consultas do MOTORISTA. Essa contagem mede as operações representadas na coleção.

Na revisão documental, o Node.js leu os dois arquivos JSON e compilou sintaticamente os **85 blocos de script** da coleção. Essa checagem verifica a sintaxe JavaScript. O comportamento das asserções depende da execução com as respostas da API e o ambiente adequado.

### Execução HTTP registrada

O registro anterior deste guia descreve uma checagem via Node.js contra o serviço local que executou as requisições essenciais e seus scripts de teste, com verificações adicionais de autorização. O total registrado foi de **23 requisições HTTP e 40 asserções aprovadas**.

- Health retornou `200 / UP`. Os três logins e todas as leituras essenciais retornaram `200`.
- Os três logouts retornaram `204`. Os tokens revogados receberam `401` na consulta de sessão.
- Sem Bearer, a sessão retornou `401` e o catálogo público de ofertas retornou `200`. O ALUNO recebeu `403` na listagem administrativa de usuários.

O resumo do guia é a evidência disponível para esse ensaio. O registro não identifica o SHA da aplicação ou da coleção, e a revisão documental não localizou o script do ensaio nem seu relatório bruto. O Postman Runner completo, a execução integral da pasta complementar e as operações manuais de escrita ficaram fora do ensaio documentado. As chamadas de login e logout fizeram parte da execução via Node.js.

### Registro histórico do Card #30

O relatório de 01/12/2026, `backend/docs/VERIFICACAO_CARD_30.md`, está preservado no commit `6730f38d2c3cb4a740921fc2d57e1b57d83e3a00`. Ele aponta `224ea282e2ecfac60adb17f6fa8b210614a03e56` como revisão de código examinada e registra a inspeção de **56 requisições em 10 pastas**, com compilação sintática de **56 scripts**. Naquela etapa, as chamadas à API e o Runner ficaram pendentes.

```shell
git show 6730f38d2c3cb4a740921fc2d57e1b57d83e3a00:backend/docs/VERIFICACAO_CARD_30.md
```

O [guia de testes do backend](../../src/test/README.md) documenta coleções Newman próprias da suíte. Esses roteiros têm escopo separado da coleção de apresentação.

## Rotas relevantes ainda ausentes

| Área | Operações fora da coleção |
| --- | --- |
| Distribuição | `GET /api/alunos/distribuicao`, consultas por data e histórico em `/api/admin/distribuicoes` e `/api/motorista/distribuicoes`, rascunho, publicação e reabertura pelo MOTORISTA. |
| Catálogos | `GET /api/catalogo/cursos-ofertados` (acesso anônimo ou ALUNO) e `GET /api/catalogo/pontos-embarque` (ALUNO autenticado). |
| Conta e perfil | `POST /api/auth/logout-all`, ativação e reemissão, recuperação de senha, verificação e alteração de e-mail, `PUT /api/alunos/me/perfil`, desativação e reativação de usuários. |
| Cadastro público | Criação, verificação de e-mail, reemissão, listagem e decisão administrativa em `/api/solicitacoes-cadastro`. |
| Operação administrativa | Calendário de datas sem funcionamento, avisos e histórico, marcação de leitura do aluno, solicitações de advertência e suspensões. |
