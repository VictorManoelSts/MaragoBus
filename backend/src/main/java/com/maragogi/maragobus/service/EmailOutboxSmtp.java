package com.maragogi.maragobus.service;

import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;

import java.nio.charset.StandardCharsets;
import java.util.Properties;

final class EmailOutboxSmtp implements EmailOutboxWorker.Envio {
    private final Session sessao;
    private final InternetAddress remetente;
    private final String usuario;
    private final String senha;

    EmailOutboxSmtp(String host, int porta, String usuario, String senha, String remetente, int timeoutMs)
            throws MessagingException {
        if (host.isBlank() || remetente.isBlank() || porta < 1 || porta > 65535 || timeoutMs < 1
                || usuario.isBlank() != senha.isEmpty()) {
            throw new IllegalArgumentException("Configuração SMTP da outbox inválida.");
        }
        try {
            this.remetente = new InternetAddress(remetente, true);
            this.remetente.validate();
        } catch (MessagingException ex) {
            throw new IllegalArgumentException("Remetente da outbox inválido.");
        }
        this.usuario = usuario.isBlank() ? null : usuario;
        this.senha = this.usuario == null ? null : senha;

        var propriedades = new Properties();
        propriedades.setProperty("mail.transport.protocol", "smtp");
        propriedades.setProperty("mail.smtp.host", host);
        propriedades.setProperty("mail.smtp.port", Integer.toString(porta));
        propriedades.setProperty("mail.smtp.auth", Boolean.toString(this.usuario != null));
        propriedades.setProperty("mail.smtp.quitwait", "false");
        propriedades.setProperty("mail.smtp.starttls.enable", "true");
        propriedades.setProperty("mail.smtp.starttls.required", "true");
        propriedades.setProperty("mail.smtp.ssl.checkserveridentity", "true");
        propriedades.setProperty("mail.smtp.ssl.protocols", "TLSv1.2 TLSv1.3");
        propriedades.setProperty("mail.smtp.connectiontimeout", Integer.toString(timeoutMs));
        propriedades.setProperty("mail.smtp.timeout", Integer.toString(timeoutMs));
        propriedades.setProperty("mail.smtp.writetimeout", Integer.toString(timeoutMs));
        propriedades.setProperty("mail.debug", "false");
        sessao = Session.getInstance(propriedades);
    }

    @Override
    public void enviar(String messageId, String destinatario, String assunto, String corpo) throws MessagingException {
        var mensagem = criarMensagem(messageId, destinatario, assunto, corpo);
        transmitir(sessao.getTransport("smtp"), mensagem);
    }

    MimeMessage criarMensagem(String messageId, String destinatario, String assunto, String corpo)
            throws MessagingException {
        var mensagem = new MimeMessage(sessao) {
            @Override
            protected void updateMessageID() throws MessagingException {
                setHeader("Message-ID", messageId);
            }
        };
        var destino = new InternetAddress(destinatario, true);
        destino.validate();
        mensagem.setFrom(remetente);
        mensagem.setRecipient(Message.RecipientType.TO, destino);
        mensagem.setSubject(assunto, StandardCharsets.UTF_8.name());
        mensagem.setText(corpo, StandardCharsets.UTF_8.name());
        mensagem.saveChanges();
        return mensagem;
    }

    void transmitir(Transport transporte, MimeMessage mensagem) throws MessagingException {
        try {
            transporte.connect(usuario, senha);
            transporte.sendMessage(mensagem, mensagem.getAllRecipients());
        } finally {
            try {
                transporte.close();
            } catch (MessagingException ex) {
                // O fechamento da sessão não altera o resultado do DATA.
            }
        }
    }
}
