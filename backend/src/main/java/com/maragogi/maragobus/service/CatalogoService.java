package com.maragogi.maragobus.service;

import com.maragogi.maragobus.dto.catalogo.CursoOfertadoCatalogoResponse;
import com.maragogi.maragobus.dto.catalogo.PontoEmbarqueCatalogoResponse;
import com.maragogi.maragobus.repository.CursoOfertadoRepository;
import com.maragogi.maragobus.repository.PontoEmbarqueRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CatalogoService {
    private final CursoOfertadoRepository ofertas;
    private final PontoEmbarqueRepository pontos;

    public Page<CursoOfertadoCatalogoResponse> listarOfertas(Pageable pagina, UUID faculdadeId) {
        return ofertas.listarElegiveis(pagina, faculdadeId).map(oferta -> new CursoOfertadoCatalogoResponse(
                oferta.getId(), oferta.getCurso().getNome(), oferta.getFaculdade().getId(),
                oferta.getFaculdade().getNome(), oferta.getModalidadeEnsino()));
    }

    public Page<PontoEmbarqueCatalogoResponse> listarPontos(Pageable pagina, String nome) {
        var resultados = nome.isBlank()
                ? pontos.findByAtivoTrue(pagina)
                : pontos.findByAtivoTrueAndNomeContainingIgnoreCase(nome.strip(), pagina);
        return resultados.map(ponto -> new PontoEmbarqueCatalogoResponse(
                ponto.getId(), ponto.getNome(), ponto.getDescricao()));
    }
}
