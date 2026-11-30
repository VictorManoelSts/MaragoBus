package com.maragogi.maragobus.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.maragogi.maragobus.enums.TipoUsuario;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "usuarios")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Usuario {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, length = 120)
    private String nome;

    @Column(nullable = false , unique = true, length = 11)
    private String cpf;

    @Column(nullable = false, length = 11)
    private String telefone;

    @Column(nullable = false, length = 256)
    private String endereco;

    @Column(length = 500)
    private String foto;

    @Column(nullable = false, unique = true, length = 256)
    private String email;

    @Column(nullable = false, length = 254)
    private String senha;

    @JsonIgnore
    @Column(nullable = false)
    private boolean alteracaoSenhaObrigatoria;

    @Builder.Default
    @Column(nullable = false)
    private boolean ativo = true;

    @Builder.Default
    @Column(nullable = false)
    private boolean habilitado = true;

    @Column(nullable = false)
    private boolean bloqueado;

    @JsonIgnore
    @Column(nullable = false)
    private boolean ativacaoPendente;

    @JsonIgnore
    private Instant emailVerificadoEm;

    public boolean podeAutenticar() {
        return ativo && habilitado && !bloqueado && !ativacaoPendente;
    }

    @Enumerated(EnumType.STRING)
    @Column(name = "tipo_usuario", nullable = false, length = 20)
    private TipoUsuario tipoUsuario;



}
