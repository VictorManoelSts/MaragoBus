package com.maragogi.maragobus.entity;

import com.maragogi.maragobus.enums.EstadoDataSemFuncionamento;
import com.maragogi.maragobus.enums.TipoEventoDataSemFuncionamento;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.Immutable;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/** Evento append-only do calendário (bloqueio, reativação, rebloqueio). */
@Entity
@Immutable
@Table(name = "historico_datas_sem_funcionamento")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Builder
public class HistoricoDataSemFuncionamento {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** Gerada pelo banco (IDENTITY); define a ordem dos eventos. */
    @Column(name = "sequencia", insertable = false, updatable = false)
    private Long sequencia;

    @Column(name = "data_sem_funcionamento_id", nullable = false, updatable = false)
    private UUID dataSemFuncionamentoId;

    @Column(name = "data", nullable = false, updatable = false)
    private LocalDate data;

    @Enumerated(EnumType.STRING)
    @Column(name = "tipo_evento", nullable = false, length = 20, updatable = false)
    private TipoEventoDataSemFuncionamento tipoEvento;

    @Enumerated(EnumType.STRING)
    @Column(name = "estado_anterior", length = 20, updatable = false)
    private EstadoDataSemFuncionamento estadoAnterior;

    @Enumerated(EnumType.STRING)
    @Column(name = "estado_novo", nullable = false, length = 20, updatable = false)
    private EstadoDataSemFuncionamento estadoNovo;

    @Column(name = "motivo", nullable = false, length = 500, updatable = false)
    private String motivo;

    @Column(name = "motivo_anterior", length = 500, updatable = false)
    private String motivoAnterior;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "autor_id", nullable = false, updatable = false)
    private Usuario autor;

    @Column(name = "instante", nullable = false, updatable = false)
    private LocalDateTime instante;

    @Column(name = "reservas_canceladas", nullable = false, updatable = false)
    private long reservasCanceladas;

    @Column(name = "suspensoes_estendidas", nullable = false, updatable = false)
    private long suspensoesEstendidas;
}
