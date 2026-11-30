package com.maragogi.maragobus.controller;

import com.maragogi.maragobus.config.CorsConfig;
import com.maragogi.maragobus.dto.solicitacaoadvertencia.AprovacaoSolicitacaoAdvertenciaRequest;
import com.maragogi.maragobus.dto.solicitacaoadvertencia.AprovacaoSolicitacaoAdvertenciaResponse;
import com.maragogi.maragobus.dto.solicitacaoadvertencia.CriacaoSolicitacaoAdvertenciaRequest;
import com.maragogi.maragobus.dto.solicitacaoadvertencia.RecusaSolicitacaoAdvertenciaRequest;
import com.maragogi.maragobus.dto.solicitacaoadvertencia.RecusaSolicitacaoAdvertenciaResponse;
import com.maragogi.maragobus.dto.solicitacaoadvertencia.SolicitacaoAdvertenciaPendenteResponse;
import com.maragogi.maragobus.dto.solicitacaoadvertencia.SolicitacaoAdvertenciaResponse;
import com.maragogi.maragobus.enums.StatusSolicitacaoAdvertencia;
import com.maragogi.maragobus.exception.RecursoNaoEncontradoException;
import com.maragogi.maragobus.exception.RegraNegocioException;
import com.maragogi.maragobus.security.AlunoAutenticado;
import com.maragogi.maragobus.security.MotoristaAutenticado;
import com.maragogi.maragobus.service.AnaliseSolicitacaoAdvertenciaService;
import com.maragogi.maragobus.service.SolicitacaoAdvertenciaService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(SolicitacaoAdvertenciaController.class)
@Import(CorsConfig.class)
@ActiveProfiles("curso-local")
class SolicitacaoAdvertenciaControllerTest {

    @MockitoBean
    private SolicitacaoAdvertenciaService solicitacaoService;

    @MockitoBean
    private AnaliseSolicitacaoAdvertenciaService analiseService;

    @Autowired
    private MockMvc mockMvc;

