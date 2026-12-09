# MaragoBus — Especificação Técnica e Funcional do Back-end

> **Versão histórica.** A [v1.3 vigente](MaragoBus_Especificacao_Tecnica_Funcional_Backend_v1_3.md) substitui esta edição como referência normativa.

**Versão:** 1.2 — regras aprovadas e estado de conformidade do backend  
**Base documental:** [v1.1 consolidada em 22/11/2026](arquivo/MaragoBus_Especificacao_Tecnica_Funcional_Backend_v1_1.md)\
**Registro normativo:** DEC-001 a DEC-049  
**Revisão auditada:** `24222817d1cd7ce6ca15a9812b47c57e890b5ea8`\
**Público:** desenvolvedores de back-end e front-end, equipe de testes, responsáveis administrativos e mantenedores.  
**Referência temporal:** `America/Maceio`.

> **Natureza e interpretação.** As regras aprovadas descrevem o comportamento esperado. A matriz do §24.5 registra a implementação observada na revisão auditada e distingue divergências, pendências e evidências insuficientes. Os códigos `RES`, `SUS`, `USR`, `SEC`, `MOD`, `ENT`, `NEW`, `DB`, `INV`, `EDGE` e `GAP` identificam decisões aprovadas. Quando o texto apresenta nomes de endpoints, códigos de erro, valores de enum ou campos auxiliares que não foram expressamente fixados, esses itens são **contratos técnicos de referência a validar na integração**, sem modificar a regra aprovada. Não introduzir entidades de viagem, lotação, ônibus físico, roteirização ou controle de embarque.

## Sumário

1. Introdução e objetivos
2. Arquitetura e tecnologias
3. Glossário e convenções
4. Perfis e permissões
5. Usuários e perfis acadêmicos
6. Catálogo acadêmico
7. Reservas de transporte
8. Advertências e suspensões
9. Calendário de funcionamento
10. Distribuição de motoristas
11. Prontidão para retorno
12. Avisos administrativos
13. Autenticação e segurança
14. Cadastro público e comunicação
15. Modelo de dados completo
16. Dicionário físico do PostgreSQL
17. Estados e invariantes
18. Transações e concorrência
19. Contratos REST
20. Auditoria, privacidade e retenção
21. Tratamento de erros e recuperação
22. Migrações e implantação
23. Estratégia de testes
24. Rastreabilidade e plano de implementação

---

## 1. Introdução e objetivos

### 1.1 Problema e finalidade
O MaragoBus centraliza as solicitações diárias de transporte universitário de Maragogi. Alunos realizam reservas, escolhem pontos de embarque, consultam comprovantes, histórico e avisos; motoristas consultam a demanda, solicitam advertências, organizam distribuição manual de faculdades e acompanham a prontidão para o retorno; administradores gerenciam cadastros, calendário, avisos, advertências e suspensões.

**Reserva não é passagem vendida, garantia de assento, alocação física de ônibus ou registro de viagem executada.** A quantidade de veículos e as rotas são definidas fora do sistema conforme a demanda. Não existe a entidade `Viagem`; nenhum módulo exige GPS, monitoramento real de partida, lotação, pagamento ou check-in.

### 1.2 Objetivos verificáveis
- Manter uma única reserva **confirmada** por aluno e data de transporte, com histórico íntegro de cancelamento e recriação.
- Aplicar janelas temporais exclusivamente no servidor com relógio testável.
- Preservar identidade, segurança e separação de competências por perfil.
- Garantir consistência sob concorrência, falhas de rede, repetição de chamadas e eventos automáticos.
- Oferecer distribuição operacional informativa, versionada e auditável, sem alterar os conceitos de reserva.
- Permitir operação real com backups restauráveis, migração controlada e procedimentos de recuperação.
- Exigir testes automatizados correspondentes a **cada funcionalidade criada ou alterada**; nenhuma entrega é concluída sem testes aprovados e evidência de execução.

### 1.3 Fora do escopo
Entidade viagem, mapa/GPS, rastreamento, aquisição de passagens, assentos, lotação, otimização de rota, atribuição de ônibus físico, ponto eletrônico, confirmação de embarque/desembarque, aplicação automática de punição sem análise administrativa.

### 1.4 Critério de precedência
As decisões DEC-001 a DEC-049 prevalecem sobre trechos conflitantes da v1.1. Os demais requisitos da v1.1 permanecem válidos. A matriz do §24 registra a conformidade observada no código, nas migrations e nos testes da revisão auditada. Um rótulo de enum/endpoint nesta versão não poderá contrariar regra aprovada. Se código atual diferir, registrar divergência em auditoria antes da migração, sem descartar histórico existente.

## 2. Arquitetura e tecnologias

### 2.1 Plataforma
Java 21; Spring Boot 4.1.1; Spring MVC/REST; Spring Security; Spring Data JPA/Hibernate; PostgreSQL via Docker; Flyway SQL; Bean Validation; BCrypt; JWT; Lombok; testes JUnit 5, Mockito e Testcontainers/PostgreSQL real. Front-end web Vue/Vite e clientes móveis consomem API independente de UI. As versões devem ser conferidas no `pom.xml` e demais arquivos reais.

### 2.2 Camadas e responsabilidades
`Controller` autentica contexto e valida entrada HTTP; `Service` aplica regras, transações e autorização por recurso; `Repository` realiza consultas persistentes; DTOs transportam apenas campos permitidos; mapeadores separam entidades de representação; tratamento centralizado de exceções normaliza respostas. Não retornar entidades JPA diretamente. Preferir associações `LAZY`; não aplicar regras críticas apenas em componentes Vue, eventos de tela ou jobs independentes do banco.

### 2.3 Organização conceitual
Módulos: identidade/autenticação; cadastro/academia; reservas/calendário; disciplina/suspensões; distribuição; retorno; avisos; notificações por e-mail; auditoria/infraestrutura. Inicialmente pode ser monólito modular, sem exigência de microsserviços ou broker. Uma fila transacional de e-mail no próprio PostgreSQL com worker do Spring é suficiente se implementar recuperação e idempotência.

### 2.4 Princípios transversais
- `UUID` como PK gerada pela aplicação; FKs de mesmo tipo.
- Usar `Instant` para instantes e `timestamptz` como referência para sua persistência. Usar `LocalDate` para data de transporte e `LocalTime` e `ZoneId.of("America/Maceio")` para janelas. Inventariar e migrar gradualmente os campos legados conforme DEC-011 e DEC-040 (§22).
- `Clock` injetável em todos os componentes temporais. Proibido depender do fuso default do container.
- `@Version` nos agregados com edição concorrente; locks/constraints para invariantes interagregados.
- Flyway versionado, Hibernate `ddl-auto=validate`; sem `ddl-auto=update` em produção.
- Segredos apenas em configuração segura, nunca em Git ou logs.

## 3. Glossário e convenções

| Termo | Definição |
|---|---|
| Dia de transporte | Data com operação prevista, não excluída pelo calendário; normalmente segunda–sexta. |
| Reserva confirmada | Manifestação válida do aluno para um dia; não implica ônibus/assento garantido. |
| Ponto padrão | Referência do `PerfilAluno` usada como sugestão para uma nova reserva. |
| Ponto escolhido | Referência persistida na `Reserva`, independente do ponto padrão. |
| Snapshot acadêmico | Cópia imutável dos dados acadêmicos relevantes no instante da criação da reserva. |
| Solicitação de advertência | Relato do motorista sujeito à análise do administrador. |
| Advertência | Decisão aprovada e vinculada a uma solicitação; pode integrar um conjunto de três. |
| Suspensão | Impedimento de novas reservas em dias efetivos de transporte, após decisão administrativa. |
| Distribuição | Organização manual de faculdades por motorista em uma data; não é entidade Viagem. |
| Publicação | Versão imutável da distribuição disponibilizada para consulta. |
| Prontidão | Indicação de que o aluno está livre e pronto para retornar; não é segunda reserva. |
| Aviso | Comunicação administrativa, independente de notificações transacionais de reserva. |
| Auditoria | Registro de quem/o quê/quando/causa em operação relevante, sem segredos. |

**Limites temporais:** abertura de reserva às 17:00 **inclusive**; fechamento às 11:00 **exclusive**; cancelamento até 16:00 **exclusive**; prontidão em `[18:30,22:00)`; comprovante atual até 00:00 do dia seguinte, com troca automática de referência. As datas de abertura respeitam o dia de transporte anterior **efetivo**; segunda-feira costuma abrir sexta às 17h, salvo alterações do calendário. Nenhuma data arbitrária é aceita do cliente como critério para reservar se não corresponder à janela determinada pelo servidor.

**Nomes técnicos:** usar `snake_case` português em SQL, `_id` para FKs, enum textual (`VARCHAR`) com códigos estáveis, timestamps com fuso (`timestamptz`), erros HTTP padronizados, nomenclatura consistente em DTOs e domínio. O valor do enum deve ter migration compatível antes de ser renomeado.

## 4. Perfis e permissões

| Operação | ALUNO | MOTORISTA | ADMIN |
|---|:---:|:---:|:---:|
| Consultar/editar dados próprios permitidos | Sim | Conta própria conforme política | Conta própria conforme política |
| Solicitar/cancelar própria reserva | Sim | Não | Não |
| Alterar ponto de reserva ou prontidão própria | Sim | Não | Não |
| Consultar comprovante/histórico próprios | Sim | Não | Não |
| Consultar listas operacionais | Apenas próprios | Sim | Consulta administrativa conforme finalidade |
| Solicitar advertência | Não | Sim | Não, salvo regra administrativa específica futura |
| Aprovar/rejeitar advertência e definir suspensão | Não | Não | Sim |
| Criar/editar/publicar distribuição | Não | Sim, se habilitado | Não; consulta |
| Gerenciar contas, catálogos, datas e avisos | Não | Não | Sim |
| Cancelar reserva do aluno | Somente a própria | Não | **Não** |

**USR/SEC/GAP:** autorizar duas vezes onde apropriado: regra declarativa no Spring Security **e** checagem de titularidade/estado no Service. UUID presente na URL não concede acesso. Usuário inativo, credenciais revogadas e perfis removidos não podem preservar acesso por claims obsoletas do JWT. Não criar autorização administrativa tácita por ser o criador do registro. O administrador não pode desativar a própria conta e não pode desativar o último administrador habilitado; esta última condição requer proteção transacional contra ações simultâneas.

## 5. Usuários e perfis acadêmicos

### 5.1 Identidade e validações (`USR-001..008`, `ENT-001..008`)
`Usuario` armazena nome, CPF obrigatório único (11 dígitos normalizados), e-mail normalizado único, telefone, campo único de endereço em texto livre (DEC-010), hash de senha quando definida, perfil ALUNO/MOTORISTA/ADMIN, estados de ativação/atividade/bloqueio, timestamps e versão. Unicidade de CPF/e-mail vale inclusive para contas inativas. Usuários podem informar o mesmo endereço. Nome, CPF, e-mail, telefone, endereço, curso ofertado, semestre e ponto padrão são os dados obrigatórios do cadastro do aluno; WhatsApp opcional. CPF deve passar validação de dígitos verificadores e unicidade. Validar e-mail e telefone com formatos definidos e mensagens seguras.

Senha: mínimo de 8 caracteres Unicode, máximo de 72 bytes em UTF-8 compatíveis com BCrypt, não nula/vazia/apenas espaços; não reutilizar a senha atual conforme regra consolidada. Contabilizar bytes, não apenas número de caracteres. Nunca armazenar ou retornar senha em texto.

### 5.2 Perfil acadêmico
Somente `Usuario` ALUNO tem `PerfilAluno`, em relação 1:1 com FK única obrigatória `perfil_aluno.usuario_id`. `PerfilAluno` referencia `CursoOfertado`, semestre e `PontoEmbarque` padrão. O aluno pode editar telefone, endereço e ponto padrão. Nome, CPF e vínculo acadêmico dependem de ação administrativa. O próprio usuário autenticado pode iniciar a alteração do e-mail com verificação do novo endereço (DEC-002, §14.2). Alteração de faculdade/curso atinge **somente perfil atual**, preservando snapshots de reservas antigas e futuras já confirmadas (`GAP-009`). Alteração do ponto padrão não muda reservas existentes (`GAP-010`).

### 5.3 Ativação, desativação e recuperação
Desativar aluno interrompe acesso imediatamente, impede novas reservas e cancela **reservas futuras**, preservando a do dia da desativação; registrar motivos e eventos. Reativar não recupera reservas canceladas nem sessões antigas. Desativação, bloqueio de autenticação e suspensão do transporte são condições independentes (`GAP-015`, DEC-046). Desativação invalida sessões existentes. Bloqueio de autenticação impede o login, o uso de sessões existentes e novas operações que exigem autenticação. O bloqueio, por si só, não cancela reservas confirmadas. Desbloquear a conta não restaura sessões revogadas. Suspensão permite acesso à conta e consulta da situação e da data de retorno, quando determinada, mas impede reservas nos dias abrangidos e cancela as futuras atingidas pelas regras disciplinares. Não excluir fisicamente usuários com referências. Operações administrativas precisam de autoria e versões para rejeitar sobrescritas concorrentes (`GAP-016`).

### 5.4 Inicialização do primeiro administrador
Bootstrap controlado com configuração externa protegida, sem senha fixa no código e sem credenciais versionadas. Executar somente se não existir administrador inicial válido, com proteção de concorrência/idempotência, auditoria e obrigação de alterar credenciais conforme a política de segurança. Nunca disponibilizar endpoint público irrestrito para criar ADMIN.

## 6. Catálogo acadêmico

### 6.1 `Curso`, `Faculdade`, `CursoOfertado`
`Curso` e `Faculdade`: UUID, nome normalizado e estado ativo; normalização e unicidade definidas por critério estável de comparação, com atenção a acentos e espaços. `CursoOfertado`: UUID, `curso_id`, `faculdade_id`, modalidade de ensino, ativo; `UNIQUE(curso_id,faculdade_id,modalidade_ensino)`; o perfil acadêmico usa esta referência canônica (`GAP-005`). Exigir vínculo válido e ativo para **novas reservas**. Não reescrever snapshots de reservas confirmadas quando a oferta se desativa (`GAP-012`).

### 6.2 `PontoEmbarque`
CRUD administrativo, desativação lógica; ponto padrão e ponto da reserva não são a mesma coluna. Ponto desativado impede novas seleções. Reservas futuras já confirmadas com ponto posteriormente desativado ficam pendentes de regularização **até 11h**, com alerta na interface; não corrigidas, são canceladas automaticamente ao fechamento, motivo `PONTO_EMBARQUE_INATIVO` e evento único (`GAP-025`). Se houver alteração explícita válida antes das 11h, mantém-se a reserva. Não permitir mover automaticamente para outro ponto sem escolha do aluno.

### 6.3 Integridade
Impedir exclusão física de registros referenciados; FKs preservadas; não cascatar deleção para históricos (`GAP-003`). Uma FK por si só não valida se o usuário é ALUNO nem se a oferta está ativa: complementar com regra de serviço e, onde adequado, constraints/transações.

## 7. Reservas de transporte

### 7.1 Janela, alvo e abertura (`RES-001..008`)
O sistema determina a data reservável a partir do calendário e do instante atual no fuso de negócio. Abre às **17h do dia de transporte efetivo anterior**, fecha às **11h do próprio dia**. Datas sem operação não podem receber nova reserva. Exemplo habitual: reserva para segunda abre sexta às 17h; feriados/recessos mudam o dia anterior efetivo. O servidor não aceitará data escolhida livremente pelo cliente.

