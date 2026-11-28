package com.maragogi.maragobus.controller;

import com.maragogi.maragobus.dto.aviso.AvisoAdministrativoResponse;
import com.maragogi.maragobus.dto.aviso.AvisoAlunoResponse;
import com.maragogi.maragobus.dto.aviso.CriacaoAvisoAdministrativoRequest;
import com.maragogi.maragobus.enums.EscopoAviso;
import com.maragogi.maragobus.exception.RecursoNaoEncontradoException;
import com.maragogi.maragobus.exception.RegraNegocioException;
import com.maragogi.maragobus.security.AlunoAutenticado;
import com.maragogi.maragobus.service.AvisoAdministrativoService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.MethodParameter;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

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
class AvisoAdministrativoControllerTest {

    @Mock
    private AvisoAdministrativoService avisoAdministrativoService;

    @InjectMocks
    private AvisoAdministrativoController controller;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        HandlerMethodArgumentResolver authenticationResolver = new HandlerMethodArgumentResolver() {
            @Override
            public boolean supportsParameter(MethodParameter parameter) {
                return Authentication.class.isAssignableFrom(parameter.getParameterType());
            }

            @Override
            public Object resolveArgument(
                    MethodParameter parameter,
                    ModelAndViewContainer mavContainer,
                    NativeWebRequest webRequest,
                    WebDataBinderFactory binderFactory) {
                if (SecurityContextHolder.getContext().getAuthentication() != null) {
                    return SecurityContextHolder.getContext().getAuthentication();
                }
                return webRequest.getUserPrincipal();
            }
        };

        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setCustomArgumentResolvers(authenticationResolver)
                .build();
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

    private AvisoAdministrativoResponse adminResponse(UUID avisoId, UUID adminId, boolean arquivado) {
        return new AvisoAdministrativoResponse(
                avisoId,
                "Aviso Teste",
                "Conteudo do aviso",
                EscopoAviso.GERAL,
                null,
                null,
                adminId,
                "Admin Teste",
                LocalDateTime.of(2026, 11, 28, 10, 0),
                arquivado,
                arquivado ? LocalDateTime.of(2026, 11, 28, 12, 0) : null,
                arquivado ? adminId : null,
                arquivado ? "Admin Teste" : null
        );
    }

    private AvisoAlunoResponse alunoResponse(UUID avisoId, boolean lido) {
        return new AvisoAlunoResponse(
                avisoId,
                "Aviso Aluno",
                "Conteudo para aluno",
                EscopoAviso.GERAL,
                null,
                null,
                LocalDateTime.of(2026, 11, 28, 10, 0),
                lido,
                lido ? LocalDateTime.of(2026, 11, 28, 11, 0) : null
        );
    }

