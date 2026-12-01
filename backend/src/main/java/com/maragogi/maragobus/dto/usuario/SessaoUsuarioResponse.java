package com.maragogi.maragobus.dto.usuario;

import com.maragogi.maragobus.enums.TipoUsuario;

import java.util.UUID;

public record SessaoUsuarioResponse(
        UUID id,
        String nome,
        TipoUsuario tipoUsuario,
        boolean alteracaoSenhaObrigatoria
) {}
