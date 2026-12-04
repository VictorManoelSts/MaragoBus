package com.maragogi.maragobus.controller;

import com.maragogi.maragobus.dto.distribuicao.DistribuicaoTransporteResponse;
import com.maragogi.maragobus.dto.distribuicao.HistoricoDistribuicaoResponse;
import com.maragogi.maragobus.dto.distribuicao.PublicarDistribuicaoRequest;
import com.maragogi.maragobus.dto.distribuicao.SalvarDistribuicaoRequest;
import com.maragogi.maragobus.security.MotoristaAutenticado;
import com.maragogi.maragobus.service.DistribuicaoTransporteService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.data.web.PagedModel;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

@Tag(name = "Distribuição de transporte")
@RestController
@Validated
@RequestMapping("/api/motorista/distribuicoes")
@RequiredArgsConstructor
public class DistribuicaoTransporteController {
    private final DistribuicaoTransporteService distribuicoes;

    @GetMapping("/{data}")
    public DistribuicaoTransporteResponse consultar(@AuthenticationPrincipal MotoristaAutenticado motorista,
            @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate data) {
        return distribuicoes.consultarPorData(motorista.id(), data);
    }

    @GetMapping("/{data}/historico")
    public PagedModel<HistoricoDistribuicaoResponse> consultarHistorico(
            @AuthenticationPrincipal MotoristaAutenticado motorista,
            @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate data,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(50) int size) {
        return new PagedModel<>(distribuicoes.consultarHistorico(motorista.id(), data, page, size));
    }

    @PutMapping("/rascunho")
    public DistribuicaoTransporteResponse salvar(@AuthenticationPrincipal MotoristaAutenticado motorista,
            @Valid @RequestBody SalvarDistribuicaoRequest dados) {
        return distribuicoes.salvarRascunho(motorista.id(), dados);
    }

    @PostMapping("/publicacao")
    public DistribuicaoTransporteResponse publicar(@AuthenticationPrincipal MotoristaAutenticado motorista,
            @Valid @RequestBody PublicarDistribuicaoRequest dados) {
        return distribuicoes.publicar(motorista.id(), dados);
    }

    @PostMapping("/reabertura")
    public DistribuicaoTransporteResponse reabrir(@AuthenticationPrincipal MotoristaAutenticado motorista,
            @Valid @RequestBody PublicarDistribuicaoRequest dados) {
        return distribuicoes.reabrir(motorista.id(), dados);
    }
}
