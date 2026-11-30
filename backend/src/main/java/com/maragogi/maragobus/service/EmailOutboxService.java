package com.maragogi.maragobus.service;

import com.maragogi.maragobus.entity.EmailOutbox;
import com.maragogi.maragobus.enums.StatusEmailOutbox;
import com.maragogi.maragobus.exception.RegraNegocioException;
import com.maragogi.maragobus.repository.EmailOutboxRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class EmailOutboxService {

    private static final Pattern PADRAO_SENHA_OU_HASH = Pattern.compile(
            "(?i)(\\$2[aby]\\$\\d{2}\\$|\"?(senha|password)\"?\\s*[:=])");

    private final EmailOutboxRepository repository;

    @Transactional(propagation = Propagation.MANDATORY)
    public EmailOutbox enfileirar(
            String destinatario,
            String assunto,
            String tipoTemplate,
            String payloadSeguro,
            String correlationId) {
        if (destinatario == null || destinatario.isBlank()) {
            throw new RegraNegocioException("Destinatário do e-mail é obrigatório.");
        }
        if (payloadSeguro == null || payloadSeguro.isBlank()) {
            throw new RegraNegocioException("Payload do e-mail é obrigatório.");
        }
        if (PADRAO_SENHA_OU_HASH.matcher(payloadSeguro).find()) {
            throw new RegraNegocioException("E-mail não pode conter senha ou hash de senha.");
        }

        String corrId = (correlationId != null && !correlationId.isBlank())
                ? correlationId.trim()
                : UUID.randomUUID().toString();

        var outbox = EmailOutbox.builder()
                .destinatario(destinatario.trim().toLowerCase(Locale.ROOT))
                .assunto(assunto.trim())
                .tipoTemplate(tipoTemplate.trim())
                .payloadSeguro(payloadSeguro.trim())
                .status(StatusEmailOutbox.PENDENTE)
                .correlationId(corrId)
                .criadoEm(Instant.now())
                .build();

        return repository.save(outbox);
    }
}
