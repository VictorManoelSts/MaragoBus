package com.maragogi.maragobus.service;

import jakarta.mail.MessagingException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import java.util.regex.Pattern;

import static com.maragogi.maragobus.service.SolicitacaoCadastroService.TEMPLATE_VERIFICACAO_EMAIL;
import static com.maragogi.maragobus.service.SolicitacaoCadastroService.sha256Hex;

public class EmailOutboxWorker {
    private static final Logger LOG = LoggerFactory.getLogger(EmailOutboxWorker.class);
    private static final String CADASTRO_APROVADO = "CADASTRO_APROVADO";
    private static final String CADASTRO_REJEITADO = "CADASTRO_REJEITADO";
    private static final Pattern PAYLOAD_DECISAO = Pattern.compile(
            "solicitacaoId=([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12});status=(APROVADA|REJEITADA)");

    private final DataSource dataSource;
    private final ProtecaoEmailAcaoConta protecao;
    private final Clock clock;
    private final Envio smtp;
    private final int tamanhoLote;
    private final int maxTentativas;
    private final long inicialMs;
    private final long maximoMs;
    private final long abandonoMs;

    public EmailOutboxWorker(DataSource dataSource, ProtecaoEmailAcaoConta protecao, Clock clock, Envio smtp,
                            int tamanhoLote, int maxTentativas, Duration atrasoInicial, Duration atrasoMaximo,
                            Duration prazoAbandono) {
        this.dataSource = dataSource;
        this.protecao = protecao;
        this.clock = clock;
        this.smtp = smtp;
        this.tamanhoLote = tamanhoLote;
        this.maxTentativas = maxTentativas;
        this.inicialMs = atrasoInicial.toMillis();
        this.maximoMs = atrasoMaximo.toMillis();
        this.abandonoMs = prazoAbandono.toMillis();
        if (tamanhoLote < 1 || maxTentativas < 1 || inicialMs < 1 || maximoMs < inicialMs || abandonoMs < 1) {
            throw new IllegalArgumentException("Configuração de processamento da outbox inválida.");
        }
    }

