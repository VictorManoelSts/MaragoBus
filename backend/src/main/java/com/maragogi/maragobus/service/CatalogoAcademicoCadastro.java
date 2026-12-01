package com.maragogi.maragobus.service;

import com.maragogi.maragobus.entity.CursoOfertado;
import com.maragogi.maragobus.entity.PontoEmbarque;
import com.maragogi.maragobus.exception.RecursoNaoEncontradoException;
import com.maragogi.maragobus.exception.RegraNegocioException;
import com.maragogi.maragobus.repository.CursoOfertadoRepository;
import com.maragogi.maragobus.repository.PontoEmbarqueRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
@RequiredArgsConstructor
class CatalogoAcademicoCadastro {

    private final CursoOfertadoRepository cursoOfertadoRepository;
    private final PontoEmbarqueRepository pontoEmbarqueRepository;

    CursoOfertado buscarOfertaAtiva(UUID id) {
        var cursoOfertado = cursoOfertadoRepository.findById(id)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Curso ofertado não encontrado."));
        validarOfertaAtiva(cursoOfertado);
        return cursoOfertado;
    }

    static void validarOfertaAtiva(CursoOfertado cursoOfertado) {
        if (!cursoOfertado.isAtivo()) {
            throw new RegraNegocioException("O curso ofertado está inativo.");
        }
        if (!cursoOfertado.getCurso().isAtivo()) {
            throw new RegraNegocioException("O curso está inativo.");
        }
        if (!cursoOfertado.getFaculdade().isAtivo()) {
            throw new RegraNegocioException("A faculdade está inativa.");
        }
    }

    PontoEmbarque buscarPontoAtivo(UUID id) {
        var pontoEmbarque = pontoEmbarqueRepository.findById(id)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Ponto de embarque não encontrado."));
        if (!pontoEmbarque.isAtivo()) {
            throw new RegraNegocioException("O ponto de embarque está inativo.");
        }
        return pontoEmbarque;
    }
}
