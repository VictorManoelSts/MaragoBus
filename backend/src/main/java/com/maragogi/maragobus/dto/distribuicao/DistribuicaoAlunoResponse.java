package com.maragogi.maragobus.dto.distribuicao;

import com.maragogi.maragobus.enums.EstadoOperacionalDistribuicao;

import java.time.LocalDate;

/**
 * Consulta do aluno à última publicação da distribuição do dia, relativa à sua reserva confirmada.
 *
 * <ul>
 *   <li>{@code atribuicaoAtual}: indicação válida hoje; só existe quando não há atualização pendente.</li>
 *   <li>{@code ultimaAtribuicaoPublicada}: dado histórico da última publicação, apresentado somente com
 *       atualização pendente. Nunca deve ser tratado como confirmação operacional.</li>
 * </ul>
 * A indicação do motorista é informativa e não garante o transporte. Rascunhos, autor e horário
 * da publicação não fazem parte do contrato.
 */
public record DistribuicaoAlunoResponse(
        LocalDate dataUtilizacao,
        EstadoOperacionalDistribuicao estadoOperacional,
        boolean atualizacaoPendente,
        Integer numeroVersao,
        AtribuicaoAlunoResponse atribuicaoAtual,
        AtribuicaoAlunoResponse ultimaAtribuicaoPublicada,
        String mensagem
) {}