Se uma alteração no calendário mudar o dia de transporte efetivo anterior, recalcular a abertura. Para data de destino ainda operável, permitir novas reservas imediatamente se a nova abertura já tiver sido atingida e o fechamento ainda não tiver ocorrido, desde que os demais requisitos sejam atendidos. Se a nova abertura estiver no futuro, aguardar até esse horário. A partir do fechamento, inclusive no instante exato, não permitir novas reservas. Os efeitos sobre reservas confirmadas e os critérios de concorrência seguem o §9.

### 7.2 Criação
Requisitos: usuário ALUNO autenticado, ativo, habilitado, sem suspensão aplicável, com perfil/oferta válidos e ponto escolhido ativo, data de operação válida e janela aberta. Se já existir reserva confirmada para aluno/data, devolver a existente sem novo evento quando a solicitação usar o mesmo ponto. Se usar ponto diferente, responder HTTP `409` e orientar o aluno a usar a operação específica de alteração de ponto. A criação repetida não altera o ponto (DEC-005). A constraint física parcial `UNIQUE(aluno_id,data_transporte) WHERE status='CONFIRMADA'` é obrigatória. Depois de cancelar, o aluno poderá refazer reserva **nova** na janela, preservando o registro anterior cancelado. Snapshot de curso, faculdade, modalidade, semestre e referências necessárias é imutável.

**Estado da implementação.** Em `POST /api/reservas`, quando já existe uma reserva confirmada para aluno e data, o backend devolve essa reserva com HTTP `200`, mesmo se a repetição informar outro ponto. O ponto permanece o da reserva existente. O `409` previsto na DEC-005 está pendente (ver §24.5).

### 7.3 Alteração de ponto
Aluno titular pode alterar ponto da reserva **confirmada** e atual na janela permitida até o fechamento às 11h (exclusive); o ponto novo deve estar ativo. O padrão do perfil é sugestão, nunca substitui escolha histórica. Gerar `evento_reserva` com ponto anterior/novo e autor. Para caso de ponto desativado, a substituição válida remove a pendência de regularização. Alterações concorrentes devem ser controladas.

### 7.4 Cancelamento
Somente aluno titular até **16h00 exclusive** da data de transporte, inclusive após fechamento de novas reservas. Cancelamento é idempotente: segunda requisição não cria novo evento. Administração e motoristas não cancelam diretamente; cancelamentos automáticos por calendário, desativação da conta, suspensão de transporte ou ponto inativo têm causa específica e autoria SISTEMA. Cancelada a reserva, ela sai das listas e totais de retorno, bloqueia prontidão, mas mantém seus eventos (`GAP-029`).

### 7.5 Comprovante e interface
O comprovante fica disponível às **00h** da data a que se refere. Após 17h, o comprovante do dia atual permanece acessível até 00h e a confirmação do próximo dia efetivo de transporte pode ser exibida em paralelo. Na virada, a referência principal se atualiza. Para cada data, o painel mostra **reserva confirmada** se houver uma confirmada vigente, inclusive quando houver cancelamento anterior. Mostra **reserva cancelada** se houver cancelamento e nenhuma confirmada vigente. Mostra **sem reserva** se nunca houve reserva para a data (DEC-043). Se novos estados de reserva forem definidos no futuro, o painel precisará tratá-los explicitamente, sem interpretá-los automaticamente como ausência de reserva. O histórico fica em página separada e preserva as reservas anteriores e seus eventos de criação, troca de ponto, cancelamento e ações administrativas relacionadas, quando aplicáveis. O aluno só consulta o próprio histórico (DEC-044). Não produzir avisos administrativos automáticos para confirmação, cancelamento pessoal ou comprovante.

**Estado da implementação.** O painel representa reservas canceladas como ausência nas posições exibidas. O histórico paginado está disponível, mas a consulta dos eventos de cada reserva pelo aluno ainda carece de endpoint HTTP (DEC-043 e DEC-044, §24.5).

### 7.6 Invariantes e concorrência
Operações no fechamento de 11h são serializadas quanto aos dados afetados; prevalece estado confirmado em transação (`GAP-031`). Verificar bloqueios, ponto e calendário **dentro** do limite transacional adequado, não apenas antes de iniciar. Fechamento automático idempotente, sem eventos duplicados. Reserva cancelada após distribuição publicada marca pendência de revalidação, preservando publicação anterior (`GAP-026`); nova reserva também pode gerar pendência (`GAP-027`).

### 7.7 Aceites essenciais
Tentar reservar às 16:59 do dia anterior efetivo falha; às 17:00 passa; tentar às 11:00 da data de transporte falha. Cancelar às 15:59:59 passa, às 16:00 falha. Ponto inativo sem correção às 11h cancela uma vez; com correção anterior não cancela. Repetição para o mesmo ponto retorna a existente sem novo evento, e para ponto diferente retorna `409`. Recriação após cancelamento gera outro UUID. Testar as três situações do painel e a titularidade da consulta de eventos (DEC-005, DEC-043 e DEC-044). Testar concorrência banco real.

## 8. Advertências e suspensões

### 8.1 Solicitação e decisão
MOTORISTA habilitado registra aluno, data do fato, descrição e autoria. O sistema sinaliza ao ADMIN possíveis duplicidades considerando aluno, data do fato e semelhança da descrição. A sinalização auxilia a análise e não rejeita automaticamente solicitações distintas. ADMIN visualiza, aprova ou recusa. A recusa exige justificativa (DEC-045). Primeira decisão concorrente válida prevalece; segunda recebe conflito de estado (`EDGE-005`). Desativação posterior do motorista solicitante não invalida relato anterior válido; impede apenas novas ações. Não conceder poder de aprovação ao motorista.

**Estado da implementação.** A sinalização de possíveis advertências duplicadas ao ADMIN ainda está pendente (DEC-045, §24.5).

### 8.2 Contagem e aplicação (`SUS-001..008`)
Três advertências **aprovadas e ainda não consumidas** formam condição para uma suspensão **pendente de duração administrativa**, não aplicação automática definitiva. ADMIN escolhe 1, 3 ou 5 **dias de transporte efetivo**; registrar autor, justificativa, advertências consumidas, datas prevista/aplicada e histórico. Uma advertência não pode ser simultaneamente consumida por duas suspensões vigentes (`GAP-001`). Suspensão começa no próximo dia efetivo de transporte após sua aplicação, **preservando reserva do dia em que foi definida**, mesmo quando definida antes das 11h. Cancelar automaticamente reservas futuras atingidas, registrando motivo e eventos. Não contar sábados, domingos e datas sem transporte. As suspensões aplicadas entram automaticamente na fila do aluno, ordenadas pelo instante de aplicação, com UUID para desempate. A primeira suspensão recém-aplicada começa no próximo dia efetivo, independentemente do horário. Se houver suspensão anterior na fila, a seguinte começa no primeiro dia efetivo disponível após a anterior, sem sobreposição. Serializar cálculo e alteração por aluno e considerar as decisões já confirmadas. Advertências seguintes formam novos conjuntos de três (DEC-008, DEC-015 e DEC-022 a DEC-024).

**Estado da implementação.** O ADMIN pode definir a duração. Se o período calculado se sobrepõe a outro, a API retorna conflito e mantém a suspensão pendente. O agendamento automático em fila, incluindo a ordenação e o desempate por UUID, ainda está pendente (DEC-008, DEC-015 e DEC-022 a DEC-024, §24.5).

### 8.3 Revisão e cancelamento
ADMIN pode revisar/anular com justificativa, auditoria e recomputação dos efeitos permitidos. **Não restaurar automaticamente reservas já canceladas** por suspensão anulada (`EDGE-003`). A anulação de suspensão em andamento produz efeitos no próximo dia efetivo e preserva os dias cumpridos e o dia atual. Na anulação de suspensão futura, registrar autor, data, motivo e estado anterior e cancelar os efeitos futuros. Recalcular automaticamente a fila e antecipar as suspensões seguintes para os dias efetivos disponíveis, preservando o dia atual e sua reserva. Advertências mantêm estado, vínculo e histórico. Reutilização exige decisão administrativa específica e auditada (`EDGE-004`). Bloqueios e reativações de calendário recalculam somente períodos futuros. Preservar o histórico, os dias já cumpridos e o total aplicável de dias efetivos (`SUS-008`, DEC-009, DEC-016 a DEC-018 e DEC-025 a DEC-027).

**Estado da implementação.** A API ainda carece de operações de revisão e anulação de suspensões futuras ou em andamento. A antecipação da fila e a decisão auditada sobre reutilização de advertências após anulação também estão pendentes. Os efeitos de bloqueio e reativação do calendário estão descritos no §9 (ver §24.5).

### 8.4 Visibilidade
Aluno consulta situação, duração, data prevista de retorno quando determinada, indicação sem previsão se indeterminada e histórico apropriado. Aviso de suspensão cessa automaticamente ao fim. Não usar um único booleano para suspensão, desativação e estado de ativação.

**Estado da implementação.** As consultas de suspensão são restritas a ADMIN. A consulta da situação e da previsão de retorno pelo aluno ainda está pendente (DEC-046, §24.5).

### 8.5 Invariantes e testes
A aplicação de três advertências, suspensão, eventos e cancelamentos futuros é uma unidade transacional coerente; concorrência deve bloquear consumo duplo. Testar três advertências, pendência, escolha de 1/3/5, início dia seguinte, sexta/feriado, reservas do próprio dia, fila de suspensões, anulação sem restauração, revisão de advertências, calendário alterado e duas decisões simultâneas.

## 9. Calendário de funcionamento

ADMIN gerencia `DataSemTransporte`: data única, motivo (feriado, recesso, manutenção ou outro), estado ativo, autoria, timestamps e histórico. A ativação de um dia sem transporte impede novas reservas, cancela as existentes para aquela data com motivo identificável e recalcula janelas e suspensões impactadas, tudo de forma consistente/auditada. Reativação preserva o histórico do calendário e não restaura reservas canceladas. Permite novas somente se a janela real estiver aberta (`GAP-013`). Bloqueios e reativações recalculam somente períodos futuros de suspensões, preservando os períodos passados. Dias sem transporte não contam para o cumprimento (DEC-018).

A abertura considera o dia de transporte **efetivo** anterior. Quando o calendário alterar o dia efetivo anterior, o servidor recalcula a abertura segundo o §7.1, inclusive se a janela já estiver aberta no momento da alteração. O horário de fechamento da data de destino permanece às 11h. A mudança de janela, por si só, preserva as reservas confirmadas para datas que continuam válidas. Reservas para datas efetivamente bloqueadas seguem a regra de cancelamento deste capítulo, com motivo e evento. Alterações concorrentes com reservas/fechamento exigem locks ordenados, verificação após lock e transações adequadas (`INV-004`, `GAP-031`). Para grandes conjuntos, fases recuperáveis só são aceitáveis se invariantes não ficarem parcialmente visíveis.

**Critérios de aceite:** segunda disponível abre sexta às 17h se sexta opera. Se sexta for bloqueada, a abertura usa o dia efetivo anterior. Quando uma alteração durante a janela muda somente o dia efetivo anterior, preservar a reserva confirmada na data que continua operável e avaliar novas solicitações pela janela recalculada. Com relógio controlado, verificar três situações para destino ainda operável: nova abertura já atingida e antes das 11h permite criar imediatamente; nova abertura futura impede criar até as 17h do novo dia efetivo anterior, quando passa a permitir se os demais requisitos forem atendidos; às 11h da data de destino ou depois, a alteração não reabre a janela. Cobrir alteração durante janela aberta que mantém a janela disponível e reativação do dia efetivo anterior que desloca a abertura para o futuro. Em ambos os casos, manter as confirmadas para destino ainda operável. Repetir a criação para o mesmo ponto e repetir o processamento do cancelamento nos cenários aplicáveis, verificando que não há eventos duplicados. Se o bloqueio da data confirmar primeiro, a tentativa concorrente não cria reserva para essa data. Se a reserva confirmar primeiro, o bloqueio cancela a confirmada com motivo e evento, sem deixar reserva confirmada para a data bloqueada. Na reativação concorrente com uma tentativa de reserva, decidir com o calendário confirmado após a obtenção do lock e aceitar criação apenas se a janela então aplicável estiver aberta. Reativação não recupera registros cancelados. O cálculo de cinco dias de suspensão ignora data recém-bloqueada.

**Implementação observada.** O calendário alterna `ATIVA` e `REATIVADA` com histórico e preservação do registro. Reservas canceladas pelo bloqueio permanecem canceladas. A reativação volta a permitir o uso da data nos cálculos, mas não recompõe períodos de suspensão já definidos (DEC-018, §24.5).

## 10. Distribuição de motoristas

### 10.1 Conceito
Para cada data de transporte há **uma distribuição colaborativa compartilhada** entre motoristas, sem entidade Viagem. Depois do fechamento das reservas às 11h, motoristas habilitados criam/editam o rascunho e atribuem faculdades a responsáveis; qualquer motorista habilitado pode editar, transferir faculdades entre motoristas, publicar e reabrir para correções dentro do limite operacional. ADMIN consulta, mas não atribui. Cada faculdade pertence a apenas um motorista em uma versão; um motorista pode atender várias faculdades; não criar múltiplos grupos do mesmo motorista para a data.

### 10.2 Publicação e versões (`ROT-005..010`, `NEW-009..016`)
Para atribuição, publicação e revalidação, motorista habilitado tem papel MOTORISTA, conta ativa, ativação concluída e autenticação sem bloqueio. A perda de elegibilidade torna a distribuição afetada desatualizada (DEC-003). Publicar exige que **toda faculdade com reserva confirmada** esteja atribuída a motorista habilitado. Faculdades sem reservas podem constar do rascunho, mas não são obrigatórias (`GAP-028`). Publicação atômica cria versão imutável e itens imutáveis; rascunho de correção é separado. Estudantes veem apenas a última publicação, com nome do motorista e faculdades, sem mostrar horário da última atualização. Antes de publicar correção, estudantes continuam vendo a versão publicada anterior, mas com aviso quando estiver operacionalmente desatualizada.

Cancelamento após publicar marca necessidade de revalidação (`GAP-026`). Nova reserva após publicar também exige revalidação, com **republicação obrigatória** se surgir faculdade não atribuída (`GAP-027`). Desativar motorista atribuído marca versão operacionalmente pendente, exigindo motorista habilitado e nova publicação (`GAP-011`). Desativação de faculdade não apaga versões históricas e exige revalidação da próxima publicação considerando reservas confirmadas (`EDGE-006`). Se não houver motorista habilitado suficiente, manter última publicação como **DESATUALIZADA**, bloquear publicação inválida e expor pendência para motoristas e ADMIN (`GAP-032`). Nunca atribuir substituto aleatório.

### 10.3 Edição, limite operacional e concorrência
A regra aprovada de edição até **23:59 da data de transporte** é o limite operacional determinístico (sem acompanhar partida física). Para não criar lacuna entre 23:59 e meia-noite, documentar no contrato o instante exato da fronteira como **00:00 do dia seguinte, exclusivo**; isto é, permitido até 23:59:59.999... na data e proibido a partir de 00:00. Aplicar fechamento e condição de motorista habilitado no servidor. `@Version` ou compare-and-swap protege edições concorrentes; publicação revalida todas as atribuições e reservas dentro da mesma transação. Cada alteração registra autor, data, faculdade, motorista anterior/novo, ação e revisão. Ao publicar versões simultâneas, somente uma pode prevalecer; a outra deverá receber conflito/recarregar.

