package com.maragogi.maragobus.dto.catalogo;

import com.maragogi.maragobus.enums.ModalidadeEnsino;

import java.util.UUID;

public record CursoOfertadoCatalogoResponse(
        UUID id, String cursoNome, UUID faculdadeId, String faculdadeNome, ModalidadeEnsino modalidadeEnsino
) {}
