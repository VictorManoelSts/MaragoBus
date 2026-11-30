package com.maragogi.maragobus.service;

import jakarta.mail.MessagingException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.time.Clock;
import java.time.Duration;

@Component
@ConditionalOnProperty(name = "maragobus.email-outbox.habilitado", havingValue = "true")
class EmailOutboxAgendamento {
    private static final Logger LOG = LoggerFactory.getLogger(EmailOutboxAgendamento.class);

    private final EmailOutboxWorker worker;

    EmailOutboxAgendamento(DataSource dataSource, ProtecaoEmailAcaoConta protecao, Clock clock,
                          @Value("${maragobus.email-outbox.smtp.host}") String host,
                          @Value("${maragobus.email-outbox.smtp.porta}") int porta,
                          @Value("${maragobus.email-outbox.smtp.usuario}") String usuario,
                          @Value("${maragobus.email-outbox.smtp.senha}") String senha,
                          @Value("${maragobus.email-outbox.smtp.remetente}") String remetente,
                          @Value("${maragobus.email-outbox.smtp.timeout-ms}") int timeoutMs,
                          @Value("${maragobus.email-outbox.tamanho-lote}") int tamanhoLote,
                          @Value("${maragobus.email-outbox.max-tentativas}") int maxTentativas,
                          @Value("${maragobus.email-outbox.atraso-inicial}") Duration atrasoInicial,
                          @Value("${maragobus.email-outbox.atraso-maximo}") Duration atrasoMaximo,
                          @Value("${maragobus.email-outbox.prazo-abandono}") Duration prazoAbandono) throws MessagingException {
        protecao.exigirConfiguracao();
        var smtp = new EmailOutboxSmtp(host, porta, usuario, senha, remetente, timeoutMs);
        worker = new EmailOutboxWorker(dataSource, protecao, clock, smtp, tamanhoLote, maxTentativas,
                atrasoInicial, atrasoMaximo, prazoAbandono);
    }

    @Scheduled(fixedDelayString = "${maragobus.email-outbox.intervalo}", scheduler = "emailOutboxTaskScheduler")
    public void executar() {
        try {
            worker.processarLote();
        } catch (RuntimeException ex) {
            // Exceções de infraestrutura podem carregar parâmetros e respostas do servidor.
            LOG.error("Falha no processamento do lote da outbox de e-mail.");
        }
    }
}