### 10.4 Consulta do aluno
Mostrar o nome do motorista da última publicação válida **como indicação informativa**, nunca garantia de transporte. Se a publicação estiver desatualizada, permitir consultar a última publicada com aviso explícito. Motorista que perdeu elegibilidade não pode aparecer como responsável atualmente confirmado (DEC-004). Antes de primeira publicação, informar que ainda não há distribuição divulgada. Diferenciar estado histórico `PUBLICADA` da condição operacional `ATUALIZACAO_PENDENTE`.

**Implementação observada.** A escrita é exclusiva de MOTORISTA na janela de 11h até a meia-noite (exclusive). ADMIN e MOTORISTA consultam a distribuição e seu histórico fora dessa janela. A reabertura preserva a última publicação. Na consulta ALUNO, a faculdade vem do snapshot da reserva confirmada de hoje. Quando há pendência, a atribuição anterior pode ser consultada como dado histórico. Ver DEC-003 e DEC-004 no §24.5.

## 11. Prontidão para retorno

`Reserva.prontidao_retorno` inicia em `AGUARDANDO` para cada reserva confirmada. No dia de transporte, estudante titular pode alternar para `PRONTO` (“estou livre e pronto para retornar para casa”) e desfazer sem limite de vezes, somente no intervalo **18:30 inclusive até 22:00 exclusive**. Às 22:00 fica somente leitura (`GAP-030`). Isso não é segunda reserva, confirmação de ida, embarque, previsão de presença nem confirmação pelo motorista.

A alteração independe de distribuição publicada (`RET-001`). O Service verifica conta, titularidade, data, status `CONFIRMADA`, janela e versão sob concorrência; registra histórico imutável com aluno, reserva, estado anterior/novo e instante. Se reserva cancela, remover da lista e dos totais ativos, preservar histórico e impedir alterações (`RET-002`, `GAP-029`). Motoristas visualizam lista **completa** por faculdade, com Aguardando/Pronto, totalizadores e atualização automática/manual; atualização automática pode ser polling e não exige infraestrutura de WebSocket.

**Testes:** 18:29:59 falha; 18:30 passa; 21:59:59 passa; 22:00 falha; troca ilimitada registra eventos; duplicação exata idempotente quando não muda estado; reserva cancelada desaparece da consulta operacional.

**Estado da implementação.** A prontidão para retorno ainda não foi implementada. As listas operacionais existentes cobrem a ida. Ver §24.5.

## 12. Avisos administrativos

Apenas ADMIN cria, salva rascunhos, edita, publica e arquiva `AvisoAdministrativo`, destinado a todos os alunos ou à faculdade especificada. ADMIN pode salvar e editar rascunhos mesmo com campos obrigatórios ainda não preenchidos. Validar formato e consistência dos dados efetivamente informados. Rascunhos não aparecem para alunos. Na publicação, exigir todos os campos obrigatórios e público destinatário válido. Avisos publicados podem ser arquivados ou expirar conforme as regras existentes. O público fixado na publicação deve preservar a integridade do histórico (DEC-047). Aviso tem título, conteúdo, autor, estado, publicação, expiração opcional e histórico de versões. Os alunos consultam avisos administrativos **somente**, não confirmações automáticas de reservas/cancelamentos/comprovantes. `LeituraAviso` registra por aluno e aviso uma leitura única; ausência equivale a não lido.

Para aviso por faculdade, o critério de elegibilidade é a **faculdade atual do aluno no instante da consulta**, enquanto o tipo/faculdade-alvo são fixados na publicação (`GAP-014`). Mudar de faculdade pode remover avisos da instituição anterior de sua lista e trazer avisos vigentes da atual, sem apagar o histórico de leitura. Avisos arquivados/expirados deixam de aparecer nas consultas de avisos vigentes, sem exclusão física. Validar que aviso segmentado tenha `faculdade_id` e aviso geral não tenha, por CHECK correspondente. Registrar edição, arquivo, publicação e autoria.

**Estado da implementação.** A API publica avisos diretamente, sem fluxo de rascunhos. A edição de um aviso publicado ainda permite alterar o escopo e a faculdade destinatária. A fixação do público na publicação está pendente (DEC-047, §24.5).

## 13. Autenticação e segurança

### 13.1 Login e JWT (`SEC-001..008`)
Login por CPF normalizado + senha BCrypt. Access JWT com **15 minutos**. Sessão persistente de até **7 dias** via refresh token rotativo; múltiplas sessões independentes por dispositivo. A cada refresh, consumir atomicamente token de uso único, emitir sucessor e armazenar apenas **hash**. Identificar reutilização/replay e revogar a família correspondente. Logout de sessão individual ou todas as sessões revoga imediatamente a sessão e inutiliza access tokens associados na checagem de revogação. Claims JWT isoladas não bastam; revalidar conta, sessão e permissões efetivas em operações protegidas (`GAP-006`).

### 13.2 Status HTTP e erros
401 para credencial ausente, inválida, expirada ou sessão revogada; 403 para autenticado sem permissão. Não revelar se CPF/e-mail existe em recuperação de conta. Falha de validação, conflito de estado, violação de unicidade e operação fora de janela têm códigos distintos e mensagens seguras, sem stack trace no retorno. Nunca aceitar tokens expirados, adulterados, revogados ou de finalidade diferente. Códigos e tokens sujeitos a expiração só são válidos antes do vencimento. No instante exato do vencimento já estão expirados (DEC-019).

### 13.3 Proteção adicional
Aplicar limites configuráveis por rota, IP e identificador no backend e no proxy (DEC-013 e DEC-020). Login admite até cinco falhas por CPF em 15 minutos, com limite complementar por IP configurável para redes compartilhadas (DEC-028). Cadastro público admite até 20 solicitações por IP em 15 minutos, com proteção por CPF/e-mail e controles próprios de reemissão (DEC-029). Ao atingir o limite aplicável, responder `429` com `Retry-After` e tempo de espera, sem revelar a existência de CPF/e-mail (DEC-030). Usar armazenamento centralizado, operações atômicas, expiração automática dos contadores e liberação ao fim da restrição (DEC-031 e DEC-032). Cobrir os limites e a liberação com testes automatizados. Token de ação tipado, uso único, hash armazenado e expiração por finalidade. Não confiar em dados de autorização enviados pelo front-end; avaliar objeto/titular no Service. Hash BCrypt deve seguir limite de bytes e atualizações de senha devem revogar sessões conforme a política de segurança estabelecida.

**Estado da implementação.** Os limites aprovados de falhas de login por CPF e de solicitações de cadastro por IP ainda estão pendentes. A recuperação de senha oferece limitação específica e mantém HTTP `202` com resposta neutra quando limitada. A política transversal e a resposta `429` com `Retry-After` estão pendentes (ver §24.5).

### 13.4 Bootstrap e credenciais
Configurar chaves JWT, segredo de sessão, chave de criptografia do outbox, credenciais SMTP e acesso ao banco fora do repositório; proteger rotação de segredos. Primeiro ADMIN criado por procedimento seguro de inicialização uma única vez, com credenciais externas e auditoria.

## 14. Cadastro público e comunicação

### 14.1 Solicitação pública
`SolicitacaoCadastro` reúne os dados requeridos, com status, verificação de e-mail e decisão administrativa; conta autenticável **não** é habilitada antes de aprovação. O código de verificação vale **24h**. A solicitação pode permanecer recuperável por até **30 dias**, com no máximo três reemissões que não prorrogam esse prazo. CPF e e-mail permanecem vinculados até conclusão, cancelamento ou expiração definitiva (DEC-006). Solicitações efetivamente expiradas são excluídas da fila pendente, aparecem em histórico como `EXPIRADA` mesmo antes de persistir a transição e não podem ser aprovadas (DEC-007). O código de verificação deve ser recebido no corpo JSON. A transição do parâmetro de consulta segue a migração gradual de clientes. Não expor códigos em logs técnicos nem em mensagens de erro (DEC-048). ADMIN analisa, aprova ou rejeita com motivo quando aplicável, auditando decisão. Checar CPF/e-mail existentes (inclusive inativos), inscrições pendentes e concorrência para evitar duplicidade na habilitação.

**Estado da implementação.** A verificação inicial usa `POST /api/solicitacoes-cadastro/verificar-email?token=…`. A recepção do token no corpo JSON prevista na DEC-048 está pendente nessa operação. A reemissão já recebe o token no JSON.

A fila administrativa filtra pelo estado persistido. Uma solicitação efetivamente expirada ainda pode constar como pendente até a gravação de `EXPIRADA` (DEC-007). O cadastro exige ponto ativo, cuja listagem no catálogo exige autenticação como ALUNO (ver §24.5).

### 14.2 Ativação administrativa e alterações
Contas ALUNO, MOTORISTA e ADMIN criadas administrativamente usam ativação por e-mail com link de **24h**, para que o titular defina a senha. Descontinuar o cadastro direto com senha definida pelo ADMIN. O bootstrap técnico do primeiro ADMIN é a exceção (DEC-001). O próprio usuário autenticado inicia a troca de e-mail. O endereço anterior continua válido até a confirmação do novo, e solicitação e confirmação são auditadas, preservando a unicidade, com expiração e revogação dos tokens anteriores quando aplicável (DEC-002). Recuperação de senha por e-mail usa link de **30 minutos**, com máximo de **3 emissões em 60 minutos**, além de limites por IP/CPF e resposta neutra. Novo link não prolonga o antigo: validades são verificadas a partir da emissão original (`EDGE-002`).

**Estado da implementação.** `POST /api/usuarios` ainda permite ao ADMIN criar contas diretamente com a senha recebida em `dadosPessoais.senha`. `POST /api/usuarios/com-ativacao` recebe o cadastro sem senha e o titular a define na ativação (DEC-001). Na troca de e-mail, a confirmação é auditada. A auditoria da solicitação ainda está pendente (DEC-002, §24.5).

### 14.3 Fila transacional (`NEW-001..008`, `EDGE-001`)
Criar registro persistente de outbox na transação que gera a comunicação; efetuar envio **após commit**, por worker. Estados de referência: `PENDENTE`, `PROCESSANDO`, `ENVIADO`, `FALHA_DEFINITIVA`. Falhas temporárias: retry com intervalo progressivo e limite configurável; esgotado limite: falha definitiva com reprocessamento controlado. Registrar tentativas, próxima tentativa, correlação e identificador do provedor quando disponível; proteger contra execução simultânea. E-mail enviado com êxito mas sem commit da confirmação pode ser reenviado após falha: usar idempotência do provedor ou identificador de mensagem quando possível e não prometer exatamente-uma-entrega universal.

**Desafio de segredo:** se o banco guarda apenas hash do token, a fila não consegue remontar o link. Solução técnica: conteúdo original do envio cifrado temporariamente com acesso restrito, retenção mínima e limpeza após processamento (`GAP-018`), ou mecanismo de envio equivalente seguro. Nunca gravar link/token bruto em logs, auditorias ou coluna permanente desprotegida. Se o e-mail chegar após expiração do token, instruir pedido de novo link, sem extensão automática.

## 15. Modelo de dados completo

### 15.1 Núcleo original (10 entidades)
1. `Usuario` — identidade de todos os perfis.
2. `PerfilAluno` — vínculo acadêmico e ponto padrão do aluno.
3. `Curso` — catálogo de formações.
4. `Faculdade` — instituição atendida.
5. `CursoOfertado` — curso, faculdade e modalidade.
6. `PontoEmbarque` — pontos permitidos.
7. `Reserva` — intenção confirmada/cancelada por dia, snapshot e prontidão.
8. `SolicitacaoAdvertencia` — pedido de análise disciplinar.
9. `Advertencia` — advertência aprovada.
10. `Suspensao` — punição em dias de transporte.

### 15.2 Extensões e agregados
- `EventoReserva` e `HistoricoProntidao` — trilhas imutáveis de reserva/retorno.
- `EventoSuspensao` — aplicação, recálculo, revisão, anulação e efeitos.
- `SessaoAutenticada` e `RefreshToken` — sessões/dispositivos, rotação, família e revogação.
- `TokenAcaoConta`, `SolicitacaoCadastro`, `AlteracaoEmail` — fluxos de identidade.
- `DataSemTransporte` e `EventoCalendario` — calendário e auditoria.
- `EmailPendente` — outbox transacional.
- `DistribuicaoMotoristas`, `ItemDistribuicao`, `VersaoPublicadaDistribuicao` e itens versionados, `EventoDistribuicao` — rascunho, publicação e histórico.
- `AvisoAdministrativo`, `LeituraAviso` e histórico de edição de avisos — comunicação segmentada.
- `AuditoriaAdministrativa` — ações administrativas críticas.

### 15.3 Grafo de relacionamentos conceitual
`Usuario(ALUNO) 1—1 PerfilAluno N—1 CursoOfertado N—1 Curso / Faculdade`; `PerfilAluno N—1 PontoEmbarque(padrao)`; `PerfilAluno 1—N Reserva N—1 PontoEmbarque(escolhido)`; `Reserva 1—N EventoReserva/ HistoricoProntidao`; `PerfilAluno 1—N SolicitacaoAdvertencia 0..1—1 Advertencia N—0..1 Suspensao`; `Usuario 1—N SessaoAutenticada 1—N RefreshToken`; `DistribuicaoMotoristas 1—N ItemDistribuicao` e `1—N VersaoPublicadaDistribuicao 1—N ItemPublicado`; `AvisoAdministrativo 1—N LeituraAviso`.

Não usar deleção em cascata que elimine eventos. FKs de autoria são preservadas mesmo para usuários inativos; autoria SISTEMA é representada explicitamente por origem do evento, sem inventar UUID de funcionário.

## 16. Dicionário físico do PostgreSQL

> **Importante:** nomes abaixo são contrato físico **proposto/consolidado a conferir** com migrations e código real. Campos adicionais de revisão, índices e constraints devem ser decididos na migração com preservação do legado. Padrão geral: `id uuid PRIMARY KEY NOT NULL`, `*_id uuid REFERENCES ...`, campos de data `date`, instantes `timestamptz`, `versao bigint` para agregados concorrentes, enum `varchar`, `created_at`/`criada_em` conforme padronização final de idioma; evitar mistura de convenções na implementação.

