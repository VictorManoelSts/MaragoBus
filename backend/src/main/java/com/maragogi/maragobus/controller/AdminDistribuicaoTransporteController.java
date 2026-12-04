package com.maragogi.maragobus.controller;

import com.maragogi.maragobus.dto.distribuicao.DistribuicaoTransporteResponse;
import com.maragogi.maragobus.dto.distribuicao.HistoricoDistribuicaoResponse;
import com.maragogi.maragobus.security.AdministradorAutenticado;
import com.maragogi.maragobus.service.DistribuicaoTransporteService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.data.web.PagedModel;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * Consulta somente leitura da distribuição para ADMIN (spec v1.1, §10.1: "ADMIN consulta, mas não atribui").
 * Não há rotas de escrita aqui: edição, publicação e reabertura ficam exclusivas do MOTORISTA.
 */
@Tag(name = "Distribuição de transporte")
@RestController
@Validated
@RequestMapping("/api/admin/distribuicoes")
@RequiredArgsConstructor
public class AdminDistribuicaoTransporteController {
    private final DistribuicaoTransporteService distribuicoes;

    @GetMapping("/{data}")
    public DistribuicaoTransporteResponse consultar(Authentication autenticacao,
            @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate data) {
        return distribuicoes.consultarPorData(AdministradorAutenticado.adminId(autenticacao), data);
    }

    @GetMapping("/{data}/historico")
    public PagedModel<HistoricoDistribuicaoResponse> consultarHistorico(Authentication autenticacao,
            @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate data,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(50) int size) {
        return new PagedModel<>(distribuicoes.consultarHistorico(
                AdministradorAutenticado.adminId(autenticacao), data, page, size));
    }
}
