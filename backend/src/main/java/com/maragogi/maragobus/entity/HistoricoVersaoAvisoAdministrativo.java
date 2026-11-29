package com.maragogi.maragobus.entity;

import com.maragogi.maragobus.enums.EscopoAviso;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(
        name = "historico_versoes_avisos_administrativos",
        indexes = {
                @Index(name = "idx_hist_aviso_versao", columnList = "aviso_id, numero_versao")
        }
)
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class HistoricoVersaoAvisoAdministrativo {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(updatable = false, nullable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "aviso_id", nullable = false, updatable = false)
    private AvisoAdministrativo aviso;

    @Column(name = "numero_versao", nullable = false, updatable = false)
    private int numeroVersao;

    @Column(nullable = false, length = 150, updatable = false)
    private String titulo;

    @Column(nullable = false, length = 2000, updatable = false)
    private String conteudo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20, updatable = false)
    private EscopoAviso escopo;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "faculdade_destino_id", updatable = false)
    private Faculdade faculdadeDestino;

    @Column(name = "data_hora_expiracao", updatable = false)
    private LocalDateTime dataHoraExpiracao;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "alterado_por_id", nullable = false, updatable = false)
    private Usuario alteradoPor;

    @Column(name = "data_hora_alteracao", nullable = false, updatable = false)
    private LocalDateTime dataHoraAlteracao;
}