| Tabela | Campos relevantes | Principais constraints/índices |
|---|---|---|
| `usuario` | id, nome, cpf, email_normalizado, telefone, `endereco` (campo único de endereço em texto livre), senha_hash, perfil, ativo, estado_ativacao, bloqueio, versao | `UNIQUE(cpf)`, `UNIQUE(email_normalizado)` inclusive inativos; CHECK perfil/status |
| `perfil_aluno` | id, usuario_id, curso_ofertado_id, semestre, ponto_embarque_padrao_id | `UNIQUE(usuario_id)`, FKs obrigatórias |
| `curso` | id, nome, nome_normalizado, ativo | UNIQUE normalizado |
| `faculdade` | id, nome, nome_normalizado, ativo | UNIQUE normalizado |
| `curso_ofertado` | id, curso_id, faculdade_id, modalidade_ensino, ativo | `UNIQUE(curso_id,faculdade_id,modalidade_ensino)` |
| `ponto_embarque` | id, nome, localizacao, ativo | índice por ativo; preservar referências |
| `reserva` | id, aluno_id, data_transporte, ponto_embarque_id, status, criada_em, cancelada_em, motivo_cancelamento, versao, snapshot_*, prontidao_retorno | `UNIQUE INDEX ... (aluno_id,data_transporte) WHERE status='CONFIRMADA'`; índices data, faculdade snapshot e ponto |
| `evento_reserva` | id, reserva_id, tipo_evento, autor_id nullable, origem, ocorrido_em, alteracoes_sem_segredos | FK + índice reserva/data; append-only |
| `solicitacao_advertencia` | id, aluno_id, motorista_id, data_fato, descricao, status, criada_em, decidida_em, administrador_decisor_id, justificativa_decisao, versao | FKs, índice status/data/aluno |
| `advertencia` | id, solicitacao_id, aluno_id, administrador_aprovador_id, aprovada_em, suspensao_id nullable | `UNIQUE(solicitacao_id)`; bloquear duplo consumo vigente |
| `suspensao` | id, aluno_id, status, duracao_dias_transporte, inicio_previsto, fim_previsto, admin_id, justificativa, criada_em, aplicada_em, versao | CHECK duração `IN (1,3,5)` quando definida; índices aluno/status |
| `evento_suspensao` | id, suspensao_id, autor_id nullable, origem, tipo_evento, ocorrido_em, motivo, diffs | append-only |
| `sessao_autenticada` | id, usuario_id, familia_id, dispositivo_descricao, criada_em, expira_em, revogada_em, motivo_revogacao, versao | FKs, índice usuário/estado/família |
| `refresh_token` | id, sessao_id, token_hash, emitido_em, expira_em, consumido_em, revogado_em, substituido_por_id | `UNIQUE(token_hash)`; consumo atômico |
| `token_acao_conta` | id, finalidade, token_hash, usuario_id nullable, solicitacao_cadastro_id nullable, criado_em, expira_em, consumido_em, revogado_em | `UNIQUE(token_hash)`, CHECK titular compatível com finalidade |
| `solicitacao_cadastro` | id, dados_cadastro_*, status, email_verificado_em, criada_em, expira_em, decidida_em, admin_id, justificativa | evitar duplicidade entre pendentes/usuários |
| `alteracao_email` | id, usuario_id, email_novo_normalizado, status, solicitada_em, expira_em, verificada_em, admin_id | estado pendente e histórico; não substituir e-mail antes da verificação |
| `data_sem_transporte` | id, data_transporte, motivo, ativo, autor_id, criado_em, atualizado_em | `UNIQUE(data_transporte)` |
| `evento_calendario` | id, data_sem_transporte_id, autor_id, tipo_evento, ocorrido_em, motivo | append-only |
| `email_pendente` | id, finalidade, destinatario, status, tentativas, proxima_tentativa_em, criada_em, enviada_em, conteudo_cifrado_temporario, referencia_segura | índices estado/próxima tentativa; conteúdo efêmero protegido |
| `distribuicao_motoristas` | id, data_transporte, status, versao, criada_por_id, criada_em, publicada_por_id, publicada_em, pendencia_operacional | `UNIQUE(data_transporte)` |
| `item_distribuicao` | id, distribuicao_id, faculdade_id, motorista_id | `UNIQUE(distribuicao_id,faculdade_id)` no rascunho |
| `versao_publicada_distribuicao` | id, distribuicao_id, numero_versao, publicada_em, publicada_por_id | `UNIQUE(distribuicao_id,numero_versao)` |
| `item_versao_publicada` | id, versao_publicada_id, faculdade_id, motorista_id | `UNIQUE(versao_publicada_id,faculdade_id)`; imutável |
| `evento_distribuicao` | id, distribuicao_id, autor_id, tipo_evento, faculdade_id, motorista_anterior_id, motorista_novo_id, ocorrido_em, revisao | append-only |
| `historico_prontidao` | id, reserva_id, aluno_id, estado_anterior, estado_novo, ocorrido_em | append-only; FK reserva |
| `aviso_administrativo` | id, titulo, conteudo, autor_id, tipo_publico, faculdade_id nullable, status, publicado_em, expira_em, arquivado_em, versao | CHECK alvo/faculdade; índices status/expiração |
| `leitura_aviso` | id, aviso_id, aluno_id, lido_em | `UNIQUE(aviso_id,aluno_id)` |
| `evento_aviso` | id, aviso_id, autor_id, acao, ocorrido_em, resumo_alteracoes | append-only |
| `auditoria_administrativa` | id, autor_id nullable, origem, entidade_tipo, entidade_id, acao, ocorrido_em, campos_alterados_sem_segredos, contexto | índices entidade/data/autor; impedir UPDATE/DELETE pelo role app |

**Índice parcial observado em V1_5:** `CREATE UNIQUE INDEX IF NOT EXISTS uk_reservas_aluno_data_confirmada ON reservas (aluno_id, data_utilizacao) WHERE status_reserva = 'CONFIRMADA';`. É índice **parcial PostgreSQL**, não `UNIQUE` convencional de tabela, pois várias reservas canceladas para a mesma data podem existir. Cobrir status com valor persistido rigorosamente compatível com enum. A verificação de status, perfil e atividade pode requerer SQL + lógica transacional, pois CHECK não acessa outra tabela.

**Imutabilidade:** impedir `UPDATE/DELETE` de tabelas históricas pela role do aplicativo, além de testes de autorização; superusuário/administrador do banco permanece tecnicamente capaz de alterar registros, exigindo controles operacionais/backup. Os campos `snapshot_*` podem incluir UUID e nomes de faculdade/curso, modalidade, semestre e demais descritores necessários; nunca recalcular snapshot por JOIN com cadastros atuais.

### 16.1 Correspondência com o schema auditado

A tabela acima conserva os atributos e invariantes de referência. Os nomes físicos observados são `usuarios`, `perfis_aluno`, `cursos`, `faculdades`, `cursos_ofertados`, `pontos_embarque`, `reservas`, `eventos_reserva`, `solicitacoes_advertencia`, `advertencias`, `suspensoes`, `sessoes_autenticadas`, `refresh_tokens`, `tokens_acao_conta`, `solicitacoes_cadastro`, `datas_sem_funcionamento`, `historico_datas_sem_funcionamento`, `email_outbox`, `distribuicoes_transporte`, `itens_distribuicao_transporte`, `publicacoes_distribuicao_transporte`, `revisoes_operacionais_distribuicao`, `historico_distribuicoes_transporte`, `avisos_administrativos`, `leituras_avisos_alunos`, `historico_versoes_avisos_administrativos` e `eventos_auditoria_administrativa`. A V1_14 acrescenta estado, versão e metadados de reativação ao calendário e persiste o histórico de transições. As tabelas separadas de prontidão e eventos de suspensão permanecem conceituais. Na reserva, o status e a data são `status_reserva` e `data_utilizacao`. A senha de `usuarios` pode ser nula na pendência de ativação (V1_13). Campos legados como `reservas.data_hora_reserva` e `datas_sem_funcionamento.data_hora_cadastro` usam `TIMESTAMP` sem fuso. O inventário e a conversão seguem DEC-011 e DEC-040.

## 17. Estados e invariantes

### 17.1 Máquina de estados — contratos lógicos
| Agregado | Estados/condições conceituais | Transições e guarda |
|---|---|---|
| Reserva | CONFIRMADA, CANCELADA | Criação válida → CONFIRMADA; cancelamento autorizado/automático → CANCELADA; sem restauração; recriação é novo registro. |
| Solicitação advertência | PENDENTE, APROVADA, RECUSADA | Decisão única por ADMIN; rejeição justificada; conflito em redecisão. |
| Advertência | Aprovada livre, consumida, sob revisão após anulação | Consumo exige transação; anulação não apaga histórico nem libera automaticamente para nova suspensão. |
| Suspensão | Persistidos na revisão auditada: `PENDENTE_DURACAO` e `APLICADA`. A vigência é calculada a partir do período. | Três advertências geram pendência. ADMIN escolhe a duração. Fila por instante de aplicação e UUID, revisão, anulação e recálculo futuro seguem o §8. |
| Distribuição | RASCUNHO, PUBLICADA + condição operacional ATUALIZADA/DESATUALIZADA | Publicar requer cobertura/driver habilitado; reabrir rascunho sem apagar última publicação. |
| Prontidão | AGUARDANDO, PRONTO | Alternar somente pelo aluno, reserva confirmada, `[18:30,22:00)`. |
| Aviso | RASCUNHO, PUBLICADO, ARQUIVADO/EXPIRADO | Apenas ADMIN salva e edita rascunhos, inclusive incompletos, com validação dos dados informados. A publicação exige todos os campos obrigatórios e público válido. Rascunhos ficam ocultos dos alunos. Após publicação, preservar o público destinatário e o histórico. |
| Solicitação de cadastro | Pendente de verificação, aguardando aprovação, aprovada, rejeitada, cancelada ou expirada conforme a operação aplicável | Preservar a vinculação de identidade até encerramento ou expiração definitiva. Projetar a expiração efetiva na fila e no histórico (DEC-006 e DEC-007). |
| Token | VÁLIDO, CONSUMIDO, EXPIRADO, REVOGADO | Apenas um consumo antes do vencimento e para finalidade correta (DEC-019). |
| Outbox | PENDENTE, PROCESSANDO, ENVIADO, FALHA_DEFINITIVA | Worker controlado, retry limitado, recuperação segura. |

> Os nomes em maiúsculas além dos já fixados são **enumerações de referência**, não migração automática. A implementação deve fixar enum/estado exato e construir matrizes de transição para cada entidade antes de expor rotas. Expiração por tempo pode ser estado derivado, dispensando atualização física quando possível.

Para suspensão, programada, em andamento e concluída descrevem situações temporais do período, e estar em fila descreve sua posição no encadeamento previsto. A revisão e a anulação auditadas são regras funcionais já aprovadas. A implementação de ambas permanece pendente no backend auditado. Essas descrições conceituais não fixam valores de enum nem exigem migrations de renomeação ou inclusão de estados.

### 17.2 Invariantes inegociáveis
1. No máximo uma reserva CONFIRMADA por aluno e data; canceladas permanecem no histórico.
2. Não existe reserva nova para data sem transporte, fora da janela, aluno bloqueado/suspenso ou ponto inválido.
3. A criação/edição de reserva não altera snapshots acadêmicos persistidos.
4. ADMIN/MOTORISTA nunca cancelam reserva diretamente do aluno.
5. Advertência não pode gerar duas suspensões vigentes; três advertências aprovadas são necessárias para formar suspensão.
6. Suspensão não cancela reserva do dia em que foi aplicada; impede dias futuros contados no calendário de transporte.
7. Distribuição publicada é imutável; rascunho/pendência não a substituem até publicação atômica válida.
8. Toda faculdade com reserva CONFIRMADA precisa de motorista habilitado na publicação válida.
9. Lista de prontidão usa somente reservas CONFIRMADAS; mudança só `[18:30,22:00)`.
10. Eventos críticos e auditoria obrigatória são persistidos na mesma operação lógica; sem sucesso silencioso sem histórico.
11. Token de ação e refresh token são de uso único; sessão revogada não é válida em endpoints protegidos.
12. Alterações administrativas devem preservar autor real e versão; ações SISTEMA indicam causa e eventual administrador originador.

## 18. Transações e concorrência

### 18.1 Padrão de transação (`INV-001..008`)
Operações compostas persistem estado principal, eventos, auditoria e efeitos de domínio necessários na mesma transação lógica, com rollback completo em falha de histórico obrigatório (`GAP-022`). Casos: reservar; cancelar; fechar reserva inválida; configurar data sem transporte; aprovar advertência/aplicar suspensão/cancelar reservas futuras; mudar perfil que impacta novas solicitações; publicar distribuição; consumir refresh; marcar prontidão. Email externo ocorre **depois do commit**, acionado por outbox gravado na transação.

### 18.2 Resolução de races
`@Transactional` sozinho **não** resolve duas operações simultâneas. Usar em conjunto índices únicos/partial indexes, verificação depois do lock, `@Version`, bloqueios de linha/`SELECT ... FOR UPDATE` ou UPDATE condicional e ordem consistente de aquisição de locks para minimizar deadlocks. Exemplo: duas reservas simultâneas para mesmo aluno/data; uma ganha, a outra recupera existente ou conflito seguro. Duas decisões de advertência: a primeira válida prevalece. Dois publishes: não sobrescrever versão publicada com edição obsoleta. Fechamento vs mudança de ponto: resultado determinado pela ordem efetiva de commit, sem consultar versão desatualizada (`GAP-031`).

### 18.3 Idempotência
Chaves naturais + estado + constraint e eventos deduplicados; para comandos externos relevantes, considerar chave de idempotência por requisição, com escopo de usuário, rota, payload/resultado e retenção definida. Cancelamento repetido não registra outro evento; fechamento às 11h pode executar várias vezes; criação repetida para o mesmo ponto devolve a reserva confirmada e ponto diferente gera `409` (DEC-005); bootstrap admin não se duplica; publicação não admite duas versões concorrentes com mesmo número. Idempotência não significa ignorar parâmetros conflitantes.

### 18.4 Lotes e falhas
Preferir transação única quando volume viável. Se exceder limites, estabelecer estados de processamento, checkpoints, compensação/recuperação e visibilidade atômica dos resultados de negócio; nunca apresentar suspensão parcialmente aplicada ou calendário inconsistente (`EDGE-007`). Retry automático **somente** falhas transitórias, em operações comprovadamente idempotentes, com backoff e limite (`EDGE-008`); não retentar indiscriminadamente falhas de validação, autenticação, conflito definitivo ou regra de negócio. Monitorar deadlocks, timeouts e tarefas pendentes.

## 19. Contratos REST

> **Catálogo de referência, não afirmação de rotas implementadas.** Os paths/verbos abaixo são recomendações para os Controllers futuros. Antes de codificar, reconciliar com nomes existentes e documentar OpenAPI; alterações de formato não alteram os direitos/regras deste documento.

| Método e rota de referência | Perfil | Função e guarda essencial |
|---|---|---|
| `POST /api/auth/login` | Público | CPF/senha, controles antiabuso; entrega access/refresh seguro. |
| `POST /api/auth/refresh` | Sessão | Rotação atômica com replay detection. |
| `POST /api/auth/logout` | Autenticado | Revogar sessão corrente. |
| `POST /api/auth/logout-all` | Autenticado | Revogar todas as sessões do usuário. |
| `POST /api/cadastros/solicitacoes` | Público | Solicitação e confirmação via token tipado. |
| `POST /api/conta/ativacao` | Token ação | Definir senha dentro de 24h. |
| `POST /api/conta/recuperacao` | Público | Resposta neutra, limite de pedidos. |
| `POST /api/conta/redefinir-senha` | Token ação | Redefinir senha em até 30m. |
| `GET/PATCH /api/alunos/me` | ALUNO | Dados próprios, autoedição limitada. |
| `GET /api/catalogo/cursos-ofertados` | Autorizado ou fluxo cadastro | Consultar ofertas ativas conforme caso. |
| `GET /api/catalogo/pontos-embarque` | Autorizado | Consultar pontos ativos. |
| `GET /api/reservas/atual` | ALUNO | Situação e comprovante do dia. |
| `POST /api/reservas` | ALUNO | Criar reserva determinada pelo servidor. |
| `PATCH /api/reservas/{id}/ponto` | ALUNO titular | Alterar até 11h, ponto ativo. |
| `POST /api/reservas/{id}/cancelamento` | ALUNO titular | Cancelar até 16h e manter histórico. |
| `GET /api/reservas/historico` | ALUNO | Histórico paginado da própria conta. |
| `PATCH /api/reservas/{id}/prontidao` | ALUNO titular | `[18:30,22:00)`, somente CONFIRMADA. |
| `GET /api/motoristas/listas` | MOTORISTA | Demanda por data/faculdade/ponto, sem acesso indevido. |
| `GET /api/motoristas/retorno` | MOTORISTA | Listas completas e totais de prontidão. |
| `POST /api/motoristas/advertencias/solicitacoes` | MOTORISTA | Registrar relato datado. |
| `GET/PUT /api/motoristas/distribuicoes/{data}` | MOTORISTA | Consultar/editar rascunho compartilhado. |
| `POST /api/motoristas/distribuicoes/{data}/publicar` | MOTORISTA | Validar cobertura e publicar versão atômica. |
| `GET /api/alunos/distribuicao` | ALUNO | Última publicação e indicador de atualização pendente. |
| `GET /api/avisos` | ALUNO | Somente avisos elegíveis e vigentes. |
| `PUT /api/avisos/{id}/leitura` | ALUNO | Registrar leitura idempotente. |
| `GET/POST/PATCH /api/admin/usuarios` | ADMIN | Administração de usuários com paginação. |
| `GET/POST/PATCH /api/admin/catalogo/*` | ADMIN | Cursos, faculdades, ofertas, pontos. |
| `GET/POST/PATCH /api/admin/calendario` | ADMIN | Datas sem transporte e reativação. |
| `GET/POST /api/admin/advertencias` | ADMIN | Analisar solicitações com decisão única. |
| `GET/POST/PATCH /api/admin/suspensoes` | ADMIN | Definir duração, revisar/anular, auditar. |
| `GET/POST/PATCH /api/admin/avisos` | ADMIN | Publicar/editar/arquivar avisos. |

