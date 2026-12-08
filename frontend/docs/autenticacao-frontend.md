# Autenticação do frontend

## Login

No modo simulado, o login fica no Portal em `/login`, inclusive quando o acesso começou pelo Admin. Com autenticação real habilitada, cada aplicação oferece sua própria rota `/login`. O formulário mantém apenas os 11 dígitos do CPF e aplica a máscara na apresentação. A edição e a colagem preservam o cursor pela posição relativa aos dígitos. Backspace e Delete junto aos separadores operam sobre o dígito adjacente. A validação local diferencia campo obrigatório, quantidade incorreta e CPF inválido, rejeitando sequências repetidas e verificando os dígitos verificadores.

A senha exige conteúdo e segue para o serviço sem transformação, inclusive sem remover espaços. O formulário mantém a opção de exibir a senha, usa mensagens associadas aos campos e leva o foco ao primeiro campo inválido. No envio válido, o estado pendente evita duplicidade. Falhas de credenciais usam uma mensagem genérica, preservam os campos e levam o foco ao alerta. O sucesso limpa a senha e encaminha ao destino do perfil.

## Sessão simulada

- O adaptador mock só funciona em desenvolvimento, no host `localhost`. Os três perfis usam contas sintéticas definidas no [adaptador](../packages/shared/src/auth/mock.ts). O build de produção recusa o mock e as rotas protegidas continuam fechadas na ausência de autenticação real.
- Portal e Admin têm instâncias Pinia independentes. O cookie de sessão `maragobus_mock_session` contém apenas o identificador fictício, com `Path=/` e `SameSite=Lax`. Cookies do mesmo host são compartilhados entre portas. Use `localhost` nas duas aplicações.
- A store expõe a identidade pública (`id`, `name`, `role`) e os estados de autenticação, prontidão e envio. Deduplica restaurações e usa revisões para evitar que respostas antigas sobrescrevam um logout. CPF e senha não pertencem à sessão.
- O logout limpa a sessão local e o cookie e volta ao login. As aplicações sincronizam em foco, mudança de visibilidade e a cada segundo no mock. Identificadores desconhecidos são descartados. O conteúdo protegido é ocultado quando uma mudança de sessão revoga o acesso.

## Sessão com a API

Cada aplicação mantém o par de tokens apenas em memória. Recarregar ou fechar a
página encerra o acesso local. Portal e Admin autenticam de forma independente.

O cliente tenta renovar o JWT uma vez ao receber HTTP 401 em uma operação
autenticada. Chamadas concorrentes compartilham a renovação. Se a renovação ou
a repetição da operação receber HTTP 401, a sessão local é descartada e a
aplicação volta ao login. HTTP 403 em uma operação continua indicando falta de
permissão.

Se rede, timeout, indisponibilidade ou uma resposta inesperada impedirem a
confirmação da sessão, as credenciais e a última identidade conhecida permanecem
em memória. Enquanto a sessão estiver sem confirmação, a aplicação oculta a
área protegida e bloqueia novas operações protegidas. A ação **Tentar novamente**
consulta a sessão na API e só libera o acesso depois de confirmar a identidade,
o perfil e a exigência de troca de senha. Se a resposta da renovação se perder
após o servidor rotacionar o refresh token, a nova tentativa pode receber 401
e exigir outro login.

**Sair** remove o acesso local imediatamente, mesmo durante a recuperação.
O cliente tenta revogar a sessão no servidor e informa no login quando a
revogação não pôde ser confirmada. As requisições do cliente de sessão têm
timeout de 15 segundos por chamada.

## Proteção de rotas

Os guards compartilhados usam os metadados de acesso da rota e restauram a sessão antes da decisão. A montagem inicial aguarda o roteador concluir a navegação. O acesso anônimo às áreas protegidas leva ao login. Um perfil autenticado que acessa o login ou tenta entrar em outra área é encaminhado ao próprio destino.

| Perfil | Área permitida | Destino inicial |
| --- | --- | --- |
| Aluno (`student`) | Rotas do aluno no Portal | `/` no Portal |
| Motorista (`driver`) | Rotas do motorista no Portal | `/motorista/reservas` no Portal |
| Administrador (`admin`) | Rotas do Admin | `/` no Admin |

O catálogo `/design-system` é público em desenvolvimento. Os redirects de compatibilidade passam pelo guard do destino final.

## Navegação entre aplicações

O módulo compartilhado [navigation.ts](../packages/shared/src/auth/navigation.ts)
resolve `VITE_PORTAL_URL` e `VITE_ADMIN_URL`. Os valores aceitos são origens
HTTP(S) sem credenciais, caminho, consulta ou fragmento, com uma barra final
opcional. Uma configuração ausente ou vazia usa as portas 5173 e 5174 somente
em desenvolvimento. Consulte a [configuração de build no README](../README.md#navegação-entre-portal-e-admin).

As regras de perfil selecionam a aplicação e as rotas fixas da tabela acima ou
`/login`. Os destinos externos são gerados a partir dessas rotas e das origens
configuradas. Se a origem de destino estiver indisponível, o guard cancela a
navegação externa, o formulário informa a indisponibilidade quando o login
precisa dessa navegação e o link para a outra aplicação fica oculto. Os
redirecionamentos internos do guard continuam pelo Vue Router.

## Limites e integração futura

O cookie mock é editável pelo cliente. Os guards organizam a navegação, enquanto uma futura API precisará autenticar e autorizar cada operação, inclusive o acesso a dados de outro usuário. Não reutilize o cookie simulado nem a consulta a cada segundo na integração real.

A [auditoria histórica](etapas/06.1-auditoria-autenticacao-backend.md) registra as incompatibilidades de contratos e uma proposta de arquitetura. Sessão de servidor, endpoints, política de expiração, revogação, CSRF, CORS e topologia de produção dependem de aprovação e verificação do backend. O fluxo documental vigente está no [AGENTS.md](../AGENTS.md).