    @Test
    void devePublicarAvisoComoAdmin() throws Exception {
        UUID adminId = UUID.randomUUID();
        UUID avisoId = UUID.randomUUID();
        var response = adminResponse(avisoId, adminId, false);

        when(avisoAdministrativoService.publicar(eq(adminId), any(CriacaoAvisoAdministrativoRequest.class)))
                .thenReturn(response);

        String body = """
                {
                  "titulo": "Aviso Teste",
                  "conteudo": "Conteudo do aviso",
                  "escopo": "GERAL",
                  "faculdadeDestinoId": null
                }
                """;

        mockMvc.perform(post("/api/avisos")
                        .principal(authAdmin(adminId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(avisoId.toString()))
                .andExpect(jsonPath("$.titulo").value("Aviso Teste"));

        verify(avisoAdministrativoService).publicar(eq(adminId), any(CriacaoAvisoAdministrativoRequest.class));
    }

    @Test
    void deveRetornar403QuandoAlunoTentarPublicarAviso() throws Exception {
        UUID alunoId = UUID.randomUUID();
        String body = """
                {
                  "titulo": "Aviso Teste",
                  "conteudo": "Conteudo do aviso",
                  "escopo": "GERAL"
                }
                """;

        mockMvc.perform(post("/api/avisos")
                        .principal(authAluno(alunoId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden());

        verifyNoInteractions(avisoAdministrativoService);
    }

    @Test
    void deveConsultarAvisosParaAdministracao() throws Exception {
        UUID adminId = UUID.randomUUID();
        UUID avisoId = UUID.randomUUID();
        var page = new PageImpl<>(List.of(adminResponse(avisoId, adminId, true)), PageRequest.of(0, 10), 1);

        when(avisoAdministrativoService.consultarParaAdministracao(adminId, true, 0, null)).thenReturn(page);

        mockMvc.perform(get("/api/avisos")
                        .principal(authAdmin(adminId))
                        .param("incluirArquivados", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(avisoId.toString()))
                .andExpect(jsonPath("$.content[0].arquivado").value(true));

        verify(avisoAdministrativoService).consultarParaAdministracao(adminId, true, 0, null);
    }

    @Test
    void deveArquivarAvisoComoAdmin() throws Exception {
        UUID adminId = UUID.randomUUID();
        UUID avisoId = UUID.randomUUID();
        var response = adminResponse(avisoId, adminId, true);

        when(avisoAdministrativoService.arquivar(adminId, avisoId)).thenReturn(response);

        mockMvc.perform(post("/api/avisos/{id}/arquivar", avisoId)
                        .principal(authAdmin(adminId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.arquivado").value(true));

        verify(avisoAdministrativoService).arquivar(adminId, avisoId);
    }

    @Test
    void deveConsultarAvisosParaAluno() throws Exception {
        UUID alunoId = UUID.randomUUID();
        UUID avisoId = UUID.randomUUID();
        var page = new PageImpl<>(List.of(alunoResponse(avisoId, false)), PageRequest.of(0, 10), 1);

        when(avisoAdministrativoService.consultarParaAluno(alunoId, 0, null)).thenReturn(page);

        mockMvc.perform(get("/api/avisos/aluno")
                        .principal(authAluno(alunoId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(avisoId.toString()))
                .andExpect(jsonPath("$.content[0].lido").value(false));

        verify(avisoAdministrativoService).consultarParaAluno(alunoId, 0, null);
    }

    @Test
    void deveMarcarAvisoComoLidoComoAluno() throws Exception {
        UUID alunoId = UUID.randomUUID();
        UUID avisoId = UUID.randomUUID();
        var response = alunoResponse(avisoId, true);

        when(avisoAdministrativoService.marcarComoLido(alunoId, avisoId)).thenReturn(response);

        mockMvc.perform(post("/api/avisos/{id}/leitura", avisoId)
                        .principal(authAluno(alunoId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lido").value(true));

        verify(avisoAdministrativoService).marcarComoLido(alunoId, avisoId);
    }

    @Test
    void deveRetornar409EmViolacaoDeRegraDeNegocio() throws Exception {
        UUID adminId = UUID.randomUUID();
        UUID avisoId = UUID.randomUUID();

        when(avisoAdministrativoService.arquivar(adminId, avisoId))
                .thenThrow(new RegraNegocioException("O aviso ja esta arquivado."));

        mockMvc.perform(post("/api/avisos/{id}/arquivar", avisoId)
                        .principal(authAdmin(adminId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("O aviso ja esta arquivado."));
    }

    @Test
    void deveRetornar404QuandoAvisoNaoExistir() throws Exception {
        UUID adminId = UUID.randomUUID();
        UUID avisoId = UUID.randomUUID();

        when(avisoAdministrativoService.arquivar(adminId, avisoId))
                .thenThrow(new RecursoNaoEncontradoException("Aviso nao encontrado."));

        mockMvc.perform(post("/api/avisos/{id}/arquivar", avisoId)
                        .principal(authAdmin(adminId)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Aviso nao encontrado."));
    }
}