**Contratos observados na revisão auditada.** A tabela anterior contém referências para a evolução da API. A interface atual consta em [API_BACKEND.md](API_BACKEND.md), consultado na árvore de trabalho. O §24.5 registra a conformidade observada.

| Domínio | Interfaces atuais e alcance |
|---|---|
| Cadastro público | `POST /api/solicitacoes-cadastro`, `POST /api/solicitacoes-cadastro/verificar-email` com `token` no parâmetro de consulta (divergência da DEC-048) e `POST /api/solicitacoes-cadastro/reemitir-verificacao` com JSON. ADMIN usa `GET /api/solicitacoes-cadastro` e `POST /api/solicitacoes-cadastro/{id}/aprovar` ou `/rejeitar`. |
| Conta | `POST /api/usuarios/com-ativacao` sem senha, `POST /api/usuarios/{id}/ativacao` e `POST /api/auth/ativacao/confirmacao` com `token` e `novaSenha`. Recuperação e alteração de e-mail estão em `/api/auth/recuperacao-senha` e `/api/auth/alteracao-email`, com confirmação em `/confirmacao`. Perfil próprio em `GET/PUT /api/alunos/me/perfil`. O cadastro direto em `POST /api/usuarios` está em divergência com DEC-001. |
| Autenticação | `/api/auth` oferece login, refresh, consulta de sessão, troca obrigatória de senha, logout e logout-all. Guardas e configuração em [Autenticação e autorização da API](AUTENTICACAO_JWT.md). |
| Reserva e motorista | `/api/reservas` expõe criação, `GET /atual`, `GET /historico`, `PATCH /{id}/ponto` e `POST /{id}/cancelamento`. Listas de ida em `GET /api/motorista/reservas/resumo` e `/passageiros`. |
| Distribuição | MOTORISTA consulta `GET /api/motorista/distribuicoes/{data}` e `/{data}/historico`, salva em `PUT /api/motorista/distribuicoes/rascunho` e usa `POST` na mesma base para `/publicacao` e `/reabertura`. ADMIN consulta `GET /api/admin/distribuicoes/{data}` e `/{data}/historico`. ALUNO consulta em `GET /api/alunos/distribuicao`. |
| Disciplina e calendário | `/api/solicitacoes-advertencia` expõe criação, fila `GET /pendentes` e decisões `POST /{id}/aprovar` e `/recusar`. `/api/suspensoes` expõe consulta ADMIN e `POST /{id}/duracao`. Calendário em `/api/datas-sem-funcionamento`, com cadastro, listagem por estado, detalhe, `GET /{id}/historico` e `PUT /{id}/reativacao`. |
| Avisos e catálogos | Avisos em `/api/avisos`, com consulta ALUNO em `GET /api/avisos/aluno` e leitura em `POST /api/avisos/{id}/leitura`. Catálogos ADMIN em `/api/cursos`, `/api/cursos-ofertados`, `/api/faculdades` e `/api/pontos-embarque`. `GET /api/catalogo/cursos-ofertados` atende visitante e ALUNO. `GET /api/catalogo/pontos-embarque` exige ALUNO. |

### 19.1 DTOs e contrato de erro

**Contrato aprovado (DEC-012, DEC-021 e DEC-033 a DEC-037).** Adotar `ProblemDetail` conforme RFC 9457, com `status`, `title`, `detail`, `type` e `instance`, extensões para código de negócio e identificação da requisição, e lista estruturada de campos inválidos e mensagens seguras. Usar códigos estáveis, como `RESERVA_JA_EXISTENTE`, `FORA_DA_JANELA` e `USUARIO_INATIVO`, independentes do texto. Gerar ou propagar identificador seguro por requisição, devolvê-lo no erro e registrá-lo nos logs. Aplicar o formato aos novos endpoints e migrar os existentes gradualmente após identificar consumidores e verificar os testes.

**Comportamento atual.** O backend usa `ErroApiResponse(codigo, mensagem, instante, correlationId, detalhes)`. O suporte a validação por campo e o tratamento centralizado existem. Alguns Controllers, como os de reservas, cursos e calendário, também retornam `ProblemDetail` em conflitos. A transição dos consumidores deve considerar os dois formatos. A conformidade com o contrato alvo consta do §24.5.
DTOs de entrada têm validações Bean Validation e valores enum conhecidos; DTOs de saída **não** expõem `senha_hash`, token hash, tokens, segredo de e-mail, notas privadas indevidas ou associações JPA inteiras. Campos de titularidade derivados da sessão, não confiados ao body. Paginação/ordenação em consultas grandes, índices correspondentes e limites de tamanho de página.

**HTTP por operação:** `200/201` sucesso, `204` quando não há corpo, `400` entrada inválida, `401` não autenticado, `403` proibido, `404` inexistente ou recurso não visível conforme política de privacidade, `409` conflito de estado/versão/unicidade, `422` condição de domínio quando adotado uniformemente, `429` limitação de taxa com `Retry-After` e resposta neutra (DEC-030), `500/503` falhas inesperadas/dependência. Usar o contrato aprovado acima. Durante a transição, preservar a compatibilidade do envelope legado por operação. Não devolver mensagens de SQL brutas. Definir OpenAPI versionada e exemplos reais por endpoint antes da implementação.

## 20. Auditoria, privacidade e retenção

### 20.1 Eventos obrigatórios
Registrar criação/cancelamento/alteração de ponto; solicitação/decisão/consumo de advertência; suspensão/revisão/anulação/recálculo; mudança de calendário; criação/transferência/publicação da distribuição; prontidão; criação/leitura quando relevante e edição de aviso; mudanças administrativas de usuário; alterações de e-mail e ações de segurança. Campos mínimos incluem ID, responsável real ou origem SISTEMA, data e hora, operação, entidade afetada, campos modificados, resultado, causa e correlação (DEC-049). Em operação automática, registrar evento causador e ADMIN originador quando houver (`GAP-007`). Não atribuir autoria ao último administrador conectado.

### 20.2 Segurança dos dados (`GAP-017`, `GAP-021`, `GAP-023`)
**Proibido** logar senhas, plaintext tokens, hashes de autenticação, chaves e credenciais. Minimizar CPF, telefone, e-mail, endereço e outros dados pessoais, mascarando quando possível. Acesso aos históricos por finalidade e papel; não expor dados pessoais em respostas de lista a perfis não autorizados. Filtro/mascara de logging e testes de ausência de segredos; logs nunca substituem auditoria transacional. Proteger também códigos de verificação e tokens de autenticação, ativação e recuperação contra exposição em texto claro. A auditoria de negócio pode preservar informações adicionais indispensáveis à reconstrução da operação, observada a política de privacidade e retenção (DEC-049).

### 20.3 Retenção e LGPD
Definir tabela operacional de categorias de dados, finalidade, base legal, prazo, responsável e destino ao vencer retenção **antes da entrada em produção**, com orientação jurídica pertinente. A solicitação de anonimização/exclusão será um procedimento administrativo controlado, avaliado conforme obrigações de retenção e integridade referencial; evitar exclusão irrestrita ou retenção infinita por padrão. Após expiração, purgar tokens efêmeros e conteúdos criptografados do outbox conforme política segura; a auditoria mantém apenas contextos necessários.

### 20.4 Imutabilidade operacional
Eventos de negócio são append-only para o papel da aplicação; regularização ocorre por **novo evento compensatório**, não edição retroativa. Permissões privilegiadas do DBA não são tecnicamente impedidas por essa abordagem: complementar com backups protegidos, segregação de acessos e procedimentos operacionais.

## 21. Tratamento de erros e recuperação

### 21.1 Matriz de falhas
| Situação | Tratamento obrigatório |
|---|---|
| Requisição de reserva duplicada | Retornar a existente para o mesmo ponto, sem histórico duplicado. Para ponto diferente, retornar `409` e orientar a alteração de ponto (DEC-005). |
| Conflito de estado/versão | `409` de referência, recarregar estado; nunca sobrescrever silenciosamente. |
| Banco temporariamente indisponível | Retry limitado apenas em operações comprovadamente idempotentes; monitoramento e falha clara. |
| Falha ao gravar auditoria obrigatória | Rollback da operação principal. |
| Falha de provedor de e-mail | Outbox com tentativas progressivas, teto e reprocessamento controlado. |
| Mensagem enviada e confirmação não persistida | Possível duplicação; usar idempotência do provedor/ID quando disponível. |
| Token expirado antes da entrega | Novo pedido, sem prorrogar token anterior. |
| Falha após iniciar lote | Retomar de checkpoints sem violar invariantes/visibilidade. |
| Falta de motorista habilitado | Distribuição anterior desatualizada, não publicar estado inválido. |
| Ponto desativado sem correção até 11h | Cancelamento automático idempotente e evento causal. |

### 21.2 Observabilidade e suporte (`GAP-024`)
Logs estruturados com correlation ID e níveis adequados; métricas de falha de envio, tamanho/idade da fila, migrações, conflitos recorrentes, deadlocks, processos de fechamento e suspensão interrompidos; alertas operacionais simples. Preferir configuração acessível à equipe em vez de plataforma complexa como pré-requisito acadêmico. Não registrar credenciais nas ferramentas de monitoramento.

### 21.3 Backups (`GAP-019`)
Estabelecer frequência, retenção, armazenamento protegido, criptografia de cópias quando pertinente, responsável, separação do host principal e teste **real de restauração**. Volumes Docker persistentes não equivalem a backup. Fazer teste de restauração de banco e migrations em ambiente isolado; documentar perda máxima tolerável e tempo esperado de recuperação **quando equipe definir metas operacionais**, sem inventá-las agora.

## 22. Migrações e implantação

### 22.1 Flyway (`MOD-001..008`, `DB-001..032`, `GAP-020`)
Iniciar migrations versionadas com esquema base existente; cada migration é imutável depois de aplicada. Antes de migrar, inventariar colunas existentes, dados legados, constraints inválidas, duplicidades de CPF/e-mail/ofertas e reservas ativas duplicadas; corrigir de forma auditada. Criar índices parciais e CHECKs somente após sanear os dados. Verificar `flyway validate` e Hibernate `ddl-auto=validate`; não utilizar `update` para alterar produção implicitamente.

**Política aprovada (DEC-038 a DEC-041).** Criar migrations incrementais para alterações de estrutura e dados, preservando as já aplicadas. Inventariar registros incompatíveis e automatizar apenas transformações inequívocas e seguras. Encaminhar casos ambíguos para revisão auditável. Para cada campo temporal, identificar semântica, representação, fuso aplicável e interpretação histórica antes de converter. Preservar fuso explícito onde aplicável. Adotar expansão, migração e contração. Remover estruturas antigas somente após migração dos dados e dos consumidores e validação de compatibilidade.

