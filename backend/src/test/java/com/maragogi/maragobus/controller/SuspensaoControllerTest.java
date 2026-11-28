package com.maragogi.maragobus.controller;

import com.maragogi.maragobus.dto.suspensao.DefinicaoDuracaoSuspensaoRequest;
import com.maragogi.maragobus.dto.suspensao.SuspensaoResponse;
import com.maragogi.maragobus.enums.DuracaoSuspensao;
import com.maragogi.maragobus.enums.StatusSuspensao;
import com.maragogi.maragobus.exception.RecursoNaoEncontradoException;
import com.maragogi.maragobus.exception.RegraNegocioException;
import com.maragogi.maragobus.security.AlunoAutenticado;
import com.maragogi.maragobus.service.SuspensaoService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class SuspensaoControllerTest {

    @Mock
    private SuspensaoService suspensaoService;

    @InjectMocks
    private SuspensaoController controller;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    private Authentication authAdmin(UUID adminId) {
        return new UsernamePasswordAuthenticationToken(
                adminId,
                null,
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))
        );
    }

    private Authentication authAluno(UUID alunoId) {
        return new UsernamePasswordAuthenticationToken(
                new AlunoAutenticado(alunoId),
                null,
                List.of(new SimpleGrantedAuthority("ROLE_ALUNO"))
        );
    }

    private SuspensaoResponse criarResponse(
            UUID suspensaoId,
            UUID alunoId,
            UUID adminId,
            int duracaoDias,
            LocalDate inicio,
            LocalDate fim,
            String justificativa) {
        return new SuspensaoResponse(
                suspensaoId,
                alunoId,
                "Aluno Teste",
                UUID.randomUUID(),
                adminId,
                DuracaoSuspensao.values()[0],
                duracaoDias,
                inicio,
                fim,
                LocalDateTime.of(2026, 11, 28, 10, 0),
                true,
                StatusSuspensao.values()[0],
                justificativa
        );
    }

    @Test
    void deveDefinirDuracaoSuspensaoComoAdmin() throws Exception {
        UUID adminId = UUID.randomUUID();
        UUID suspensaoId = UUID.randomUUID();
        UUID alunoId = UUID.randomUUID();
        LocalDate inicio = LocalDate.of(2026, 11, 30);
        LocalDate fim = LocalDate.of(2026, 12, 2);

        var response = criarResponse(
                suspensaoId,
                alunoId,
                adminId,
                3,
                inicio,
                fim,
                "Terceira advertência aprovada"
        );

        when(suspensaoService.definirDuracao(eq(adminId), eq(suspensaoId), any(DefinicaoDuracaoSuspensaoRequest.class)))
                .thenReturn(response);

        String body = """
                {
                  "duracaoDias": 3,
                  "observacao": "Terceira advertência aprovada"
                }
                """;

        mockMvc.perform(post("/api/suspensoes/{id}/duracao", suspensaoId)
                        .principal(authAdmin(adminId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(suspensaoId.toString()))
                .andExpect(jsonPath("$.duracaoDiasTransporte").value(3));

        verify(suspensaoService).definirDuracao(eq(adminId), eq(suspensaoId), any(DefinicaoDuracaoSuspensaoRequest.class));
    }

    @Test
    void deveRetornar403QuandoAlunoTentarDefinirDuracao() throws Exception {
        UUID alunoId = UUID.randomUUID();
        UUID suspensaoId = UUID.randomUUID();

        String body = """
                {
                  "duracaoDias": 1,
                  "observacao": "Tentativa sem permissão"
                }
                """;

        mockMvc.perform(post("/api/suspensoes/{id}/duracao", suspensaoId)
                        .principal(authAluno(alunoId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden());

        verifyNoInteractions(suspensaoService);
    }

    @Test
    void deveConsultarTodasSuspensoesComoAdmin() throws Exception {
        UUID adminId = UUID.randomUUID();
        UUID suspensaoId = UUID.randomUUID();
        UUID alunoId = UUID.randomUUID();

        var item = criarResponse(
                suspensaoId,
                alunoId,
                adminId,
                5,
                LocalDate.of(2026, 11, 30),
                LocalDate.of(2026, 12, 4),
                "Suspensão de 5 dias"
        );
        var page = new PageImpl<>(List.of(item), PageRequest.of(0, 10), 1);

        when(suspensaoService.consultarTodas(adminId, true, 0, 10)).thenReturn(page);

        mockMvc.perform(get("/api/suspensoes")
                        .principal(authAdmin(adminId))
                        .param("apenasVigentes", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(suspensaoId.toString()));

        verify(suspensaoService).consultarTodas(adminId, true, 0, 10);
    }

    @Test
    void deveConsultarSuspensoesPorAlunoComoAdmin() throws Exception {
        UUID adminId = UUID.randomUUID();
        UUID alunoId = UUID.randomUUID();
        UUID suspensaoId = UUID.randomUUID();

        var item = criarResponse(
                suspensaoId,
                alunoId,
                adminId,
                1,
                LocalDate.of(2026, 11, 30),
                LocalDate.of(2026, 11, 30),
                "Suspensão de 1 dia"
        );
        var page = new PageImpl<>(List.of(item), PageRequest.of(0, 10), 1);

        when(suspensaoService.consultarPorAluno(adminId, alunoId, 0, 10)).thenReturn(page);

        mockMvc.perform(get("/api/suspensoes/alunos/{alunoId}", alunoId)
                        .principal(authAdmin(adminId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].alunoId").value(alunoId.toString()));

        verify(suspensaoService).consultarPorAluno(adminId, alunoId, 0, 10);
    }

    @Test
    void deveRetornar409QuandoRegraDeNegocioForViolada() throws Exception {
        UUID adminId = UUID.randomUUID();
        UUID suspensaoId = UUID.randomUUID();

        when(suspensaoService.definirDuracao(eq(adminId), eq(suspensaoId), any(DefinicaoDuracaoSuspensaoRequest.class)))
                .thenThrow(new RegraNegocioException("A duração da suspensão deve ser de 1, 3 ou 5 dias."));

        String body = """
                {
                  "duracaoDias": 2,
                  "observacao": "Duração inválida"
                }
                """;

        mockMvc.perform(post("/api/suspensoes/{id}/duracao", suspensaoId)
                        .principal(authAdmin(adminId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("A duração da suspensão deve ser de 1, 3 ou 5 dias."));
    }

    @Test
    void deveRetornar404QuandoSuspensaoNaoExistir() throws Exception {
        UUID adminId = UUID.randomUUID();
        UUID suspensaoId = UUID.randomUUID();

        when(suspensaoService.definirDuracao(eq(adminId), eq(suspensaoId), any(DefinicaoDuracaoSuspensaoRequest.class)))
                .thenThrow(new RecursoNaoEncontradoException("Suspensão não encontrada."));

        String body = """
                {
                  "duracaoDias": 1,
                  "observacao": "Justificativa"
                }
                """;

        mockMvc.perform(post("/api/suspensoes/{id}/duracao", suspensaoId)
                        .principal(authAdmin(adminId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Suspensão não encontrada."));
    }
}