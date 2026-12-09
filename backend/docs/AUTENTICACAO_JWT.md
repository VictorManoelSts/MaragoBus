# Autenticação e autorização da API

A tarefa P3 cobre autenticação JWT e autorização por perfil da Especificação Técnica v1.1, §§ 4, 13.1–13.2 e 19, SEC-001 a SEC-008.

## Configuração

Defina `JWT_SECRET_BASE64` com pelo menos 32 bytes aleatórios codificados em Base64. Injete a variável no processo por meio do gerenciador de segredos do ambiente. A aplicação falha ao iniciar quando a chave está ausente, curta ou em formato inválido. Use uma chave distinta por ambiente. Trocar a chave invalida todos os tokens assinados com a anterior.

A migração Flyway V1.6 acrescenta `usuarios.habilitado` e `usuarios.bloqueado` com os valores iniciais `true` e `false`. Registros existentes conservam o valor de `ativo`. O perfil `curso-local` configura loopback e origens locais. A política de autenticação e autorização vale em todos os perfis.

## Login

Envie `POST /api/auth/login` com `Content-Type: application/json` e os campos `cpf` e `senha`. O CPF pode conter pontos e hífen. A senha é comparada com o hash BCrypt cadastrado. O login exige uma conta ativa, habilitada e desbloqueada.

A resposta `200` preserva `accessToken`, `tokenType` com valor `Bearer` e `expiresIn` com valor `900` e acrescenta `refreshToken`. A resposta usa `Cache-Control: no-store`. Cada login cria uma sessão independente. Envie o JWT no cabeçalho `Authorization: Bearer <accessToken>`.

O JWT usa HS256. Seu `sub` identifica a conta e seu `sid` identifica a sessão. A API relê a sessão e a conta para obter o estado e o perfil atuais em cada requisição autenticada. JWTs anteriores à implantação exigem novo login porque ainda não têm `sid`. CPF desconhecido, senha incorreta e conta indisponível recebem a mesma mensagem `401`. Token ausente, inválido ou expirado recebe `401`. Um perfil autenticado sem permissão recebe `403`. A tentativa de alterar ou cancelar uma reserva de outro aluno recebe `404`, igual ao retorno de uma reserva inexistente.

## Sessão atual e troca obrigatória

`GET /api/auth/session` retorna o perfil e a indicação de troca obrigatória, inclusive no primeiro acesso do administrador provisionado. [Contrato de sessão e troca de senha](API_BACKEND.md#autenticação-e-sessão).

## Renovação e encerramento de sessões

| Operação | Entrada | Sucesso |
| --- | --- | --- |
| `POST /api/auth/refresh` | Corpo JSON com `refreshToken` | `200` com os mesmos campos do login e `Cache-Control: no-store` |
| `POST /api/auth/logout` | Cabeçalho Bearer | `204` e revogação da sessão do JWT |
| `POST /api/auth/logout-all` | Cabeçalho Bearer de sessão regular | `204` e revogação de todas as sessões da conta |

O refresh consome o token anterior e emite um sucessor na mesma transação. Substitua o token após cada renovação e serialize os pedidos de refresh por sessão. Reutilizar um token consumido revoga a sua família e retorna `401`. Um token inválido, expirado ou revogado também retorna `401`. O logout invalida o JWT antes do vencimento. Uma nova tentativa com esse JWT recebe `401`.

A migração Flyway V1.7 cria as tabelas de sessão e refresh. O PostgreSQL guarda o SHA-256 de cada refresh e os horários de emissão e consumo. A sessão registra emissão, prazo absoluto de 168 horas e, quando revogada, horário e motivo. O prazo permanece fixo na rotação e limita o acesso mesmo quando o JWT ainda está dentro dos seus 15 minutos. Desativar, desabilitar ou bloquear a conta revoga as sessões existentes na mesma transação. Reativar a conta exige novo login.

## Permissões

| Perfil | Acesso |
| --- | --- |
| ALUNO | Próprio perfil em `/api/alunos/me/perfil`, próprias reservas em `/api/reservas` e avisos destinados a alunos. |
| MOTORISTA | Listas em `/api/motorista/reservas`, consulta por data, edição do rascunho e publicação em `/api/motorista/distribuicoes`. |
| ADMIN | Usuários, catálogos, calendário, avisos administrativos, decisões de cadastro, gestão de suspensões do fluxo legado. O acesso a cancelamento de reservas e a mutações de distribuição é recusado. |

A solicitação de cadastro e a verificação de e-mail continuam acessíveis antes do login. Nas decisões administrativas, o UUID do responsável vem do principal autenticado. Os IDs de alunos, reservas e outros recursos presentes em URLs e payloads identificam o alvo da operação.

## CORS e CSRF

`CORS_ALLOWED_ORIGINS` controla as origens autorizadas. Fora dos perfis locais, a lista padrão é vazia. As credenciais são transmitidas explicitamente no cabeçalho Bearer ou no corpo JSON do login e do refresh. A cadeia de `/api/**` dispensa CSRF porque o navegador não anexa essas credenciais automaticamente. A cadeia fora da API mantém o filtro CSRF. Use HTTPS fora do loopback e mantenha cabeçalhos de autenticação e corpos dessas rotas fora da captura de logs e traces.

O roteiro de testes usa loopback e PostgreSQL descartável com contas fictícias. [Testes e Newman](../src/test/README.md)

## Suspensões previstas na v1.3

A suspensão de transporte preserva login, sessão e acesso à conta elegível. O ALUNO consulta exclusivamente seu histórico e aviso. Apenas ADMIN aplica, revisa, anula e consulta a trilha administrativa. A condição de aluno ativo é verificada na aplicação. Desativação e reativação seguem as regras de conta e mantêm a suspensão em curso. As permissões do fluxo legado disponível no checkout constam do [guia da API](API_BACKEND.md#suspensões-e-advertências-no-checkout).