**Baseline observado.** O checkout contém `V1_0` a `V1_14`, `baseline-on-migrate=true`, baseline `1.0` e Hibernate `ddl-auto=validate`. Banco vazio inicia em `V1_0`. Banco legado não vazio e sem histórico recebe o baseline e executa as versões posteriores pendentes. Ensaios sintéticos de `V1_1` são documentados em [evidências históricas do ensaio](MIGRACAO_BANCO_LEGADO.md#evidências-históricas-do-ensaio-v1_1). A aplicação da cadeia ao banco da equipe permanece NÃO VERIFICADA. Ver [guia de migração do banco legado](MIGRACAO_BANCO_LEGADO.md). A versão documental v1.2 é independente da migration `V1_2` de auditoria.

A [V1_14](../src/main/resources/db/migration/V1_14__historico_reativacao_datas_sem_funcionamento.sql) inicializa registros legados como `ATIVA`, gera um evento `BLOQUEIO` por registro remanescente e protege o histórico contra UPDATE e DELETE por trigger. Os contadores históricos legados começam em zero. Exclusões físicas anteriores à migration não podem ser reconstruídas por esse preenchimento. `FlywayMigrationIntegrationTest` inclui o cenário de migração dos registros legados.

### 22.2 Sequência segura

**Aceite de produção (DEC-014 e DEC-042).** Registrar CI, migrations aplicáveis, privilégios mínimos, backup verificado, ensaio com dados representativos, testes automatizados, verificação pós-migração, restauração, retenção e plano de recuperação. Registrar revisão, ambiente e resultados verificáveis.
1. Congelar versão/backup verificável do banco; ensaiar migração numa cópia com dados representativos.
2. Aplicar migrations em sequência sob controle de versão; registrar mudanças e consultas de validação.
3. Verificar FKs, CHECK, índices, dados legados, acesso do papel app, relação de enums/colunas com entidades JPA.
4. Implantar código compatível; efetuar smoke tests de login, reserva, calendários e auditoria.
5. Dispor de plano de recuperação e retorno à versão anterior compatível. Rollback de migration irreversível não deve ser presumido automático; restaurar backup/testar estratégia.

### 22.3 Configuração
Perfis local/teste/homologação/produção com variáveis de ambiente e secret manager ou equivalente; Docker Compose para infraestrutura, sem chave em `application.properties` versionado. Configurar `TZ`, JPA e datasource de forma consistente com `America/Maceio` no domínio; conexões e armazenamento podem trabalhar em UTC para instantes. Worker de e-mail e rotinas agendadas devem tolerar múltiplas instâncias sem execução concorrente indevida. O procedimento inicial de ADMIN deve ser de execução única e protegido.

## 23. Estratégia de testes

### 23.1 Pirâmide e obrigatoriedade
**Regra obrigatória para todo o projeto:** **cada funcionalidade nova deve ser acompanhada de testes automatizados correspondentes**. A mesma exigência vale para qualquer correção, refatoração ou alteração de comportamento: criar ou atualizar os testes afetados e verificar regressões. **Nenhuma funcionalidade, endpoint, rotina automática ou alteração relevante de regra de negócio será considerada concluída, aprovada para integração ou pronta para entrega sem testes automatizados pertinentes e aprovados.** A obrigação se aplica a todos os integrantes da equipe e às alterações produzidas com auxílio do Codex.

**Estratégia proporcional ao risco:** usar JUnit 5 e Mockito em testes unitários para regras isoladas, validações e Services; usar Spring Boot Test, MockMvc ou equivalente para contratos REST e autorização; usar Testcontainers com **PostgreSQL verdadeiro** e Flyway sempre que a correção depender de constraints parciais, locking, transações, FKs, CHECK, índices, concorrência, persistência e migrações (`INV-008`). Testar Security com identidades ALUNO/MOTORISTA/ADMIN e recursos próprios/de terceiros. Não é obrigatório criar uma classe de teste por método nem perseguir percentual arbitrário de cobertura; é obrigatório verificar o comportamento efetivo de cada funcionalidade e suas invariantes.

**Cenários mínimos por funcionalidade:** caminho de sucesso; validação e falhas previsíveis; autorização/titularidade quando aplicável; limites temporais e de estado; efeitos persistidos e históricos; idempotência, concorrência e regressão quando relevantes. H2 não prova semântica de PostgreSQL, e Mockito não substitui integração para constraints reais. Sempre que um teste unitário não conseguir demonstrar uma regra crítica, acrescentar teste de integração apropriado. Testes manuais complementam, mas **não substituem** os automatizados.

### 23.2 Matriz mínima de casos
| Grupo | Cenários obrigatórios |
|---|---|
| Reserva | 17h inclusive, 11h exclusive, 16h exclusive; feriado; duplicidade e recriação; ponto desativado; snapshot; corrida de criação. |
| Suspensão | 3 advertências; revisão; 1/3/5 dias de transporte; sexta/feriado; preservação do dia; cancelamento futuro; fila; anulação sem restauração. |
| Calendário | Ativar e reativar data, cancelar reservas de datas bloqueadas e preservar confirmadas em datas operáveis. Alterar o dia efetivo anterior antes, durante e após a janela, testando abertura já atingida, futura e fechamento às 11h. Cobrir as duas ordens de confirmação concorrente, idempotência e reativação sem restauração. Recalcular suspensão conforme §9. |
| Distribuição | Faculdades com/sem reservas; publicação incompleta bloqueada; motorista desativado; snapshot antigo; conflito publicação; limite temporal; pendência/aviso ao aluno. |
| Retorno | Janela `[18:30,22:00)`, toggle/undo, histórico, filtro por faculdade, cancelada fora da lista. |
| Segurança | BCrypt Unicode/72 bytes, CPF/e-mail duplicados, JWT expirado, papel/titularidade, access revogado, refresh replay, sessão por dispositivo. |
| Cadastro/e-mail | Token tipado/uso único, 24h/30m/30d, rate limiting, falha/outbox/retry, expiração após entrega, conteúdo cifrado/limpo. |
| Admin/privacidade | Último ADMIN ativo, auto-desativação negada, DTO sem segredos, conflito @Version, auditoria rollback, retenção/anonimização controlada. |
| Avisos | Salvar e editar rascunho incompleto, validar formato e consistência dos campos informados e confirmar que o rascunho fica oculto dos alunos. Recusar publicação com campo obrigatório ausente ou público inválido e manter o rascunho. Publicar após completar dados válidos e verificar público, visibilidade e preservação do histórico. |
| Infraestrutura | Flyway em banco legado sanitizado, backup-restauração, índices parciais, deadlocks e reprocessamento idempotente. |

**Aceites adicionais da v1.2.** Cobrir cadastro administrativo sem senha e tentativa de uso do fluxo direto, preservação da identidade durante reemissão e distinção entre expiradas e elegíveis, expiração no instante exato, perda de elegibilidade de motorista e consulta da publicação desatualizada, divergência de ponto na reiteração, histórico por titular, indícios de duplicidade sem rejeição automática, fila/anulação/recálculo futuro, independência dos estados da conta, rascunho e público do aviso, limites distribuídos com `429`/`Retry-After`, contrato `ProblemDetail`, compatibilidade JSON e minimização da auditoria. Para migrations, validar transformação de legados inequívocos, casos encaminhados à revisão, compatibilidade em expansão/migração/contração e recuperação.

### 23.3 Testes de relógio e concorrência
Injetar `Clock.fixed` em testes de fronteira e `ZoneId.of("America/Maceio")`; evitar `Thread.sleep` para testes de horário. Testar as duas ordens possíveis de commit das operações conflitantes: alteração de ponto vs fechamento, calendário vs reserva, suspensão vs reserva, publicação vs nova reserva, decisão dupla, refresh token simultâneo. Sincronizar threads com barreiras e assertivas no banco real.

### 23.4 Critérios de aceite de entrega
**Critério de conclusão obrigatório (Definition of Done):** cada funcionalidade criada ou alterada apresenta testes automatizados identificáveis e rastreados à regra/critério de aceitação que verifica; todos os testes pertinentes passam, a suíte existente continua aprovada e a execução é evidenciada no pull request ou registro de entrega. Mudanças em regras existentes devem adaptar os testes correspondentes e acrescentar regressão para defeitos corrigidos. Se os testes necessários não forem implementados, estiverem desabilitados sem justificativa ou falharem, **a funcionalidade permanece incompleta, independentemente do código executar manualmente**.

**Checklist por entrega:** (1) requisito/IDs e cenários de aceite identificados; (2) testes unitários de Service/regra conforme pertinência; (3) testes de integração e segurança quando a mudança envolver API, persistência, concorrência ou autenticação; (4) cenários positivos, negativos e limites; (5) resultados de execução registrados; (6) revisão dos testes e da implementação no pull request; (7) pipeline automatizado executando os testes em todo PR, com integração bloqueada em caso de falha, quando o CI estiver configurado.

Além disso: sem falhas no build; migration reproduzível em banco limpo e cópia de legado; OpenAPI coerente com DTOs; nenhuma rota insegura; auditoria íntegra; ausência de senhas/tokens em logs; testes de restauração e operação de tarefas automáticas; revisão manual dos cenários de tela/tempo. Não usar “número de testes passou” como substituto de cobertura dos invariantes. A exigência é cobertura dos comportamentos relevantes, não um percentual numérico arbitrário.

## 24. Rastreabilidade e plano de implementação

### 24.1 Índice de grupos aprovados
| Grupo | Conteúdo principal | Seções de implementação |
|---|---|---|
| `RES-001..008` | Janela, idempotência, unicidade, snapshot, cancelamento | 7, 16–19, 23 |
| `SUS-001..008` | Advertências, dias efetivos, aplicação, anulação/revisão | 8–9, 17–18, 23 |
| `USR-001..008` | Desativação, perfil, sessões, alterações administrativas | 5, 13, 20 |
| `SEC-001..008` | JWT, refresh, revogação, autorização, HTTP | 13, 19, 23 |
| `MOD-001..008` | UUID, tempo, versões, Flyway, LAZY, DTOs | 2–3, 15–16, 22 |
| `ENT-001..016` | Entidades originais e vínculos, histórico | 5–8, 15–16 |
| `NEW-001..016` | Novas estruturas: sessão, tokens, calendário, distribuição, prontidão, avisos | 9–16 |
| `DB-001..032` | Tabelas, atributos, índices, FK, CHECK, evento e outbox | 15–16, 22 |
| `INV-001..008` | Atomicidade, concurrency, idempotência, PostgreSQL | 18, 23 |
| `EDGE-001..008` | Recuperação e situações excepcionais | 8, 14, 18, 21 |
| `GAP-001..008` | Integridade relacional, estados, permissão, tempo | 2–5, 17–18 |
| `GAP-009..016` | Alterações administrativas e efeitos entre módulos | 5–12, 18 |
| `GAP-017..024` | Segurança, migração, privacidade, backup, monitoramento | 13–14, 20–23 |
| `GAP-025..032` | Fechamento, distribuição desatualizada, retorno e races | 6–11, 18, 23 |
| Complementos finais | Limite operacional sem Viagem; aviso ao aluno; motorista desativado; bootstrap ADMIN | 5, 8, 10, 13 |

### 24.2 Sequência de implementação recomendada
**Fase 0 — auditoria e baseline:** usar a revisão identificada no cabeçalho e a matriz do §24.5. Revalidar código, migrations e testes na revisão futura de cada entrega, documentar divergências e planejar migração preservando os dados.

**Fase 1 — fundações:** migrations Flyway, schema/constraints, Clock/ZoneId, DTOs, tratamento de exceções, auditoria append-only, segurança básica/roles, bootstrap ADMIN.  
**Fase 2 — identidade:** perfis, cadastros, ativação/recuperação e troca de e-mail, sessões JWT/refresh, revogações e outbox.  
**Fase 3 — transporte:** calendário, reservas, fechamento/cancelamento automático, comprovantes, histórico e testes PostgreSQL de concorrência.  
**Fase 4 — disciplina:** solicitações de advertência, consumo e suspensão, filas, recálculos e anulações.  
**Fase 5 — operação:** distribuição publicada versionada, prontidão e listas de motoristas, avisos administrativos.  
**Fase 6 — produção e integração:** contratos REST/OpenAPI, testes end-to-end com front-end, segurança, backups, alertas, migração ensaiada e treinamento.

**Toda tarefa de implementação deve contemplar código de produção e testes automatizados correspondentes no mesmo escopo de entrega**, ainda que sejam organizados em commits ou arquivos separados. Cada entrega deve conter: descrição objetiva da regra, ID de rastreabilidade, migrations quando aplicável, API/DTO, validações de Service, restrições de banco, **testes automatizados novos ou atualizados**, cenários positivos/negativos relevantes e **evidência da suíte aprovada**. Correções devem incluir teste de regressão apropriado. Trabalhar em mudanças incrementais revisáveis; nenhum integrante deve reinterpretar sozinho uma decisão aprovada.

**Política de pull requests:** todo PR que cria, corrige ou altera funcionalidade deve incluir seus testes correspondentes ou justificar tecnicamente por que a alteração não possui comportamento testável próprio (por exemplo, ajuste exclusivamente editorial). A revisão verifica a pertinência e a qualidade dos testes, não só a contagem. O CI deve executar a suíte a cada PR e impedir merge enquanto houver testes falhando ou verificações obrigatórias pendentes. Não aceitar implementação “testes depois” como funcionalidade concluída. Prompts ao Codex e tarefas delegadas à equipe devem explicitar essa regra em seus critérios de aceite.

### 24.3 Pendências estritamente técnicas antes do deploy
- Levantar **código e schema atuais**; reconciliar nomes reais, enums e contratos sem perder dados.
- Fixar formato exato de JSON/DTO, campos obrigatórios por operação, endpoints, política de paginação e mensagens de erro, preservando as regras.
- Definir horários concretos de execução dos jobs e tolerância a atraso com idempotência; **regra de corte continua no instante de negócio**, independente da execução do job.
- Definir valores operacionais de backup, retenção, retry/outbox, rate limiting e alertas; são parâmetros de ambiente, não autorização para violar invariantes.
- Validar em ambiente de testes a semântica de nome normalizado, tratamento de acentos e índices de unicidade.
- Revisar política de privacidade e bases legais com responsável competente antes de uso real.
- Distinguir nitidamente “última publicação histórica” de “responsável operacional atual” em telas e APIs.

### 24.4 Política de mudanças
Proposta de mudança posterior: registrar identificador, razão, impacto, riscos, migração, testes e aprovação antes de alterar regra. O histórico de decisões não é apagado. Toda alteração de API com impacto em clientes deve ser coordenada com os dois front-ends web e o aplicativo móvel.

---

### 24.5 Matriz de rastreabilidade da v1.2

A matriz usa a revisão indicada no cabeçalho. Os testes citados foram localizados por inspeção estática. A execução da suíte e das migrations não integra esta auditoria. As referências `V1_n` apontam para `src/main/resources/db/migration/`. Os símbolos Java apontam para `src/main/java/` ou `src/test/java/`. Abreviações como RES e SUS remetem aos grupos de IDs do §24.1. Onde o agrupamento é amplo, o estado se aplica ao comportamento descrito na linha.

**Estados.** Cada classificação se aplica ao comportamento delimitado na linha. As divergências constam nas evidências e lacunas.

- **IMPLEMENTADO** — código, persistência e testes existentes sustentam o comportamento no escopo indicado, conforme aplicável.
- **PARCIALMENTE IMPLEMENTADO** — parte do fluxo existe, com lacunas ou divergências em relação ao requisito.
- **NÃO IMPLEMENTADO** — o comportamento exigido está ausente, ainda que exista infraestrutura relacionada.
- **NÃO VERIFICADO** — evidência insuficiente para concluir, inclusive em aceites operacionais ou de interface.

#### Decisões aprovadas

| Decisão | Seções | IDs legados relacionados | Requisito aprovado | Estado | Evidência no checkout | Comportamento atual ou lacuna |
|---|---|---|---|---|---|---|
| DEC-001 | 5, 13–14, 19 | USR, SEC | Ativação para todas as contas administrativas | PARCIALMENTE IMPLEMENTADO | UsuarioController, AcaoContaController, GestaoUsuariosService e AcaoContaService. V1_9 e V1_13. AcaoContaIntegrationTest e BootstrapAdminIntegrationTest. | O fluxo pelo titular existe. POST /api/usuarios ainda permite criação direta com senha. |
| DEC-002 | 5, 14, 20 | USR, SEC, NEW | Alteração de e-mail pelo titular, confirmação e auditoria | PARCIALMENTE IMPLEMENTADO | AcaoContaService.solicitarAlteracaoEmail e confirmarEmail. V1_9. AcaoContaIntegrationTest.preservaEmailAteConfirmacaoERevogaPedidoSubstituido. | Mantém o endereço anterior e audita a confirmação. O serviço não registra um evento de auditoria para a solicitação. |
| DEC-003 | 4, 10, 17 | ROT, GAP-011, GAP-032 | Elegibilidade do motorista em todo o ciclo | PARCIALMENTE IMPLEMENTADO | DistribuicaoTransporteService, Usuario.podeAutenticar e V1_5. DistribuicaoTransporteServiceTest, DistribuicaoTransporteIntegrationTest e DistribuicaoTransporteHttpIntegrationTest. | A escrita verifica a elegibilidade e a desativação invalida a publicação. O ALUNO reavalia também bloqueio, habilitação e ativação na leitura. A revisão operacional usada por ADMIN/MOTORISTA não captura toda perda de elegibilidade. |
| DEC-004 | 10, 19 | ROT, GAP-026–028, GAP-032 | Consulta da última publicação desatualizada | IMPLEMENTADO | DistribuicaoAlunoController, DistribuicaoTransporteService.consultarParaAluno e V1_5. DistribuicaoAlunoControllerTest, DistribuicaoAlunoSecurityTest e DistribuicaoTransporteIntegrationTest. | O backend usa titularidade, data do servidor e faculdade do snapshot. Atribuição histórica, quando disponível, fica separada da indicação atual e vem com aviso de pendência. Apresentação do aviso nas telas: NÃO VERIFICADO. |
| DEC-005 | 7, 18–19, 21 | RES, INV | Repetição da criação compara ponto | PARCIALMENTE IMPLEMENTADO | ReservaService.reservarProximaDataDisponivel. V1_5. ReservaAdequacaoIntegrationTest. | O serviço devolve confirmada mesmo com outro ponto explícito. Falta 409. |
| DEC-006 | 14, 17 | NEW, EDGE-002 | Recuperação em 30 dias, três reemissões, identidade reservada | IMPLEMENTADO | SolicitacaoCadastroService, SolicitacaoCadastroRepository, V1_3 e V1_11. SolicitacaoCadastroExpiracaoReemissaoIntegrationTest. | O vencimento do código em 24h mantém a pendência e a identidade reservada. A reemissão invalida o código anterior, tem limite de três e preserva a expiração definitiva em 30 dias. Os testes cobrem as fronteiras e a reemissão concorrente. |
| DEC-007 | 14, 17, 19 | NEW, EDGE-002 | Exclusão de expiradas da fila e histórico efetivo | PARCIALMENTE IMPLEMENTADO | SolicitacaoCadastroService.consultarFila e aprovar. V1_3 e V1_11. SolicitacaoCadastroIntegrationTest e SolicitacaoCadastroExpiracaoReemissaoIntegrationTest. | A aprovação exige e-mail verificado. Operações específicas persistem a expiração definitiva. A consulta filtra pelo estado persistido e não exclui ou projeta como EXPIRADA uma pendência cujo prazo já terminou antes da transição. |
| DEC-008 | 8, 17–18 | SUS, INV | Fila de suspensões sem sobreposição | PARCIALMENTE IMPLEMENTADO | SuspensaoService.definirDuracao. V1_1. SuspensaoIntegrationTest.deveRejeitarDuracaoInvalidaEImpedirSobreposicaoMantendoPendencia. | Sobreposição gera conflito, sem enfileiramento. |
| DEC-009 | 8, 19–20 | SUS, EDGE-003/004 | Revisão e anulação auditadas | NÃO IMPLEMENTADO | SuspensaoController e SuspensaoService. V1_1. SuspensaoIntegrationTest cobre aplicação. | Faltam operações de revisão e anulação e sua trilha. |
| DEC-010 | 5, 16 | USR, ENT | Campo único de endereço em texto livre | IMPLEMENTADO | Usuario, DTOs de usuário e V1_0. PersistenciaAlunoIntegrationTest e GestaoUsuariosIntegrationTest. | O modelo mantém um campo em texto livre. `GestaoUsuariosIntegrationTest` verifica sua atualização na autoedição. |
| DEC-011 | 2, 16, 22 | MOD, DB | Padronização temporal gradual | PARCIALMENTE IMPLEMENTADO | V1_0, V1_7 e RelogioConfig. RegrasTemporaisReservaTest e FlywayMigrationIntegrationTest. | Há fuso de negócio e tipos mistos. Inventário e conversão gradual ainda requerem validação. |
| DEC-012 | 13, 19, 21 | SEC | Contrato REST uniforme e compatível | PARCIALMENTE IMPLEMENTADO | GlobalExceptionHandler e CorsConfig. GlobalExceptionHandlerMockMvcTest e JwtSecurityTest. | Envelope atual existe. Falta adoção do contrato alvo e migração de consumidores. |
| DEC-013 | 13, 21, 23 | SEC | Limites configuráveis no backend e proxy | PARCIALMENTE IMPLEMENTADO | AcaoContaService.solicitarRecuperacao e V1_9. AcaoContaIntegrationTest. | Há limitação específica em recuperação. Falta cobertura geral com 429 e proxy. |
| DEC-014 | 22–24 | MOD, GAP-019/020 | Checklist de preparação para produção | PARCIALMENTE IMPLEMENTADO | [CI.md](../CI.md), [backend-ci.yml](../../.github/workflows/backend-ci.yml) e runbooks de Flyway. FlywayMigrationIntegrationTest. | Há procedimentos e testes. Falta aceite operacional consolidado. |
| DEC-015 | 8, 17–18 | SUS | Ordem cronológica de aplicação | NÃO IMPLEMENTADO | SuspensaoService e V1_1. SuspensaoIntegrationTest cobre períodos isolados. | Falta programar a sequência automaticamente. |
| DEC-016 | 8–9, 18 | SUS, EDGE-003 | Recálculo futuro após anulação | NÃO IMPLEMENTADO | SuspensaoService e V1_1. SuspensaoIntegrationTest não demonstra recálculo por anulação. | A anulação e a antecipação ainda precisam ser entregues. |
| DEC-017 | 8, 17, 20 | SUS, GAP-001, EDGE-004 | Manter advertências e decidir reutilização separadamente | NÃO IMPLEMENTADO | Advertencia.suspensao e V1_1. SuspensaoIntegrationTest demonstra consumo inicial. | Falta fluxo de decisão e auditoria após anulação. |
| DEC-018 | 8–9, 18 | SUS-008, GAP-013 | Recalcular apenas períodos futuros ao alterar calendário | PARCIALMENTE IMPLEMENTADO | DataSemFuncionamentoService.cadastrar e reativar, DataSemFuncionamentoRepository e V1_14. DataSemFuncionamentoServiceTest e CalendarioPostgresIntegrationTest. | O bloqueio estende períodos afetados e rejeita sobreposição. A reativação sai do conjunto de bloqueios ativos usado nos cálculos, mas não recalcula períodos de suspensão já definidos. |
| DEC-019 | 13–14, 23 | SEC, EDGE-002 | Vencimento exclusivo | PARCIALMENTE IMPLEMENTADO | AcaoContaService, SolicitacaoCadastroService, AutenticacaoService. V1_7, V1_9 e V1_11. AcaoContaIntegrationTest e SolicitacaoCadastroExpiracaoReemissaoIntegrationTest. | Há guardas de expiração. A fronteira precisa de evidência por finalidade e tipo de token. |
| DEC-020 | 13, 21, 23 | SEC | Configuração dos limites por rota, IP e identificador | PARCIALMENTE IMPLEMENTADO | AcaoContaService, V1_9 e AcaoContaIntegrationTest. | A recuperação oferece base parcial. Falta política transversal configurável no backend e proxy. |
| DEC-021 | 19, 21 | SEC | Uniformizar código, mensagem, detalhes e identificação | PARCIALMENTE IMPLEMENTADO | ErroApiResponse e GlobalExceptionHandler. GlobalExceptionHandlerMockMvcTest. | Envelope legado implementado. A transição para o contrato aprovado permanece pendente. |
| DEC-022 | 8, 17–18 | SUS, INV | Desempate por UUID | NÃO IMPLEMENTADO | SuspensaoService e SuspensaoRepository. V1_1. SuspensaoIntegrationTest. | Ordenação de consultas não agenda a fila. |
| DEC-023 | 8, 17 | SUS | Início no próximo dia efetivo e preservação do dia atual, para aplicação sem suspensão anterior na fila | IMPLEMENTADO | RegrasTemporaisSuspensao e SuspensaoService.definirDuracao. V1_1. SuspensaoIntegrationTest.terceiraAprovacaoVinculaAdvertenciasSemCancelarEDecisaoPreservaReservasDoDia. | O teste verifica início e preservação da reserva do dia nessa aplicação. O encadeamento é rastreado em DEC-015. |
| DEC-024 | 8, 18 | INV, SUS | Serializar alterações da fila por aluno | PARCIALMENTE IMPLEMENTADO | SuspensaoService.definirDuracao e UsuarioRepository.findByIdParaCriarReserva. SuspensaoIntegrationTest.deveAplicarUmaUnicaVezComDuasDecisoesSimultaneas. | Há lock por aluno na aplicação. Faltam as demais operações da fila. |
| DEC-025 | 8, 17–18 | SUS, EDGE-003 | Anular em andamento com efeito no próximo dia efetivo | NÃO IMPLEMENTADO | SuspensaoController e SuspensaoService. V1_1. SuspensaoIntegrationTest cobre aplicação. | Falta transição auditada de anulação em andamento. |
| DEC-026 | 8–9, 18 | SUS, EDGE-003 | Antecipar suspensões seguintes | NÃO IMPLEMENTADO | SuspensaoService e V1_1. SuspensaoIntegrationTest cobre rejeição de sobreposição. | Falta recálculo automático após anulação. |
| DEC-027 | 8, 20 | SUS, EDGE-003 | Anular suspensão futura e preservar estado anterior | NÃO IMPLEMENTADO | SuspensaoController, SuspensaoService e V1_1. SuspensaoIntegrationTest cobre aplicação. | Faltam ação futura, auditoria e recálculo. |
| DEC-028 | 13, 19, 23 | SEC | Login com cinco falhas por CPF em 15 minutos | NÃO IMPLEMENTADO | AuthController.login e AutenticacaoService. JwtSecurityTest e JwtPostgresIntegrationTest. | Falta o limite aprovado e o complemento configurável por IP. |
| DEC-029 | 13–14, 23 | SEC, NEW | Cadastro com 20 solicitações por IP em 15 minutos | PARCIALMENTE IMPLEMENTADO | SolicitacaoCadastroController e SolicitacaoCadastroService. V1_3 e V1_11. SolicitacaoCadastroExpiracaoReemissaoIntegrationTest. | Existe teto de reemissões e controle de identidade. Falta limite por IP e cobertura da política completa. |
| DEC-030 | 13, 19, 21 | SEC | 429 com Retry-After e resposta neutra | NÃO IMPLEMENTADO | AcaoContaController e GlobalExceptionHandler. AcaoContaIntegrationTest. | Recuperação limitada usa 202 neutro. Falta resposta aprovada para o limite. |
| DEC-031 | 13, 18, 22 | SEC, INV | Contadores centralizados, atômicos e com expiração | PARCIALMENTE IMPLEMENTADO | AcaoContaService e tentativas_recuperacao_conta em V1_9. AcaoContaIntegrationTest. | Há armazenamento PostgreSQL para recuperação. Falta política centralizada transversal e comprovação de expiração automática. |
| DEC-032 | 13, 21, 23 | SEC | Liberação automática após restrição | PARCIALMENTE IMPLEMENTADO | AcaoContaService e V1_9. AcaoContaIntegrationTest. | A janela de recuperação é temporal. Falta demonstrar liberação em todas as rotas protegidas. |
| DEC-033 | 19, 21 | SEC | ProblemDetail conforme RFC 9457 | PARCIALMENTE IMPLEMENTADO | ErroApiResponse, GlobalExceptionHandler e tratamentos locais de ReservaController, CursoController e DataSemFuncionamentoController. GlobalExceptionHandlerMockMvcTest. | O envelope próprio convive com ProblemDetail em algumas rotas. Falta adoção uniforme do contrato aprovado. |
| DEC-034 | 19, 21 | SEC | Lista de campos inválidos e mensagens seguras no envelope atual | IMPLEMENTADO | DetalheErroCampo e GlobalExceptionHandler. GlobalExceptionHandlerMockMvcTest. | Há lista estruturada com campo e mensagem. Integração com ProblemDetail é rastreada em DEC-033. |
| DEC-035 | 19, 21 | SEC, RES | Códigos de negócio estáveis e específicos | PARCIALMENTE IMPLEMENTADO | GlobalExceptionHandler e RegraNegocioException. GlobalExceptionHandlerMockMvcTest. | Códigos genéricos já são estáveis. Falta granularidade para as condições de negócio aprovadas. |
| DEC-036 | 19–21 | SEC, GAP-024 | Correlação segura na resposta e logs | PARCIALMENTE IMPLEMENTADO | GlobalExceptionHandler, ErroApiResponse e CorsConfig. GlobalExceptionHandlerMockMvcTest. | Há correlação no envelope e em rotas específicas. Falta evidência transversal de propagação e logging. |
| DEC-037 | 19, 22–23 | SEC, MOD | Migração gradual dos consumidores de erro | NÃO IMPLEMENTADO | GlobalExceptionHandler e [coleção Postman](postman/docker-compose.postman_collection.json). | Falta inventário de consumidores e evidência de transição ao contrato novo. |
| DEC-038 | 16, 22 | MOD, DB, GAP-020 | Cadeia incremental de migrations Flyway no checkout auditado | IMPLEMENTADO | Cadeia V1_0 a V1_14 e configuração Flyway. FlywayMigrationIntegrationTest. | Há teste de migração em banco vazio, validação Hibernate e segundo boot. Preservar migrations aplicadas é obrigação permanente. O aceite no banco existente tem linha própria. |
| DEC-039 | 16, 22 | MOD, DB, GAP-020 | Tratar legado com transformação inequívoca | PARCIALMENTE IMPLEMENTADO | V1_1, V1_4, V1_12 e scripts/migracao-v1-1. SuspensaoIntegrationTest e SolicitacaoCadastroIntegrationTest. | Há tratamento específico e dados legados mantidos nulos. Falta inventário e aceite das ambiguidades do banco da equipe. |
| DEC-040 | 2, 16, 22 | MOD, DB | Inventário temporal e conversão segura | NÃO IMPLEMENTADO | V1_0 e V1_7 expõem tipos mistos. RegrasTemporaisReservaTest cobre o fuso do domínio. | Falta inventário por campo e validação de conversão gradual. |
| DEC-041 | 19, 22 | MOD, INV | Expansão, migração e contração | NÃO VERIFICADO | V1_12 expande o cadastro. SolicitacaoCadastroIntegrationTest cobre dados legados incompletos. | Comprovação da estratégia requer mapa de consumidores e evidência por mudança. |
| DEC-042 | 22–24 | MOD, INV-008, GAP-019/020 | Backup, ensaio, testes, verificação e recuperação | NÃO VERIFICADO | Runbooks de Flyway, scripts/migracao-v1-1 e FlywayMigrationIntegrationTest. | Ensaio sintético documentado. Falta evidência vinculada ao ambiente existente. |
| DEC-043 | 7, 17, 19 | RES | Painel distingue confirmada, cancelada e ausência | PARCIALMENTE IMPLEMENTADO | ReservaService.consultarPainel e PainelReservasAlunoResponse. ReservaIntegrationTest.deveExcluirCanceladasDeAmbasPosicoesSemModificarHistorico. | Confirmadas aparecem, mas o painel usa ausência também para canceladas. |
| DEC-044 | 7, 19–20 | RES, GAP-029 | Histórico próprio com eventos por reserva | PARCIALMENTE IMPLEMENTADO | ReservaController, ReservaService.consultarHistorico e EventoReservaService. V1_0 e V1_5. ReservaIntegrationTest e EventoReservaIntegrationTest. | Histórico paginado e eventos persistidos existem. O serviço já permite a leitura autorizada dos eventos. Falta expô-la via HTTP ao aluno. |
| DEC-045 | 8, 19, 23 | SUS, EDGE-005 | Sinalizar possíveis advertências duplicadas | NÃO IMPLEMENTADO | SolicitacaoAdvertenciaService, AnaliseSolicitacaoAdvertenciaService e V1_4. SolicitacaoAdvertenciaIntegrationTest. | Há aluno, data e descrição. Falta detecção de semelhança e sinalização ao ADMIN. |
| DEC-046 | 4–5, 7–8, 13 | USR, SEC, SUS, GAP-015 | Separar desativação, bloqueio e suspensão | PARCIALMENTE IMPLEMENTADO | GestaoUsuariosService, AutenticacaoService, SuspensaoService e CorsConfig. V1_6 e V1_7. GestaoUsuariosIntegrationTest, JwtPostgresIntegrationTest e SuspensaoIntegrationTest. | A V1_7 revoga sessões se o usuário ficar bloqueado. `JwtPostgresIntegrationTest.desativacaoEReativacaoNaoRestauramSessoesEBloqueioImpedeAcesso` cobre bloqueio de acesso e reativação após desativação. Faltam a consulta de suspensão pelo aluno e evidência integrada de desbloqueio sem restauração de sessão e da preservação de reservas confirmadas no bloqueio. |
| DEC-047 | 12, 17, 19 | NEW, GAP-014 | Rascunho incompleto com validação dos dados informados e publicação completa com público preservado | PARCIALMENTE IMPLEMENTADO | AvisoAdministrativoService.publicar e editar, AvisoAdministrativoController e V1_0. AvisoAdministrativoIntegrationTest. | Publicação direta e alteração de público após publicação. Faltam salvamento e edição de rascunhos incompletos, validação na transição para publicado e garantia do público fixado. |
| DEC-048 | 14, 19–20 | SEC, GAP-017/018 | Código de cadastro no corpo JSON | PARCIALMENTE IMPLEMENTADO | SolicitacaoCadastroController.verificarEmail usa RequestParam. SolicitacaoCadastroIntegrationTest e CadastroPublicoPrimeiraReservaIntegrationTest. | A verificação inicial recebe o token na URL. A reemissão e as confirmações de ações de conta já usam JSON. Faltam a migração aprovada e evidência de ausência do código em logs e telemetria. |
| DEC-049 | 14, 20–21 | GAP-007/017/021/023 | Auditoria com minimização de dados | PARCIALMENTE IMPLEMENTADO | EventoReservaService, AuditoriaAdministrativaService e GlobalExceptionHandler. V1_2 e V1_5. AuditoriaAdministrativaIntegrationTest e AcaoContaIntegrationTest. | Há eventos protegidos e testes específicos de sigilo. Falta comprovação transversal dos campos, do resultado e da minimização. |

#### Requisitos da v1.1 preservados

| IDs legados | Seções | Decisões relacionadas | Requisito preservado | Estado | Evidência e alcance |
|---|---|---|---|---|---|
| MOD-001..008, DB-001..032 | 2, 15–18, 22 | DEC-011, DEC-038–DEC-042 | Plataforma, schema, tipos, FKs e constraints | PARCIALMENTE IMPLEMENTADO | pom.xml, entidades JPA, V1_0 a V1_14 e FlywayMigrationIntegrationTest. Convenções legadas e proteção de históricos ainda heterogêneas. |
| USR-001..008, ENT-001..008, GAP-015/016 | 4–5, 13–14 | DEC-001, DEC-002, DEC-010, DEC-046 | Cadastro, gestão de conta, perfil e barreiras administrativas | PARCIALMENTE IMPLEMENTADO | GestaoUsuariosService, PerfilAlunoService, V1_6 a V1_9 e GestaoUsuariosIntegrationTest. Ver matriz DEC e cobertura de todas as transições e concorrência. |
| GAP-005, GAP-009/010/012 | 5–7 | DEC-005, DEC-010 | Catálogo ativo e preservação de snapshots | IMPLEMENTADO | ReservaService.construirReservaComSnapshot, CatalogoAcademicoCadastro.validarOfertaAtiva e ReservaAdequacaoIntegrationTest. A criação relê o vínculo sob lock e exige oferta, curso e faculdade ativos. Os testes cobrem rejeição de vínculo inativo e preservação dos snapshots. |
| GAP-003/005 | 6, 19 | — | Integridade e catálogo ativo para alunos/cadastro | PARCIALMENTE IMPLEMENTADO | CursoController, FaculdadeController, CursoOfertadoController, PontoEmbarqueController e seus serviços. CatalogoController, CatalogoService, CorsConfig e V1_0. CursoIntegrationTest, CatalogoIntegrationTest e CatalogoPermissoesTest. Gestão ADMIN com desativação lógica e listagens paginadas. Faculdade, oferta e ponto têm reativação. A leitura filtra ofertas, cursos, faculdades e pontos inativos. O cadastro público exige ponto ativo, mas a API disponibiliza a listagem de pontos somente para ALUNO autenticado. |
| RES-001..008, GAP-031 | 3, 7, 16–19 | DEC-005, DEC-043, DEC-044 | Janela de reserva, índice parcial, titularidade e cancelamento pelo aluno | IMPLEMENTADO | RegrasTemporaisReserva, ReservaController e ReservaService. V1_5. ReservaIntegrationTest e ReservaAdequacaoIntegrationTest. Os testes cobrem a janela de criação, unicidade parcial e cancelamento pelo aluno. A idempotência por ponto, o painel e os eventos do histórico têm linhas próprias. O recálculo com alteração concorrente do calendário é tratado nos §§9 e 23. |
| GAP-025, GAP-031 | 6–7, 23 | DEC-005 | Regularizar ponto inativo antes do corte e fechar uma vez | PARCIALMENTE IMPLEMENTADO | FechamentoReservasPontoInativo, ReservaService e EventoReservaIntegrationTest.deveRecuperarFechamentoAtrasadoAposViradaDeDataPreservandoRegularizadasEIdempotencia. Job e recuperação existem. Verificar experiência de alerta ao aluno. |
| SUS-001..008, ENT-009..016, GAP-001, EDGE-005 | 8, 17–18 | DEC-008, DEC-009, DEC-015–DEC-018, DEC-022–DEC-027, DEC-045 | Relato datado, decisão única, pendência após três aprovações e escolha administrativa de duração | IMPLEMENTADO | AnaliseSolicitacaoAdvertenciaService e SuspensaoService. V1_1 e V1_4. SolicitacaoAdvertenciaIntegrationTest e SuspensaoIntegrationTest. Os testes cobrem a decisão concorrente, a vinculação das três advertências e a aplicação com duração administrativa em período sem sobreposição. Fila, revisão, duplicidade e autoatendimento têm escopo separado. |
| SUS-001..008, GAP-015 | 8, 19 | DEC-046 | Consulta da suspensão pelo aluno | NÃO IMPLEMENTADO | SuspensaoController e CorsConfig restringem consultas a ADMIN. SuspensaoIntegrationTest cobre consulta administrativa. |
| SUS-008, GAP-013, INV-004 | 7–9, 18 | DEC-018 | Bloqueio de data e reativação auditável sem restauração | IMPLEMENTADO | DataSemFuncionamentoService, DataSemFuncionamentoController, DataSemFuncionamento, HistoricoDataSemFuncionamento e V1_14. DataSemFuncionamentoServiceTest, DataSemFuncionamentoControllerTest e FlywayMigrationIntegrationTest. Bloqueio cancela confirmadas da data, reativação preserva registro e eventos sem restaurar reservas, e rebloqueio reutiliza o ID. Há testes de concorrência e rollback. O recálculo de suspensões é tratado na linha DEC-018. |
| RES-006, GAP-029 | 4, 7, 10 | DEC-003, DEC-044 | Listas de ida por snapshot, só confirmadas | IMPLEMENTADO | MotoristaReservasController e ConsultaReservasMotoristaService. ListasOperacionaisMotoristaIntegrationTest cobre filtros, paginação, agrupamento por snapshot após troca de faculdade, grupo desconhecido e exclusão de canceladas. O escopo se limita às listas de ida. |
| ROT-005..010, NEW-009..016, GAP-011/026–028/032, EDGE-006 | 10, 17–19 | DEC-003, DEC-004 | Rascunho compartilhado, publicação, reabertura e consultas operacionais | IMPLEMENTADO | DistribuicaoTransporteController, AdminDistribuicaoTransporteController e DistribuicaoTransporteService. V1_5, DistribuicaoTransporteControllerMockMvcTest, DistribuicaoTransporteHttpIntegrationTest e DistribuicaoTransporteIntegrationTest. MOTORISTA cria e edita rascunho, transfere atribuições, publica com cobertura das confirmadas e reabre sob controle de versão na janela operacional. ADMIN e MOTORISTA consultam o estado da data e o histórico paginado. ADMIN tem acesso somente de leitura. Os testes cobrem conflitos concorrentes e preservação da publicação imutável na reabertura. Elegibilidade transversal em DEC-003 e consulta ALUNO em DEC-004. |
| RET-001/002, GAP-029/030 | 11, 17, 19 | — | Prontidão e listas de retorno | NÃO IMPLEMENTADO | Reserva, ReservaController, MotoristaReservasController e migrations auditadas. ListasOperacionaisMotoristaIntegrationTest cobre ida. Falta fluxo de prontidão e testes correspondentes. |
| GAP-014, NEW-009..016 | 12, 17, 19 | DEC-047 | Publicação, visibilidade, leitura e histórico de avisos | PARCIALMENTE IMPLEMENTADO | AvisoAdministrativoService e V1_0. AvisoAdministrativoIntegrationTest cobre leitura e versões. Há publicação direta, leitura idempotente, consulta por faculdade atual, expiração, edição versionada e arquivamento. A edição permite mudar o público. Faltam rascunhos e CHECK físico de segmentação (DEC-047). |
| SEC-001..008, GAP-006 | 4, 13, 19 | DEC-013, DEC-019–DEC-021, DEC-028–DEC-036, DEC-046 | Validação de JWT, rotação de refresh, revogação de sessões e autorização por papel e titularidade | IMPLEMENTADO | AuthController, AutenticacaoService e CorsConfig. V1_6 a V1_9. JwtSecurityTest e JwtPostgresIntegrationTest. Access token HS256 de 900 segundos, sessão com limite absoluto de 168 horas, rotação do refresh, revogação por replay e revalidação por requisição. Os testes também cobrem logout e restrições de sessão com troca obrigatória. A limitação geral, o novo contrato de erros e os efeitos completos de DEC-046 têm linhas próprias. |
| USR-001..008, Complementos finais | 5, 13 | DEC-001 | Bootstrap técnico do primeiro ADMIN com auditoria e troca obrigatória da senha inicial | IMPLEMENTADO | BootstrapAdminService, BootstrapAdminRunner e V1_8. BootstrapAdminIntegrationTest cobre criação com BCrypt e auditoria, troca obrigatória e uso concorrente. A evidência se limita ao bootstrap técnico. |
| NEW-001..008, GAP-018, EDGE-001/002 | 14, 18, 21 | DEC-006, DEC-019, DEC-048 | Outbox cifrada, retentativas e recuperação | PARCIALMENTE IMPLEMENTADO | EmailOutboxWorker e EmailOutboxSmtp. V1_3 e V1_10. AcaoContaIntegrationTest e SolicitacaoCadastroIntegrationTest. Há recuperação interrompida e limpeza terminal. Reprocessamento controlado e aceite SMTP dependem de evidência adicional. |
| NEW-001..008, USR-001..008 | 5, 14 | DEC-006, DEC-007, DEC-048 | Cadastro público aprovado após verificação, com perfil acadêmico e primeira reserva | IMPLEMENTADO | SolicitacaoCadastroService, V1_12 e CadastroPublicoPrimeiraReservaIntegrationTest. O teste percorre verificação por e-mail, aprovação, autenticação e primeira reserva com perfil acadêmico. Expiração, histórico de expiradas e transporte do código no corpo JSON têm linhas independentes. |
| GAP-007/017/021–023, INV-001..008 | 18, 20 | DEC-036, DEC-049 | Histórico imutável, auditoria causal e privacidade | PARCIALMENTE IMPLEMENTADO | EventoReservaService e AuditoriaAdministrativaService. V1_2 e V1_5. EventoReservaIntegrationTest e AuditoriaAdministrativaIntegrationTest. Há proteção de parte das trilhas. Cancelamentos por calendário e por extensão de suspensão decorrente de bloqueio têm origem SISTEMA e ADMIN associado. Cancelamentos por desativação e por aplicação direta de suspensão com ADMIN ainda usam origem USUARIO. |
| GAP-019/024, EDGE-007/008 | 20–22 | DEC-014, DEC-042, DEC-049 | Retenção, observabilidade, recuperação e restauração | NÃO VERIFICADO | Runbooks, backend-ci.yml e testes Flyway. Falta evidência operacional de métricas, alertas, expurgo, recuperação de lotes e restauração no ambiente da equipe. |
| INV-008, GAP-020 | 22–24 | DEC-014, DEC-038, DEC-042 | Testes automatizados e evidência por revisão | PARCIALMENTE IMPLEMENTADO | [CI.md](../CI.md), [backend-ci.yml](../../.github/workflows/backend-ci.yml) e suíte JUnit/Mockito/MockMvc/Testcontainers. Workflow configurado. Execução na revisão auditada e proteção obrigatória de merge não comprovadas aqui. |

A contagem considera as 69 linhas da matriz, com uma linha para cada decisão e 20 agrupamentos de requisitos preservados. Agrupamentos podem compartilhar IDs legados.

| Estado | Decisões | Requisitos preservados | Total |
|---|---:|---:|---:|
| IMPLEMENTADO | 6 | 9 | 15 |
| PARCIALMENTE IMPLEMENTADO | 28 | 8 | 36 |
| NÃO IMPLEMENTADO | 13 | 2 | 15 |
| NÃO VERIFICADO | 2 | 1 | 3 |

### 24.6 Questões técnicas e evidências operacionais em aberto

- Definir o método de comparação de descrições de possíveis advertências duplicadas e o critério de validação com ADMIN (DEC-045).
- Identificar consumidores e critérios para desligar o cadastro direto, retirar o parâmetro de consulta de verificação e migrar para `ProblemDetail` (DEC-001, DEC-037, DEC-041 e DEC-048).
- Definir parâmetros complementares por IP e identificador, proteção de redes compartilhadas, armazenamento dos contadores e integração com o proxy (DEC-013, DEC-020, DEC-028, DEC-029 e DEC-031). Os valores já aprovados constam do §13.3.
- Inventariar os campos temporais e encaminhar dados legados ambíguos para revisão auditada antes de converter (DEC-039 e DEC-040).
- Confirmar parâmetros de retenção, expurgo, backup, restauração, reprocessamento e alertas. Registrar evidências do ensaio, da verificação pós-migração e da restauração no ambiente da equipe e do check obrigatório de merge (DEC-014, DEC-042 e DEC-049).

---

## Anexo A — Esquema padrão para detalhamento por requisito

**Identificador e título** → **Estado de aprovação** → **Objetivo/justificativa** → **Perfis envolvidos** → **Pré-condições** → **Entrada e validações** → **Regra e efeitos** → **Estados/transições** → **Horários/fuso** → **Exceções e conflitos** → **Dados/constraints** → **Transação/idempotência** → **Auditoria/privacidade** → **Resposta/experiência do usuário** → **Critérios de aceitação e testes automatizados correspondentes (obrigatórios)** → **Evidência de execução da suíte aprovada**.

**Exemplo GAP-025 — Ponto inativo não regularizado:** pré-condições: reserva confirmada para data corrente, ponto escolhido inativo, nenhum novo ponto ativo confirmado até 11h; ação SISTEMA no fechamento: cancelar com `PONTO_EMBARQUE_INATIVO`, gravar evento e remover das listas; informar previamente o aluno na tela; atomicidade/idempotência para repetição do job; testar correção às 10:59:59, tentativa às 11:00, concorrência entre substituição e fechamento, job repetido e diferença entre ponto padrão e ponto escolhido.

## Anexo B — Registro de riscos conhecidos

- **Concorrência:** índices e locks são complementares; transações sozinhas não tornam leituras serializáveis.
- **Reenvio de e-mail:** o provedor pode efetuar uma entrega e a aplicação não persistir a confirmação; usar identificação/deduplicação, nunca prometer entrega exatamente uma vez sem suporte end-to-end.
- **Segredo de token e outbox:** token hash é não reversível; criptografia temporária ou composição de conteúdo segura é indispensável para links enviados depois do commit.
- **Históricos:** append-only pela role do aplicativo não elimina privilégio de superusuário; demanda controles de operação.
- **Suspensão anulada:** não restaurar cancelamentos nem reutilizar advertências automaticamente; manter decisões e consumo anteriores acessíveis.
- **Horário de corte:** 11h e 22h são marcos do domínio; job atrasado não permite ação inválida só porque ainda não rodou.
- **Fonte de verdade:** nenhum dado de tela substitui verificação do servidor; nenhum resumo histórico substitui auditoria do repositório.

**Fim — MaragoBus, Especificação Técnica e Funcional do Back-end, versão 1.2.**
