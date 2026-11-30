# Autenticação e autorização da API

A tarefa P3 cobre autenticação JWT e autorização por perfil da Especificação Técnica v1.1, §§ 4, 13.1–13.2 e 19, SEC-001 a SEC-008.

## Configuração

Defina `JWT_SECRET_BASE64` com pelo menos 32 bytes aleatórios codificados em Base64. Injete a variável no processo por meio do gerenciador de segredos do ambiente. A aplicação falha ao iniciar quando a chave está ausente, curta ou em formato inválido. Use uma chave distinta por ambiente. Trocar a chave invalida todos os tokens assinados com a anterior.

A migração Flyway V1.6 acrescenta `usuarios.habilitado` e `usuarios.bloqueado` com os valores iniciais `true` e `false`. Registros existentes conservam o valor de `ativo`. O perfil `curso-local` configura loopback e origens locais. A política de autenticação e autorização vale em todos os perfis.

## Login

Envie `POST /api/auth/login` com `Content-Type: application/json` e os campos `cpf` e `senha`. O CPF pode conter pontos e hífen. A senha é comparada com o hash BCrypt cadastrado. O login exige uma conta ativa, habilitada e desbloqueada.

A resposta `200` contém `accessToken`, `tokenType` com valor `Bearer` e `expiresIn` com valor `900`. Envie o token no cabeçalho `Authorization: Bearer <accessToken>` nas solicitações seguintes.

O JWT usa HS256 e seu `sub` é o UUID do usuário. A API relê a conta para obter seu perfil e estado atuais a cada requisição autenticada. CPF desconhecido, senha incorreta e conta indisponível recebem a mesma mensagem `401`. Token ausente, inválido ou expirado recebe `401`. Um perfil autenticado sem permissão recebe `403`. A tentativa de alterar ou cancelar uma reserva de outro aluno recebe `404`, igual ao retorno de uma reserva inexistente.

## Permissões

| Perfil | Acesso |
| --- | --- |
| ALUNO | Próprio perfil em `/api/alunos/me/perfil`, próprias reservas em `/api/reservas` e avisos destinados a alunos. |
| MOTORISTA | Listas em `/api/motorista/reservas`, consulta por data, edição do rascunho e publicação em `/api/motorista/distribuicoes`, envio de solicitações de advertência. |
| ADMIN | Usuários, catálogos, calendário, avisos administrativos, decisões de cadastro, análise de solicitações de advertência e suspensões. O acesso a cancelamento de reservas e a mutações de distribuição é recusado. |

A solicitação de cadastro e a verificação de e-mail continuam acessíveis antes do login. Nas decisões administrativas, o UUID do responsável vem do principal autenticado. Os IDs de alunos, reservas e outros recursos presentes em URLs e payloads identificam o alvo da operação.

## CORS e CSRF

`CORS_ALLOWED_ORIGINS` controla as origens autorizadas. Fora dos perfis locais, a lista padrão é vazia. As requisições da API são stateless e a autenticação usa apenas o cabeçalho Bearer. A cadeia de `/api/**` dispensa CSRF porque cookies e sessões não autenticam essas rotas. A cadeia fora da API mantém o filtro CSRF.

O token de acesso dura 15 minutos. A tarefa não inclui refresh, logout ou recuperação de senha. O roteiro de testes usa apenas loopback e PostgreSQL descartável. [Testes e Newman](../src/test/README.md)
