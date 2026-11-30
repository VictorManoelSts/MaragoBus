package com.maragogi.maragobus.controller;

import com.maragogi.maragobus.dto.reserva.PassageiroConfirmadoResponse;
import com.maragogi.maragobus.dto.reserva.ResumoFaculdadeResponse;
import com.maragogi.maragobus.dto.reserva.ResumoPontoEmbarqueResponse;
import com.maragogi.maragobus.dto.reserva.ResumoReservasMotoristaResponse;
import com.maragogi.maragobus.exception.RegraNegocioException;
import com.maragogi.maragobus.security.AlunoAutenticado;
import com.maragogi.maragobus.security.MotoristaAutenticado;
import com.maragogi.maragobus.service.ConsultaReservasMotoristaService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(MockitoExtension.class)
class MotoristaReservasControllerMockMvcTest {

    @Mock
    private ConsultaReservasMotoristaService consultaService;

    private MockMvc mockMvc;

    private final UUID motoristaId = UUID.randomUUID();
    private final UUID faculdadeId = UUID.randomUUID();
    private final UUID pontoId = UUID.randomUUID();
    private final LocalDate data = LocalDate.of(2026, 10, 14);

    @BeforeEach
    void configurar() {
        mockMvc = MockMvcBuilders.standaloneSetup(new MotoristaReservasController(consultaService)).build();
    }

    private Authentication authMotorista() {
        return new UsernamePasswordAuthenticationToken(
                new MotoristaAutenticado(motoristaId),
                null,
                List.of(new SimpleGrantedAuthority("ROLE_MOTORISTA"))
        );
    }

    private Authentication authAluno() {
        return new UsernamePasswordAuthenticationToken(
                new AlunoAutenticado(UUID.randomUUID()),
                null,
                List.of(new SimpleGrantedAuthority("ROLE_ALUNO"))
        );
    }

    @Test
    void deveRetornarResumoOperacionalParaMotoristaAutenticado() throws Exception {
        var resumo = new ResumoReservasMotoristaResponse(
                data,
                2L,
                1,
                List.of(new ResumoFaculdadeResponse(
                        faculdadeId,
                        "Faculdade Alfa",
                        2L,
                        List.of(new ResumoPontoEmbarqueResponse(pontoId, "Praça Central", 2L))
                ))
        );
        when(consultaService.consultarResumo(motoristaId, data)).thenReturn(resumo);

        mockMvc.perform(get("/api/motorista/reservas/resumo")
                        .principal(authMotorista())
                        .param("data", "2026-10-14"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalReservas").value(2))
                .andExpect(jsonPath("$.faculdades.length()").value(1))
                .andExpect(jsonPath("$.faculdades[0].faculdadeNome").value("Faculdade Alfa"))
                .andExpect(jsonPath("$.faculdades[0].pontosEmbarque[0].pontoEmbarqueNome").value("Praça Central"));
    }

    @Test
    void deveRepassarFiltrosEPaginacaoNaConsultaDePassageiros() throws Exception {
        var passageiro = new PassageiroConfirmadoResponse(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "Ana Silva",
                data,
                faculdadeId,
                "Faculdade Alfa",
                pontoId,
                "Praça Central"
        );
        var pagina = new PageImpl<>(List.of(passageiro), PageRequest.of(1, 5), 6);
        when(consultaService.consultarPassageirosConfirmados(motoristaId, data, faculdadeId, pontoId, 1, 5))
                .thenReturn(pagina);

        mockMvc.perform(get("/api/motorista/reservas/passageiros")
                        .principal(authMotorista())
                        .param("data", "2026-10-14")
                        .param("faculdadeId", faculdadeId.toString())
                        .param("pontoEmbarqueId", pontoId.toString())
                        .param("page", "1")
                        .param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].alunoNome").value("Ana Silva"))
                .andExpect(jsonPath("$.content[0].faculdadeNome").value("Faculdade Alfa"))
                .andExpect(jsonPath("$.page.number").value(1))
                .andExpect(jsonPath("$.page.size").value(5))
                .andExpect(jsonPath("$.page.totalElements").value(6));

        verify(consultaService).consultarPassageirosConfirmados(motoristaId, data, faculdadeId, pontoId, 1, 5);
    }

    @Test
    void deveBloquearAcessoQuandoUsuarioNaoForMotorista() throws Exception {
        mockMvc.perform(get("/api/motorista/reservas/resumo")
                        .principal(authAluno())
                        .param("data", "2026-10-14"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/motorista/reservas/passageiros")
                        .param("data", "2026-10-14"))
                .andExpect(status().isForbidden());
    }

    @Test
    void deveRetornar409QuandoRegraDeNegocioFalhar() throws Exception {
        when(consultaService.consultarResumo(motoristaId, LocalDate.of(2026, 10, 17)))
                .thenThrow(new RegraNegocioException("A data de utilização deve ser um dia de transporte."));

        mockMvc.perform(get("/api/motorista/reservas/resumo")
                        .principal(authMotorista())
                        .param("data", "2026-10-17"))
                .andExpect(status().isConflict());
    }

    @Test
    void deveExporSomenteConsultaSemAlterarDadosOperacionais() throws Exception {
        for (String caminho : List.of("/api/motorista/reservas/resumo", "/api/motorista/reservas/passageiros")) {
            mockMvc.perform(post(caminho).principal(authMotorista())).andExpect(status().isMethodNotAllowed());
            mockMvc.perform(put(caminho).principal(authMotorista())).andExpect(status().isMethodNotAllowed());
            mockMvc.perform(patch(caminho).principal(authMotorista())).andExpect(status().isMethodNotAllowed());
            mockMvc.perform(delete(caminho).principal(authMotorista())).andExpect(status().isMethodNotAllowed());
        }
    }

    @Test
    void deveRetornarSomenteDadosMinimosDoPassageiroNaListaOperacional() throws Exception {
        var passageiro = new PassageiroConfirmadoResponse(UUID.randomUUID(), UUID.randomUUID(), "Ana", data,
                faculdadeId, "Faculdade A", pontoId, "Centro");
        when(consultaService.consultarPassageirosConfirmados(motoristaId, data, null, null, 0, 10))
                .thenReturn(new PageImpl<>(List.of(passageiro), PageRequest.of(0, 10), 1));

        mockMvc.perform(get("/api/motorista/reservas/passageiros")
                        .principal(authMotorista())
                        .param("data", "2026-10-14"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].alunoNome").value("Ana"))
                .andExpect(jsonPath("$.content[0].cpf").doesNotExist())
                .andExpect(jsonPath("$.content[0].email").doesNotExist())
                .andExpect(jsonPath("$.content[0].telefone").doesNotExist())
                .andExpect(jsonPath("$.content[0].endereco").doesNotExist())
                .andExpect(jsonPath("$.page.totalElements").value(1));
    }
}
