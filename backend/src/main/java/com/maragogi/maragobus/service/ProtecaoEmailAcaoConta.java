package com.maragogi.maragobus.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

@Component
public class ProtecaoEmailAcaoConta {
    private static final int TAMANHO_NONCE = 12;
    private final SecureRandom aleatorio = new SecureRandom();
    private final byte[] chave;

    public ProtecaoEmailAcaoConta(@Value("${maragobus.acoes-conta.chave-base64:}") String configuracao) {
        try {
            chave = configuracao.isBlank() ? null : Base64.getDecoder().decode(configuracao);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Chave de ações de conta inválida.");
        }
        if (chave != null && chave.length != 32) {
            throw new IllegalArgumentException("A chave de ações de conta deve ter 32 bytes.");
        }
    }

    void exigirConfiguracao() {
        if (chave == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Envio indisponível.");
        }
    }

    byte[] chaveLimite(String escopo, String valor) {
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(chave, "HmacSHA256"));
            byte[] derivada = mac.doFinal(bytes("maragobus:limites-recuperacao:v1"));
            mac.init(new SecretKeySpec(derivada, "HmacSHA256"));
            return mac.doFinal(bytes(escopo + ":" + valor));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Falha na proteção do limite de recuperação.");
        }
    }

    String proteger(String token, String template, String destinatario, String correlacao) {
        byte[] nonce = new byte[TAMANHO_NONCE];
        aleatorio.nextBytes(nonce);
        try {
            byte[] cifrado = cifra(Cipher.ENCRYPT_MODE, nonce, template, destinatario, correlacao)
                    .doFinal(bytes(token));
            byte[] envelope = ByteBuffer.allocate(nonce.length + cifrado.length).put(nonce).put(cifrado).array();
            return "v1." + Base64.getUrlEncoder().withoutPadding().encodeToString(envelope);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Falha na proteção do e-mail de ação.");
        }
    }

    // Contrato interno para o consumidor da outbox.
    public String abrir(String envelope, String template, String destinatario, String correlacao) {
        exigirConfiguracao();
        try {
            if (envelope == null || !envelope.startsWith("v1.")) {
                throw new IllegalArgumentException();
            }
            var dados = ByteBuffer.wrap(Base64.getUrlDecoder().decode(envelope.substring(3)));
            byte[] nonce = new byte[TAMANHO_NONCE];
            dados.get(nonce);
            return new String(cifra(Cipher.DECRYPT_MODE, nonce, template, destinatario, correlacao)
                    .doFinal(dados.array(), TAMANHO_NONCE, dados.remaining()), StandardCharsets.US_ASCII);
        } catch (GeneralSecurityException | IllegalArgumentException | java.nio.BufferUnderflowException ex) {
            throw new IllegalArgumentException("Envelope de e-mail de ação inválido.");
        }
    }

    private Cipher cifra(int modo, byte[] nonce, String template, String destinatario, String correlacao)
            throws GeneralSecurityException {
        var cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(modo, new SecretKeySpec(chave, "AES"), new GCMParameterSpec(128, nonce));
        cipher.updateAAD(bytes(template + "\n" + destinatario + "\n" + correlacao));
        return cipher;
    }

    private static byte[] bytes(String valor) {
        return valor.getBytes(StandardCharsets.UTF_8);
    }
}
