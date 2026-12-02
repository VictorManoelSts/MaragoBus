package com.maragogi.maragobus.controller;

import com.maragogi.maragobus.dto.distribuicao.DistribuicaoTransporteResponse;
import com.maragogi.maragobus.dto.distribuicao.HistoricoDistribuicaoResponse;
import com.maragogi.maragobus.dto.distribuicao.PublicarDistribuicaoRequest;
import com.maragogi.maragobus.enums.AcaoAuditoriaDistribuicao;
import com.maragogi.maragobus.enums.StatusDistribuicaoTransporte;
import com.maragogi.maragobus.security.AdministradorAutenticado;
import com.maragogi.maragobus.security.AlunoAutenticado;
import com.maragogi.maragobus.security.MotoristaAutenticado;
import com.maragogi.maragobus.service.DistribuicaoTransporteService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class DistribuicaoTransporteControllerMockMvcTest {

    @Mock
    private DistribuicaoTransporteService service;

    private MockMvc mvcMotorista;
    private MockMvc mvcAdmin;

    private final UUID motoristaId = UUID.randomUUID();
    private final UUID adminId = UUID.randomUUID();
    private final LocalDate data = LocalDate.of(2026, 10, 14);

    @BeforeEach
    void configurar() {
        mvcMotorista = MockMvcBuilders.standaloneSetup(new DistribuicaoTransporteController(service))
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .build();
        mvcAdmin = MockMvcBuilders.standaloneSetup(new AdminDistribuicaoTransporteController(service)).build();
        SecurityContextHolder.getContext().setAuthentication(authMotorista());
    }

    @AfterEach
    void limpar() {
        SecurityContextHolder.clearContext();
    }

    private Authentication authMotorista() {
        return new UsernamePasswordAuthenticationToken(new MotoristaAutenticado(motoristaId), null,
                List.of(new SimpleGrantedAuthority("ROLE_MOTORISTA")));
    }

    private Authentication authAdmin() {
        return new UsernamePasswordAuthenticationToken(new AdministradorAutenticado(adminId), null,
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));
    }

    private Authentication authAluno() {
        return new UsernamePasswordAuthenticationToken(new AlunoAutenticado(UUID.randomUUID()), null,
                List.of(new SimpleGrantedAuthority("ROLE_ALUNO")));
    }

    private DistribuicaoTransporteResponse resposta(StatusDistribuicaoTransporte status) {
        return new DistribuicaoTransporteResponse(UUID.randomUUID(), data, status, 3L, 4, motoristaId,
                "Motorista Um", LocalDateTime.of(2026, 10, 14, 12, 0), null, null, null, List.of(), null);
    }

    private HistoricoDistribuicaoResponse historico(AcaoAuditoriaDistribuicao acao) {
        return new HistoricoDistribuicaoResponse(UUID.randomUUID(), 2, acao, motoristaId, "Motorista Um",
                LocalDateTime.of(2026, 10, 14, 12, 0), "Resumo");
    }

    @Test
    void motoristaReabreDistribuicaoRepassandoDataEVersao() throws Exception {
        when(service.reabrir(motoristaId, new PublicarDistribuicaoRequest(data, 7L)))
                .thenReturn(resposta(StatusDistribuicaoTransporte.RASCUNHO));

        mvcMotorista.perform(post("/api/motorista/distribuicoes/reabertura")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dataUtilizacao\":\"2026-10-14\",\"versaoEsperada\":7}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RASCUNHO"))
                .andExpect(jsonPath("$.versao").value(3));
    }

    @Test
    void reaberturaSemVersaoEsperadaRetorna400SemChamarOService() throws Exception {
        mvcMotorista.perform(post("/api/motorista/distribuicoes/reabertura")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dataUtilizacao\":\"2026-10-14\"}"))
                .andExpect(status().isBadRequest());

        verify(service, never()).reabrir(any(), any());
    }

    @Test
    void motoristaConsultaHistoricoPaginado() throws Exception {
        var pagina = new PageImpl<>(List.of(historico(AcaoAuditoriaDistribuicao.REABERTURA)),
                PageRequest.of(1, 5), 6);
        when(service.consultarHistorico(motoristaId, data, 1, 5)).thenReturn(pagina);

        mvcMotorista.perform(get("/api/motorista/distribuicoes/2026-10-14/historico")
                        .param("page", "1").param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].acao").value("REABERTURA"))
                .andExpect(jsonPath("$.page.number").value(1))
                .andExpect(jsonPath("$.page.size").value(5))
                .andExpect(jsonPath("$.page.totalElements").value(6));
    }

    @Test
    void historicoUsaPaginaZeroETamanhoDezPorPadrao() throws Exception {
        when(service.consultarHistorico(motoristaId, data, 0, 10))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 10), 0));

        mvcMotorista.perform(get("/api/motorista/distribuicoes/2026-10-14/historico"))
                .andExpect(status().isOk());

        verify(service).consultarHistorico(motoristaId, data, 0, 10);
    }

    @Test
    void adminConsultaDistribuicaoEHistoricoComSeuProprioId() throws Exception {
        when(service.consultarPorData(adminId, data)).thenReturn(resposta(StatusDistribuicaoTransporte.PUBLICADA));
        when(service.consultarHistorico(adminId, data, 0, 10)).thenReturn(
                new PageImpl<>(List.of(historico(AcaoAuditoriaDistribuicao.PUBLICACAO)), PageRequest.of(0, 10), 1));

        mvcAdmin.perform(get("/api/admin/distribuicoes/2026-10-14").principal(authAdmin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLICADA"));
        mvcAdmin.perform(get("/api/admin/distribuicoes/2026-10-14/historico").principal(authAdmin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].acao").value("PUBLICACAO"))
                .andExpect(jsonPath("$.page.totalElements").value(1));
    }

    @Test
    void rotasAdminNaoAceitamEscritaEBloqueiamQuemNaoEAdmin() throws Exception {
        mvcAdmin.perform(post("/api/admin/distribuicoes/2026-10-14").principal(authAdmin()))
                .andExpect(status().isMethodNotAllowed());

        mvcAdmin.perform(get("/api/admin/distribuicoes/2026-10-14").principal(authMotorista()))
                .andExpect(status().isForbidden());
        mvcAdmin.perform(get("/api/admin/distribuicoes/2026-10-14/historico").principal(authAluno()))
                .andExpect(status().isForbidden());
        mvcAdmin.perform(get("/api/admin/distribuicoes/2026-10-14"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(service);
    }
}
