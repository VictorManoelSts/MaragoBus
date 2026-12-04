package com.maragogi.maragobus.controller;

import com.maragogi.maragobus.dto.catalogo.CursoOfertadoCatalogoResponse;
import com.maragogi.maragobus.dto.catalogo.PontoEmbarqueCatalogoResponse;
import com.maragogi.maragobus.service.CatalogoService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PagedModel;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@Tag(name = "Catálogo")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/catalogo")
public class CatalogoController {
    private final CatalogoService catalogo;

    @GetMapping("/cursos-ofertados")
    public PagedModel<CursoOfertadoCatalogoResponse> listarOfertas(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(required = false) UUID faculdadeId) {
        var pagina = PageRequest.of(page, size, Sort.by("curso.nome", "faculdade.nome", "modalidadeEnsino", "id"));
        return new PagedModel<>(catalogo.listarOfertas(pagina, faculdadeId));
    }

    @GetMapping("/pontos-embarque")
    public PagedModel<PontoEmbarqueCatalogoResponse> listarPontos(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(defaultValue = "") String nome) {
        var pagina = PageRequest.of(page, size, Sort.by("nome", "id"));
        return new PagedModel<>(catalogo.listarPontos(pagina, nome));
    }
}
