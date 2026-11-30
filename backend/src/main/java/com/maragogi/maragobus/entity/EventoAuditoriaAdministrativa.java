package com.maragogi.maragobus.entity;

import com.maragogi.maragobus.enums.OrigemAuditoriaAdministrativa;
import com.maragogi.maragobus.enums.TipoAcaoAuditoriaAdministrativa;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "eventos_auditoria_administrativa")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Builder
public class EventoAuditoriaAdministrativa {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "tipo_acao", nullable = false, length = 60, updatable = false)
    private TipoAcaoAuditoriaAdministrativa tipoAcao;

    @Column(name = "entidade_tipo", nullable = false, length = 80, updatable = false)
    private String entidadeTipo;

    @Column(name = "entidade_id", nullable = false, updatable = false)
    private UUID entidadeId;

    @Column(name = "autor_id", updatable = false)
    private UUID autorId;

    @Enumerated(EnumType.STRING)
    @Column(name = "origem", nullable = false, length = 20, updatable = false)
    private OrigemAuditoriaAdministrativa origem;

    @Column(name = "instante", nullable = false, updatable = false)
    private Instant instante;

    @Column(name = "motivo", nullable = false, length = 500, updatable = false)
    private String motivo;

    @Column(name = "diff_minimo", length = 1000, updatable = false)
    private String diffMinimo;

    @Column(name = "correlation_id", nullable = false, length = 64, updatable = false)
    private String correlationId;

    @PreUpdate
    @PreRemove
    private void bloquearAlteracao() {
        throw new UnsupportedOperationException("Eventos de auditoria administrativa são imutáveis (append-only).");
    }
}