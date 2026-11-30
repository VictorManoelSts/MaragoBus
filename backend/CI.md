# CI do backend

O workflow **Backend CI** executa em pull requests para `main` e em pushes para
`main`. O job usa Temurin 21, cache Maven e o Docker do runner Ubuntu. Em
`backend`, roda `./mvnw clean verify`. O Surefire executa os testes JUnit,
Mockito e de integração `*IntegrationTest`. O Testcontainers inicia
`postgres:15-alpine` com a configuração de testes. A suíte dispensa o Docker Compose
de desenvolvimento e usa as credenciais fictícias definidas nos testes.

O resumo da execução registra a branch, a ref, o SHA testado, o comando, o
resultado e o diagnóstico. Em pull requests, o SHA corresponde ao commit
de merge de teste gerado pelo GitHub. O artifact `backend-test-reports` reúne
o resumo, os logs disponíveis e os relatórios do Surefire, inclusive em
falhas. Se houver uma falha antes dos testes, o artifact terá apenas os
diagnósticos disponíveis. Em caso de falha do Docker, consulte a etapa
**Verificar daemon Docker**. Se o Maven falhar, o resumo indica erros
reconhecidos de infraestrutura, compilação ou teste. Para casos sem
classificação, consulte o log completo.

## Proteção da main

O nome exato do check obrigatório é **Backend Maven Verify**.

1. Execute o workflow em um pull request para `main` para que o GitHub
   registre o check.
2. Em **Settings → Rules → Rulesets**, crie ou edite um ruleset de branch
   com aplicação **Active** e destino `main`.
3. Ative **Require a pull request before merging** e **Require status checks
   to pass before merging**. Adicione **Backend Maven Verify** e selecione
   **GitHub Actions** como origem, quando disponível. Revise a lista de
   bypass para que o requisito se aplique aos merges pretendidos.
4. Salve a regra e confira a seção de checks do pull request para confirmar
   que **Backend Maven Verify** está marcado como obrigatório.

[Regras de status checks do GitHub](https://docs.github.com/en/repositories/configuring-branches-and-merges-in-your-repository/managing-rulesets/available-rules-for-rulesets#require-status-checks-to-pass-before-merging)

## Validação

No Windows, com Java 21 e Docker iniciado, rode na pasta `backend`:

```powershell
.\mvnw.cmd clean verify
git diff --check
```

Na raiz do repositório, use `actionlint .github/workflows/backend-ci.yml`.
A validação no GitHub Actions fica pendente até que um pull request inclua
o workflow. Na primeira execução, confira a conclusão do check e a presença
do artifact `backend-test-reports`.