    public void processarLote() {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("O processamento da outbox exige autocommit.");
        }
        try (var conexao = dataSource.getConnection()) {
            conexao.setAutoCommit(true);
            var banco = new JdbcTemplate(new SingleConnectionDataSource(conexao, true));
            // Exclui sessões ainda ativas antes do LIMIT. O try-lock abaixo protege corridas após esta leitura.
            var candidatos = banco.query("""
                    WITH locks_ativos AS MATERIALIZED (
                        SELECT (classid::bigint << 32) | objid::bigint AS chave
                        FROM pg_locks
                        WHERE locktype = 'advisory' AND objsubid = 1 AND granted
                          AND database = (SELECT oid FROM pg_database WHERE datname = current_database())
                    )
                    SELECT id, hashtextextended(id::text, 0) AS chave
                    FROM email_outbox
                    WHERE status IN ('PENDENTE', 'PROCESSANDO') AND processar_apos <= statement_timestamp()
                      AND NOT EXISTS (SELECT 1 FROM locks_ativos WHERE chave = hashtextextended(id::text, 0))
                      AND tipo_template IN ('RECUPERACAO_SENHA', 'VERIFICACAO_EMAIL', 'ALTERACAO_EMAIL',
                                            'ATIVACAO_ADMINISTRATIVA', ?, ?, ?)
                    ORDER BY processar_apos, criado_em, id LIMIT ?
                    """, (rs, row) -> new Candidato(rs.getObject("id", UUID.class), rs.getLong("chave")),
                    TEMPLATE_VERIFICACAO_EMAIL, CADASTRO_APROVADO, CADASTRO_REJEITADO, tamanhoLote);

            for (var candidato : candidatos) {
                if (operarLock(conexao, banco, "SELECT pg_try_advisory_lock(?)", candidato.chave())) {
                    try {
                        processar(banco, candidato.id());
                    } finally {
                        operarLock(conexao, banco, "SELECT pg_advisory_unlock(?)", candidato.chave());
                    }
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Sessão da outbox indisponível.");
        }
    }

    private boolean operarLock(Connection conexao, JdbcTemplate banco, String sql, long chave) {
        try {
            return Boolean.TRUE.equals(banco.queryForObject(sql, Boolean.class, chave));
        } catch (RuntimeException ex) {
            // Uma falha na resposta deixa incerto se o servidor adquiriu ou liberou o lock.
            // Encerre a sessão física antes de devolver a conexão ao pool.
            try {
                conexao.abort(Runnable::run);
            } catch (SQLException erroAoEncerrar) {
                ex.addSuppressed(erroAoEncerrar);
            }
            throw ex;
        }
    }

    private void processar(JdbcTemplate banco, UUID id) {
        // O lock pertence à sessão. Cada instrução termina sua própria transação antes do SMTP.
        var mensagens = banco.query("""
                UPDATE email_outbox
                SET status = 'PROCESSANDO', tentativas = tentativas + 1,
                    processar_apos = statement_timestamp() + ? * interval '1 millisecond'
                WHERE id = ? AND status IN ('PENDENTE', 'PROCESSANDO')
                  AND processar_apos <= statement_timestamp() AND tentativas < ?
                RETURNING destinatario, assunto, tipo_template, payload_seguro, correlation_id, tentativas
                """, (rs, row) -> new Mensagem(rs.getString("destinatario"), rs.getString("assunto"),
                rs.getString("tipo_template"), rs.getString("payload_seguro"),
                rs.getString("correlation_id"), rs.getInt("tentativas")), abandonoMs, id, maxTentativas);
        if (mensagens.isEmpty()) {
            banco.update("""
                    UPDATE email_outbox
                    SET status = 'FALHA_DEFINITIVA', destinatario = NULL, payload_seguro = NULL,
                        processar_apos = NULL, finalizado_em = clock_timestamp(), motivo_falha = 'LIMITE_TENTATIVAS'
                    WHERE id = ? AND status IN ('PENDENTE', 'PROCESSANDO') AND tentativas >= ?
                      AND processar_apos <= statement_timestamp()
                    """, id, maxTentativas);
            return;
        }
        var mensagem = mensagens.getFirst();
        if (CADASTRO_APROVADO.equals(mensagem.template()) || CADASTRO_REJEITADO.equals(mensagem.template())) {
            processarDecisaoCadastro(banco, id, mensagem);
            return;
        }
        boolean verificacaoCadastro = TEMPLATE_VERIFICACAO_EMAIL.equals(mensagem.template());
        if (!verificacaoCadastro && !tokenVigente(banco, mensagem)) {
            finalizar(banco, id, "TOKEN_INVALIDO");
            return;
        }

        String token;
        try {
            token = protecao.abrir(mensagem.payload(), mensagem.template(), mensagem.destinatario(), mensagem.correlacao());
        } catch (IllegalArgumentException ex) {
            finalizar(banco, id, "ENVELOPE_INVALIDO");
            return;
        }
        if (verificacaoCadastro && !tokenCadastroVigente(banco, mensagem.destinatario(), token)) {
            finalizar(banco, id, "TOKEN_INVALIDO");
            return;
        }
        String corpo = verificacaoCadastro ? """
                Confirme seu e-mail para continuar seu cadastro no MaragoBus.

                Código de confirmação: %s

                Insira este código na tela de verificação de e-mail do cadastro no MaragoBus.
                Se você não solicitou o cadastro, ignore este e-mail.
                """.formatted(token) : """
                Você recebeu este e-mail para confirmar a seguinte ação no MaragoBus: %s.

                Código de confirmação: %s

                Use o código para confirmar a ação. Se você não esperava este e-mail, ignore-o.
                """.formatted(mensagem.assunto(), token);

        enviar(banco, id, mensagem, corpo);
    }

    private void processarDecisaoCadastro(JdbcTemplate banco, UUID id, Mensagem mensagem) {
        boolean aprovada = CADASTRO_APROVADO.equals(mensagem.template());
        String statusEsperado = aprovada ? "APROVADA" : "REJEITADA";
        var payload = PAYLOAD_DECISAO.matcher(mensagem.payload());
        if (!payload.matches() || !statusEsperado.equals(payload.group(2))) {
            finalizar(banco, id, "PAYLOAD_INVALIDO");
            return;
        }
        boolean decisaoValida = Boolean.TRUE.equals(banco.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM solicitacoes_cadastro
                    WHERE id = ? AND email = ? AND status = ?
                      AND decidido_em IS NOT NULL AND decidido_por_admin_id IS NOT NULL)
                """, Boolean.class, UUID.fromString(payload.group(1)), mensagem.destinatario(), statusEsperado));
        if (!decisaoValida) {
            finalizar(banco, id, "DECISAO_INVALIDA");
            return;
        }

        String corpo = aprovada ? """
                Seu cadastro no MaragoBus foi aprovado.

                Você já pode acessar sua conta com o e-mail e a senha cadastrados.
                """ : """
                Sua solicitação de cadastro no MaragoBus não foi aprovada.

                Se tiver dúvidas sobre a decisão, entre em contato com a equipe responsável pelo cadastro.
                """;
        enviar(banco, id, mensagem, corpo);
    }

    private void enviar(JdbcTemplate banco, UUID id, Mensagem mensagem, String corpo) {
        try {
            smtp.enviar("<" + id + "@outbox.maragobus.invalid>", mensagem.destinatario(), mensagem.assunto(), corpo);
        } catch (MessagingException ex) {
            registrarFalhaSmtp(banco, id, mensagem.tentativas());
            return;
        }
        finalizar(banco, id, null);
    }

    private boolean tokenCadastroVigente(JdbcTemplate banco, String destinatario, String token) {
        Timestamp agora = Timestamp.from(clock.instant());
        return Boolean.TRUE.equals(banco.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM solicitacoes_cadastro WHERE token_verificacao_hash = ?
                    AND email = ? AND status = 'PENDENTE_VERIFICACAO_EMAIL'
                    AND email_verificado_em IS NULL AND token_expira_em > ? AND expira_em > ?)
                """, Boolean.class, sha256Hex(token), destinatario, agora, agora));
    }

    private boolean tokenVigente(JdbcTemplate banco, Mensagem mensagem) {
        UUID tokenId;
        try {
            tokenId = UUID.fromString(mensagem.correlacao());
        } catch (IllegalArgumentException ex) {
            return false;
        }
        return Boolean.TRUE.equals(banco.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM tokens_acao_conta WHERE id = ? AND finalidade = ?
                    AND destinatario = ? AND expira_em > ? AND consumido_em IS NULL AND revogado_em IS NULL)
                """, Boolean.class, tokenId, mensagem.template(), mensagem.destinatario(),
                Timestamp.from(clock.instant())));
    }

    private void registrarFalhaSmtp(JdbcTemplate banco, UUID id, int tentativas) {
        LOG.warn("Falha de entrega SMTP na outbox id={} tentativa={}.", id, tentativas);
        if (tentativas >= maxTentativas) {
            finalizar(banco, id, "LIMITE_TENTATIVAS");
            return;
        }
        long atraso = inicialMs;
        for (int i = 1; i < tentativas && atraso < maximoMs; i++) {
            atraso = atraso > maximoMs / 2 ? maximoMs : atraso * 2;
        }
        banco.update("""
                UPDATE email_outbox SET status = 'PENDENTE',
                    processar_apos = clock_timestamp() + ? * interval '1 millisecond', motivo_falha = 'SMTP'
                WHERE id = ? AND status = 'PROCESSANDO'
                """, atraso, id);
    }

    private void finalizar(JdbcTemplate banco, UUID id, String falha) {
        banco.update("""
                UPDATE email_outbox SET status = ?, destinatario = NULL, payload_seguro = NULL,
                    processar_apos = NULL, finalizado_em = clock_timestamp(), motivo_falha = ?
                WHERE id = ? AND status = 'PROCESSANDO'
                """, falha == null ? "ENVIADO" : "FALHA_DEFINITIVA", falha, id);
    }

    @FunctionalInterface
    public interface Envio {
        void enviar(String messageId, String destinatario, String assunto, String corpo) throws MessagingException;
    }

    private record Candidato(UUID id, long chave) {}
    private record Mensagem(String destinatario, String assunto, String template, String payload, String correlacao,
                            int tentativas) {}
}
