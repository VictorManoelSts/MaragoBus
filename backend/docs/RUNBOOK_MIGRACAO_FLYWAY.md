# Runbook de Migração Flyway e Rollback Operacional — MaragoBus

## 1. Inventário e Saneamento Pré-Migração
Antes de migrar um banco existente (legado com `ddl-auto=update`):
1. Conferir duplicatas em `reservas` (`status_reserva = 'CONFIRMADA'` para mesmo `aluno_id` e `data_utilizacao`):
   ```sql
   SELECT aluno_id, data_utilizacao, count(*)
   FROM reservas
   WHERE status_reserva = 'CONFIRMADA'
   GROUP BY aluno_id, data_utilizacao
   HAVING count(*) > 1;