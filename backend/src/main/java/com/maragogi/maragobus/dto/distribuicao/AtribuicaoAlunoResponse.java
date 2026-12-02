package com.maragogi.maragobus.dto.distribuicao;

/**
 * Atribuição visível ao aluno titular. Contém somente nomes: sem identificadores de motorista,
 * autor da publicação, horário de publicação ou atribuições de outras faculdades.
 */
public record AtribuicaoAlunoResponse(
        String faculdadeNome,
        String motoristaNome
) {}
