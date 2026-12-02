package com.maragogi.maragobus.controller;

import com.maragogi.maragobus.config.CorsConfig;
import com.maragogi.maragobus.dto.datasemfuncionamento.CadastroDataSemFuncionamentoRequest;
import com.maragogi.maragobus.dto.datasemfuncionamento.DataSemFuncionamentoResponse;
import com.maragogi.maragobus.dto.datasemfuncionamento.HistoricoDataSemFuncionamentoResponse;
import com.maragogi.maragobus.enums.EstadoDataSemFuncionamento;
import com.maragogi.maragobus.enums.TipoEventoDataSemFuncionamento;
import com.maragogi.maragobus.exception.RecursoNaoEncontradoException;
import com.maragogi.maragobus.exception.RegraNegocioException;
import com.maragogi.maragobus.service.DataSemFuncionamentoService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(DataSemFuncionamentoController.class)
@Import(CorsConfig.class)
@ActiveProfiles("curso-local")
class DataSemFuncionamentoControllerTest {

    private static final String ROTA = "/api/datas-sem-funcionamento";
    private static final UUID ADMIN = UUID.randomUUID();
    private static final UUID ID = UUID.randomUUID();
    private static final LocalDate DATA = LocalDate.of(2030, 1, 2);
    private static final CadastroDataSemFuncionamentoRequest DADOS =
            new CadastroDataSemFuncionamentoRequest(DATA, "Feriado");
    private static final DataSemFuncionamentoResponse RESPOSTA =
            new DataSemFuncionamentoResponse(ID, DATA, "Feriado", ADMIN, "Admin Teste",
                    DATA.minusDays(1).atStartOfDay(), EstadoDataSemFuncionamento.ATIVA, null, null, null, 0L, 1, 0);
    private static final HistoricoDataSemFuncionamentoResponse EVENTO =
            new HistoricoDataSemFuncionamentoResponse(UUID.randomUUID(), ID, DATA,
                    TipoEventoDataSemFuncionamento.REATIVACAO, EstadoDataSemFuncionamento.ATIVA,
                    EstadoDataSemFuncionamento.REATIVADA, "Reativada", "Feriado", ADMIN, "Admin Teste",
                    DATA.minusDays(1).atStartOfDay(), 0, 0);
    private static final String JSON = """
            {"data":"2030-01-02","motivo":"Feriado","adminId":"00000000-0000-0000-0000-000000000001"}
            """;

    @Autowired private MockMvc mvc;
    @MockitoBean private DataSemFuncionamentoService service;

