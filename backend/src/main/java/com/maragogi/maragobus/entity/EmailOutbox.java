package com.maragogi.maragobus.entity;

import com.maragogi.maragobus.enums.StatusEmailOutbox;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "email_outbox")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EmailOutbox {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, length = 256)
    private String destinatario;

    @Column(nullable = false, length = 160)
    private String assunto;

    @Column(name = "tipo_template", nullable = false, length = 60)
    private String tipoTemplate;

    @Column(name = "payload_seguro", nullable = false, length = 1000)
    private String payloadSeguro;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private StatusEmailOutbox status;

    @Column(name = "correlation_id", nullable = false, length = 64)
    private String correlationId;

    @Column(name = "criado_em", nullable = false, updatable = false)
    private Instant criadoEm;
}