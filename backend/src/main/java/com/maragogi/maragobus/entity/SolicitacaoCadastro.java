package com.maragogi.maragobus.entity;

import com.maragogi.maragobus.enums.StatusSolicitacaoCadastro;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "solicitacoes_cadastro")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SolicitacaoCadastro {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, length = 120)
    private String nome;

    @Column(nullable = false, length = 11)
    private String cpf;

    @Column(nullable = false, length = 11)
    private String telefone;

    @Column(nullable = false, length = 256)
    private String endereco;

    @Column(nullable = false, length = 256)
    private String email;

    @Column(name = "senha_hash", nullable = false, length = 254)
    private String senhaHash;

    @Column(name = "curso_ofertado_id")
    private UUID cursoOfertadoId;

    @Column(name = "semestre_atual")
    private Integer semestreAtual;

    @Column(name = "ponto_embarque_padrao_id")
    private UUID pontoEmbarquePadraoId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 35)
    private StatusSolicitacaoCadastro status;

    @Column(name = "token_verificacao_hash", length = 64)
    private String tokenVerificacaoHash;

    @Column(name = "token_expira_em")
    private Instant tokenExpiraEm;

    @Column(name = "expira_em", nullable = false)
    private Instant expiraEm;

    @Column(name = "criado_em", nullable = false, updatable = false)
    private Instant criadoEm;

    @Column(name = "email_verificado_em")
    private Instant emailVerificadoEm;

    @Column(name = "decidido_em")
    private Instant decididoEm;

    @Column(name = "decidido_por_admin_id")
    private UUID decididoPorAdminId;

    @Column(name = "motivo_decisao", length = 500)
    private String motivoDecisao;

    @Column(name = "usuario_criado_id")
    private UUID usuarioCriadoId;

    @Builder.Default
    @Column(name = "reemissoes_verificacao", nullable = false)
    private int reemissoesVerificacao = 0;

    @Version
    private Long versao;
}