    @Test
    void cadastraComIdentidadeDoPrincipal() throws Exception {
        when(service.cadastrar(ADMIN, DADOS)).thenReturn(RESPOSTA);
        mvc.perform(post(ROTA).with(admin()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(JSON))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", ROTA + "/" + ID))
                .andExpect(jsonPath("$.administradorResponsavelId").value(ADMIN.toString()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"data\":\"2030-01-02\",\"motivo\":\" \"}", "{\"data\":\"invalida\"}"})
    void rejeitaCadastroInvalido(String json) throws Exception {
        mvc.perform(post(ROTA).with(admin()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Data duplicada.", "Data passada."})
    void mapeiaConflitoDeCadastro(String mensagem) throws Exception {
        when(service.cadastrar(ADMIN, DADOS)).thenThrow(new RegraNegocioException(mensagem));
        mvc.perform(post(ROTA).with(admin()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(mensagem));
    }

    @Test
    void listaComPaginacao() throws Exception {
        when(service.consultarTodas(ADMIN, 1, 2, null))
                .thenReturn(new PageImpl<>(List.of(RESPOSTA), PageRequest.of(1, 2), 3));
        mvc.perform(get(ROTA).with(admin()).param("page", "1").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(3))
                .andExpect(jsonPath("$.content[0].id").value(ID.toString()));
    }

    @Test
    void rejeitaPaginacaoInvalida() throws Exception {
        mvc.perform(get(ROTA).with(admin()).param("size", "51")).andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void consultaPorUuid() throws Exception {
        when(service.consultarPorId(ADMIN, ID)).thenReturn(RESPOSTA);
        mvc.perform(get(ROTA + "/{id}", ID).with(admin(ADMIN.toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(ID.toString()));
    }

    @Test
    void retorna404ParaBloqueioInexistente() throws Exception {
        when(service.consultarPorId(ADMIN, ID)).thenThrow(new RecursoNaoEncontradoException("Data inexistente."));
        doThrow(new RecursoNaoEncontradoException("Data inexistente.")).when(service).reativar(ADMIN, ID, null);
        mvc.perform(get(ROTA + "/{id}", ID).with(admin())).andExpect(status().isNotFound());
        mvc.perform(put(ROTA + "/{id}/reativacao", ID).with(admin()).with(csrf()))
                .andExpect(status().isNotFound());
    }

    @Test
    void reativaData() throws Exception {
        mvc.perform(put(ROTA + "/{id}/reativacao", ID).with(admin()).with(csrf()))
                .andExpect(status().isNoContent());
        verify(service).reativar(ADMIN, ID, null);
    }

    @Test
    void rejeitaReativacaoDeDataPassada() throws Exception {
        doThrow(new RegraNegocioException("Data passada.")).when(service).reativar(ADMIN, ID, null);
        mvc.perform(put(ROTA + "/{id}/reativacao", ID).with(admin()).with(csrf()))
                .andExpect(status().isConflict());
    }

    @Test
    void reativaDataComMotivoInformado() throws Exception {
        mvc.perform(put(ROTA + "/{id}/reativacao", ID).with(admin()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"motivo\":\"Feriado cancelado\"}"))
                .andExpect(status().isNoContent());
        verify(service).reativar(ADMIN, ID, "Feriado cancelado");
    }

    @Test
    void rejeitaMotivoDeReativacaoMuitoLongo() throws Exception {
        String json = "{\"motivo\":\"" + "x".repeat(501) + "\"}";
        mvc.perform(put(ROTA + "/{id}/reativacao", ID).with(admin()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isBadRequest());
        verify(service, never()).reativar(ADMIN, ID, "x".repeat(501));
    }

    @Test
    void mapeiaReativacaoRepetidaParaConflito() throws Exception {
        doThrow(new RegraNegocioException("A data sem funcionamento já está reativada."))
                .when(service).reativar(ADMIN, ID, null);
        mvc.perform(put(ROTA + "/{id}/reativacao", ID).with(admin()).with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("A data sem funcionamento já está reativada."));
    }

    @Test
    void filtraListagemPorEstado() throws Exception {
        when(service.consultarTodas(ADMIN, 0, 10, EstadoDataSemFuncionamento.REATIVADA))
                .thenReturn(new PageImpl<>(List.of(RESPOSTA), PageRequest.of(0, 10), 1));
        mvc.perform(get(ROTA).with(admin()).param("estado", "REATIVADA"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].estado").value("ATIVA"));
        mvc.perform(get(ROTA).with(admin()).param("estado", "INEXISTENTE"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void consultaHistoricoPaginado() throws Exception {
        when(service.consultarHistorico(ADMIN, ID, 0, 10))
                .thenReturn(new PageImpl<>(List.of(EVENTO), PageRequest.of(0, 10), 1));
        mvc.perform(get(ROTA + "/{id}/historico", ID).with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].tipoEvento").value("REATIVACAO"))
                .andExpect(jsonPath("$.content[0].estadoAnterior").value("ATIVA"))
                .andExpect(jsonPath("$.content[0].estadoNovo").value("REATIVADA"));
        mvc.perform(get(ROTA + "/{id}/historico", ID).with(user(ADMIN.toString()).roles("ALUNO")))
                .andExpect(status().isForbidden());
    }

    @Test
    void exigeAutenticacao() throws Exception {
        mvc.perform(get(ROTA).header("Accept", "application/json"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    @Test
    void rejeitaUsuarioSemPapelOuPrincipalValido() throws Exception {
        mvc.perform(get(ROTA).with(user(ADMIN.toString()).roles("ALUNO"))).andExpect(status().isForbidden());
        mvc.perform(get(ROTA).with(user("admin").roles("ADMIN"))).andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }

    @Test
    void rejeitaAdminInativo() throws Exception {
        when(service.consultarTodas(ADMIN, 0, 10, null)).thenThrow(new AccessDeniedException("Administrador inativo."));
        mvc.perform(get(ROTA).with(admin())).andExpect(status().isForbidden());
    }

    private RequestPostProcessor admin() {
        return admin(ADMIN);
    }

    private RequestPostProcessor admin(Object principal) {
        return authentication(new UsernamePasswordAuthenticationToken(
                principal, null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
    }
}