    private Authentication authMotorista(UUID motoristaId) {
        return new UsernamePasswordAuthenticationToken(
                new MotoristaAutenticado(motoristaId),
                null,
                List.of(new SimpleGrantedAuthority("ROLE_MOTORISTA"))
        );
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

    @Test
    void deveCriarSolicitacaoAdvertenciaComoMotorista() throws Exception {
        UUID motoristaId = UUID.randomUUID();
        UUID alunoId = UUID.randomUUID();
        UUID solicitacaoId = UUID.randomUUID();
        LocalDate dataFato = LocalDate.of(2026, 11, 27);
        LocalDateTime agora = LocalDateTime.of(2026, 11, 28, 10, 0);

        var response = new SolicitacaoAdvertenciaResponse(
                solicitacaoId,
                motoristaId,
                alunoId,
                dataFato,
                "Conduta inadequada no embarque",
                StatusSolicitacaoAdvertencia.PENDENTE,
                agora
        );

        when(solicitacaoService.solicitar(eq(motoristaId), any(CriacaoSolicitacaoAdvertenciaRequest.class)))
                .thenReturn(response);

        String body = """
                {
                  "alunoId": "%s",
                  "dataFato": "2026-11-27",
                  "descricao": "Conduta inadequada no embarque"
                }
                """.formatted(alunoId);

        mockMvc.perform(post("/api/solicitacoes-advertencia")
                        .with(csrf())
                        .with(authentication(authMotorista(motoristaId)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(solicitacaoId.toString()))
                .andExpect(jsonPath("$.status").value("PENDENTE"))
                .andExpect(jsonPath("$.dataFato").value("2026-11-27"))
                .andExpect(jsonPath("$.alunoId").value(alunoId.toString()));

        verify(solicitacaoService).solicitar(eq(motoristaId), any(CriacaoSolicitacaoAdvertenciaRequest.class));
    }

    @Test
    void deveRetornar400QuandoDescricaoEstiverEmBranco() throws Exception {
        UUID motoristaId = UUID.randomUUID();
        UUID alunoId = UUID.randomUUID();

        String body = """
                {
                  "alunoId": "%s",
                  "dataFato": "2026-11-27",
                  "descricao": "   "
                }
                """.formatted(alunoId);

        mockMvc.perform(post("/api/solicitacoes-advertencia")
                        .with(csrf())
                        .with(authentication(authMotorista(motoristaId)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(solicitacaoService);
    }

    @Test
    void deveRetornar400QuandoDataFatoEstiverAusente() throws Exception {
        UUID motoristaId = UUID.randomUUID();
        UUID alunoId = UUID.randomUUID();

        String body = """
                {
                  "alunoId": "%s",
                  "descricao": "Conduta inadequada"
                }
                """.formatted(alunoId);

        mockMvc.perform(post("/api/solicitacoes-advertencia")
                        .with(csrf())
                        .with(authentication(authMotorista(motoristaId)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(solicitacaoService);
    }

    @Test
    void deveRetornar403QuandoAlunoTentarCriarSolicitacao() throws Exception {
        UUID alunoId = UUID.randomUUID();

        String body = """
                {
                  "alunoId": "%s",
                  "dataFato": "2026-11-27",
                  "descricao": "Tentativa indevida"
                }
                """.formatted(alunoId);

        mockMvc.perform(post("/api/solicitacoes-advertencia")
                        .with(csrf())
                        .with(authentication(authAluno(alunoId)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden());

        verifyNoInteractions(solicitacaoService);
    }

    @Test
    void deveConsultarPendentesComoAdmin() throws Exception {
        UUID adminId = UUID.randomUUID();
        UUID solicitacaoId = UUID.randomUUID();
        UUID alunoId = UUID.randomUUID();
        UUID motoristaId = UUID.randomUUID();
        LocalDate dataFato = LocalDate.of(2026, 11, 27);
        LocalDateTime agora = LocalDateTime.of(2026, 11, 28, 10, 15);

        var item = new SolicitacaoAdvertenciaPendenteResponse(
                solicitacaoId,
                alunoId,
                "Aluno Teste",
                motoristaId,
                "Motorista Teste",
                dataFato,
                "Atraso reiterado",
                agora,
                StatusSolicitacaoAdvertencia.PENDENTE
        );
        var page = new PageImpl<>(List.of(item), PageRequest.of(0, 10), 1);

        when(analiseService.consultarPendentes(adminId, 0, 10)).thenReturn(page);

        mockMvc.perform(get("/api/solicitacoes-advertencia/pendentes")
                        .with(authentication(authAdmin(adminId))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(solicitacaoId.toString()))
                .andExpect(jsonPath("$.content[0].dataFato").value("2026-11-27"));

        verify(analiseService).consultarPendentes(adminId, 0, 10);
    }

    @Test
    void deveAprovarSolicitacaoComoAdmin() throws Exception {
        UUID adminId = UUID.randomUUID();
        UUID solicitacaoId = UUID.randomUUID();
        UUID advertenciaId = UUID.randomUUID();
        UUID suspensaoId = UUID.randomUUID();
        LocalDateTime agora = LocalDateTime.of(2026, 11, 28, 10, 20);

        var response = new AprovacaoSolicitacaoAdvertenciaResponse(
                solicitacaoId,
                StatusSolicitacaoAdvertencia.APROVADA,
                adminId,
                agora,
                "Terceira infração confirmada",
                advertenciaId,
                suspensaoId
        );

        when(analiseService.aprovar(adminId, solicitacaoId,
                new AprovacaoSolicitacaoAdvertenciaRequest(response.observacaoAnalise()))).thenReturn(response);

        String body = """
                {
                  "observacaoAnalise": "Terceira infração confirmada"
                }
                """;

        mockMvc.perform(post("/api/solicitacoes-advertencia/{id}/aprovar", solicitacaoId)
                        .with(csrf())
                        .with(authentication(authAdmin(adminId)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APROVADA"))
                .andExpect(jsonPath("$.advertenciaId").value(advertenciaId.toString()));
    }

    @Test
    void deveRecusarSolicitacaoComJustificativaComoAdmin() throws Exception {
        UUID adminId = UUID.randomUUID();
        UUID solicitacaoId = UUID.randomUUID();
        LocalDateTime agora = LocalDateTime.of(2026, 11, 28, 10, 25);

        var response = new RecusaSolicitacaoAdvertenciaResponse(
                solicitacaoId,
                StatusSolicitacaoAdvertencia.RECUSADA,
                adminId,
                agora,
                "Registro sem evidência suficiente"
        );

        when(analiseService.recusar(adminId, solicitacaoId,
                new RecusaSolicitacaoAdvertenciaRequest(response.observacaoAnalise()))).thenReturn(response);

        String body = """
                {
                  "observacaoAnalise": "Registro sem evidência suficiente"
                }
                """;

        mockMvc.perform(post("/api/solicitacoes-advertencia/{id}/recusar", solicitacaoId)
                        .with(csrf())
                        .with(authentication(authAdmin(adminId)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RECUSADA"))
                .andExpect(jsonPath("$.observacaoAnalise").value("Registro sem evidência suficiente"));
    }

    @Test
    void deveRetornar409QuandoRegraDeNegocioForViolada() throws Exception {
        UUID adminId = UUID.randomUUID();
        UUID solicitacaoId = UUID.randomUUID();

        when(analiseService.recusar(eq(adminId), eq(solicitacaoId), any(RecusaSolicitacaoAdvertenciaRequest.class)))
                .thenThrow(new RegraNegocioException("Somente solicitações pendentes podem ser recusadas."));

        String body = """
                {
                  "observacaoAnalise": "Justificativa válida"
                }
                """;

        mockMvc.perform(post("/api/solicitacoes-advertencia/{id}/recusar", solicitacaoId)
                        .with(csrf())
                        .with(authentication(authAdmin(adminId)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Somente solicitações pendentes podem ser recusadas."));
    }

    @Test
    void deveRetornar404QuandoSolicitacaoNaoExistir() throws Exception {
        UUID adminId = UUID.randomUUID();
        UUID solicitacaoId = UUID.randomUUID();

        when(analiseService.aprovar(eq(adminId), eq(solicitacaoId), any(AprovacaoSolicitacaoAdvertenciaRequest.class)))
                .thenThrow(new RecursoNaoEncontradoException("Solicitação de advertência não encontrada."));

        mockMvc.perform(post("/api/solicitacoes-advertencia/{id}/aprovar", solicitacaoId)
                        .with(csrf())
                        .with(authentication(authAdmin(adminId))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Solicitação de advertência não encontrada."));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"observacaoAnalise\":\"   \"}"})
    void rejeitaRecusaSemJustificativa(String corpo) throws Exception {
        mockMvc.perform(post("/api/solicitacoes-advertencia/{id}/recusar", UUID.randomUUID())
                        .with(authentication(authAdmin(UUID.randomUUID())))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(corpo))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(analiseService);
    }

    @Test
    void rejeitaAprovacaoComObservacaoEmBranco() throws Exception {
        mockMvc.perform(post("/api/solicitacoes-advertencia/{id}/aprovar", UUID.randomUUID())
                        .with(authentication(authAdmin(UUID.randomUUID())))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"observacaoAnalise\":\"   \"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(analiseService);
    }

    @Test
    void rejeitaPaginacaoInvalida() throws Exception {
        mockMvc.perform(get("/api/solicitacoes-advertencia/pendentes")
                        .with(authentication(authAdmin(UUID.randomUUID())))
                        .param("page", "-1"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(analiseService);
    }

    @Test
    void rejeitaRequisicaoSemAutenticacao() throws Exception {
        mockMvc.perform(get("/api/solicitacoes-advertencia/pendentes").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(solicitacaoService, analiseService);
    }

    @Test
    void rejeitaPostSemCorpo() throws Exception {
        mockMvc.perform(post("/api/solicitacoes-advertencia/{id}/recusar", UUID.randomUUID())
                        .with(authentication(authAdmin(UUID.randomUUID()))))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(solicitacaoService, analiseService);
    }
}