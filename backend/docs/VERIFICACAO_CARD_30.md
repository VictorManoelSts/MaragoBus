# Verificação do Card #30

Data da revisão: 01/12/2026. Código de referência: `224ea282e2ecfac60adb17f6fa8b210614a03e56`. [Card #30](https://trello.com/c/9DIscuZ1).

## Executado nesta etapa

| Verificação | Resultado |
| --- | --- |
| Java e Node.js | Java 21.0.12 e Node.js 24.19.0. |
| Estrutura Postman | JSON de coleção e ambiente lidos com Node.js. Conferidos 56 requests em 10 pastas, 22 corpos após interpolação e 56 scripts com compilação sintática. As 25 variáveis do ambiente cobrem os placeholders, as leituras e as gravações de ambiente. Senhas e tokens exportados vazios. |
| Contrato | Métodos e caminhos da coleção conferidos contra os mapeamentos dos Controllers. Papéis, DTOs, limites de página, resultados esperados e dependências das pastas revisados no código. |
| Maven | Tentativas com `.\mvnw.cmd test` e com Maven 3.9.16 em cache. O wrapper falhou na inicialização em uma das tentativas. A execução direta da seleção de testes parou na compilação com acesso negado a JARs, inclusive após copiar o cache para uma pasta temporária. Sem novo resultado do Surefire. |
| PostgreSQL 15 e Postman HTTP | Execução pendente. O CLI do Docker estava indisponível e a instalação local de PostgreSQL encontrada era da versão 18. A validação dos JSONs foi local, sem Runner e sem chamadas à API. |

## Evidência histórica disponível

Os 62 resumos preexistentes em `target/surefire-reports`, de 01/12/2026, registram **1.161 testes, 0 falhas, 0 erros e 0 ignorados**. Os resumos locais não identificam o SHA do build. O SHA acima identifica a revisão dos contratos feita para o Card #30. Entre as suítes registradas estão `JwtSecurityTest`, `JwtPostgresIntegrationTest`, `FlywayMigrationIntegrationTest`, `ReservaIntegrationTest`, `RegrasTemporaisReservaTest` e `ListasOperacionaisMotoristaIntegrationTest`.

## Antes da apresentação

1. Em máquina com JDK 21 e Docker funcionando, rode `.\mvnw.cmd test` em `backend`. Registre o SHA, horário, totais e saída do Surefire. Para reproduzir o pipeline, consulte [CI](../CI.md).
2. Siga o [roteiro local](../README.md#demonstração-no-postman) com PostgreSQL 15 descartável. Rode as pastas 01 a 08 na ordem indicada e registre status HTTP e totais do Runner. Remova credenciais, tokens e cabeçalhos de autenticação das evidências compartilhadas.
3. Confira especialmente a troca inicial, a presença da reserva nas consultas do motorista e a permanência do cancelamento no histórico. Reserve um horário dentro da janela para demonstrar criação e alteração de ponto com sucesso.
