package com.maragogi.maragobus.service;

import jakarta.mail.MessagingException;
import jakarta.mail.Transport;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class EmailOutboxSmtpTest {
    private static final String MESSAGE_ID = "<123@outbox.maragobus.invalid>";

    @Test
    void mimePreservaMessageIdQuandoTransporteSalvaCabecalhos() throws Exception {
        var smtp = new EmailOutboxSmtp("smtp.example.test", 587, "usuario-ficticio", "senha-ficticia",
                "origem@example.test", 3000);
        var mensagem = smtp.criarMensagem(MESSAGE_ID, "destino@example.test", "Ação de conta", "Código fictício");
        mensagem.saveChanges();
        assertThat(mensagem.getMessageID()).isEqualTo(MESSAGE_ID);
        assertThat(mensagem.getSubject()).isEqualTo("Ação de conta");
        assertThat(mensagem.getContent()).isEqualTo("Código fictício");
        assertThat(mensagem.getSession().getProperty("mail.smtp.ssl.checkserveridentity")).isEqualTo("true");
        assertThat(mensagem.getSession().getDebug()).isFalse();
    }

    @Test
    void falhaNoQuitNaoDesfazAceiteDoData() throws Exception {
        var smtp = new EmailOutboxSmtp("smtp.example.test", 587, "usuario-ficticio", "senha-ficticia",
                "origem@example.test", 3000);
        var mensagem = smtp.criarMensagem(MESSAGE_ID, "destino@example.test", "Ação de conta", "Código fictício");
        var transporte = mock(Transport.class);
        doThrow(new MessagingException("Falha simulada no QUIT")).when(transporte).close();
        smtp.transmitir(transporte, mensagem);
        verify(transporte).connect("usuario-ficticio", "senha-ficticia");
        verify(transporte).sendMessage(mensagem, mensagem.getAllRecipients());
        verify(transporte).close();
    }

    @Test
    void recusaServidorSemStartTlsAntesDeEnviarCredenciaisOuMensagem() throws Exception {
        try (var servidor = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
             var executor = Executors.newSingleThreadExecutor()) {
            servidor.setSoTimeout(5000);
            var proximoComando = executor.submit(() -> {
                try (var cliente = servidor.accept()) {
                    cliente.setSoTimeout(15000);
                    var entrada = new BufferedReader(new InputStreamReader(cliente.getInputStream(), StandardCharsets.US_ASCII));
                    var saida = new PrintWriter(cliente.getOutputStream(), true, StandardCharsets.US_ASCII);
                    saida.print("220 smtp.example.test ESMTP\r\n");
                    saida.flush();
                    assertThat(entrada.readLine()).matches("EHLO(?: .+)?");
                    saida.print("250-smtp.example.test\r\n250 AUTH PLAIN\r\n");
                    saida.flush();
                    return entrada.readLine();
                }
            });
            var smtp = new EmailOutboxSmtp("127.0.0.1", servidor.getLocalPort(), "usuario-ficticio",
                    "senha-ficticia", "origem@example.test", 3000);
            var falha = catchThrowable(() -> smtp.enviar(MESSAGE_ID, "destino@example.test", "Assunto", "Corpo"));
            assertThat(proximoComando.get(16, TimeUnit.SECONDS)).isNull();
            assertThat(falha).isInstanceOf(MessagingException.class).hasMessageContaining("STARTTLS");
        }
    }
}
