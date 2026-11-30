package com.maragogi.maragobus.controller;

import com.maragogi.maragobus.dto.distribuicao.DistribuicaoTransporteResponse;
import com.maragogi.maragobus.dto.distribuicao.PublicarDistribuicaoRequest;
import com.maragogi.maragobus.dto.distribuicao.SalvarDistribuicaoRequest;
import com.maragogi.maragobus.security.MotoristaAutenticado;
import com.maragogi.maragobus.service.DistribuicaoTransporteService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/motorista/distribuicoes")
@RequiredArgsConstructor
public class DistribuicaoTransporteController {
    private final DistribuicaoTransporteService distribuicoes;

    @GetMapping("/{data}")
    public DistribuicaoTransporteResponse consultar(@AuthenticationPrincipal MotoristaAutenticado motorista,
            @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate data) {
        return distribuicoes.consultarPorData(motorista.id(), data);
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
}
