package com.maragogi.maragobus.dto.usuario;

import com.maragogi.maragobus.dto.perfilaluno.PerfilAlunoResponse;
import com.maragogi.maragobus.enums.TipoUsuario;

import java.util.UUID;

public record UsuarioDetalheResponse(
        UUID id,
        String nome,
        String cpf,
        String email,
        String telefone,
        String endereco,
        String foto,
        TipoUsuario tipoUsuario,
        boolean ativo,
        PerfilAlunoResponse perfilAluno
) {}
