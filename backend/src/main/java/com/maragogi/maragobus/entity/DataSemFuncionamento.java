package com.maragogi.maragobus.entity;

import com.maragogi.maragobus.enums.EstadoDataSemFuncionamento;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Configuração vigente de uma data sem funcionamento. Há no máximo uma linha por data; a reativação
 * muda o estado e nunca apaga a linha. O histórico das transições fica em {@link HistoricoDataSemFuncionamento}.
 */
@Entity
@Table(name = "datas_sem_funcionamento")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DataSemFuncionamento {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "data", nullable = false, unique = true)
    private LocalDate data;

    @Column(name = "motivo", nullable = false, length = 500)
    private String motivo;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "administrador_responsavel_id", nullable = false)
    private Usuario administradorResponsavel;

    @Column(name = "data_hora_cadastro", nullable = false)
    private LocalDateTime dataHoraCadastro;

    @Enumerated(EnumType.STRING)
    @Column(name = "estado", nullable = false, length = 20)
    @Builder.Default
    private EstadoDataSemFuncionamento estado = EstadoDataSemFuncionamento.ATIVA;

    @Version
    @Column(name = "versao", nullable = false)
    private Long versao;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reativado_por_id")
    private Usuario reativadoPor;

    @Column(name = "data_hora_reativacao")
    private LocalDateTime dataHoraReativacao;

    @Column(name = "motivo_reativacao", length = 500)
    private String motivoReativacao;

    public boolean estaAtiva() {
        return estado == EstadoDataSemFuncionamento.ATIVA;
    }
}
