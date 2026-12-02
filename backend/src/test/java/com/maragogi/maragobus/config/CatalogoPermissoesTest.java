package com.maragogi.maragobus.config;

import com.maragogi.maragobus.controller.CatalogoController;
import com.maragogi.maragobus.controller.CursoController;
import com.maragogi.maragobus.controller.CursoOfertadoController;
import com.maragogi.maragobus.controller.FaculdadeController;
import com.maragogi.maragobus.controller.PontoEmbarqueController;
import com.maragogi.maragobus.service.CatalogoService;
import com.maragogi.maragobus.service.CursoService;
import com.maragogi.maragobus.service.CursoOfertadoService;
import com.maragogi.maragobus.service.FaculdadeService;
import com.maragogi.maragobus.service.PontoEmbarqueService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpMethod;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({CatalogoController.class, CursoController.class, CursoOfertadoController.class,
        FaculdadeController.class, PontoEmbarqueController.class})
@Import(CorsConfig.class)
class CatalogoPermissoesTest {
    private static final String OFERTAS = "/api/catalogo/cursos-ofertados";
    private static final String PONTOS = "/api/catalogo/pontos-embarque";

    @Autowired MockMvc mvc;
    @MockitoBean CatalogoService catalogo;
    @MockitoBean CursoService cursos;
    @MockitoBean CursoOfertadoService ofertas;
    @MockitoBean FaculdadeService faculdades;
    @MockitoBean PontoEmbarqueService pontos;
    @MockitoBean JwtDecoder decoder;

    @BeforeEach
    void configurarListagens() {
        when(catalogo.listarOfertas(any(), isNull())).thenReturn(Page.empty());
        when(catalogo.listarPontos(any(), eq(""))).thenReturn(Page.empty());
        when(cursos.listar(any(), anyBoolean())).thenReturn(Page.empty());
        when(ofertas.listar(any(), anyBoolean(), isNull())).thenReturn(Page.empty());
        when(faculdades.listar(any(), anyBoolean())).thenReturn(Page.empty());
        when(pontos.listar(any(), anyBoolean())).thenReturn(Page.empty());
    }

    @Test
    void autorizaSomenteOsConsumidoresPrevistos() throws Exception {
        when(decoder.decode("token-invalido")).thenThrow(new BadJwtException("Token invalido"));
        mvc.perform(get(OFERTAS)).andExpect(status().isOk());
        mvc.perform(get(OFERTAS).with(user("aluno").roles("ALUNO"))).andExpect(status().isOk());
        mvc.perform(get(PONTOS).with(user("aluno").roles("ALUNO"))).andExpect(status().isOk());
        mvc.perform(get(PONTOS)).andExpect(status().isUnauthorized());
        mvc.perform(get(OFERTAS).with(user("motorista").roles("MOTORISTA"))).andExpect(status().isForbidden());
        mvc.perform(get(PONTOS).with(user("motorista").roles("MOTORISTA"))).andExpect(status().isForbidden());
        mvc.perform(get(OFERTAS).header("Authorization", "Bearer token-invalido"))
                .andExpect(status().isUnauthorized());
    }

    @ParameterizedTest
    @ValueSource(strings = {OFERTAS, PONTOS})
    void rejeitaMetodosDeEscrita(String rota) throws Exception {
        for (var metodo : new HttpMethod[]{HttpMethod.POST, HttpMethod.PUT, HttpMethod.PATCH, HttpMethod.DELETE}) {
            mvc.perform(request(metodo, rota)).andExpect(status().isUnauthorized());
            mvc.perform(request(metodo, rota).with(user("admin").roles("ADMIN")))
                    .andExpect(status().isForbidden());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/cursos", "/api/faculdades", "/api/cursos-ofertados", "/api/pontos-embarque"})
    void mantemRotasAdministrativasRestritas(String rota) throws Exception {
        mvc.perform(get(rota)).andExpect(status().isUnauthorized());
        mvc.perform(post(rota).with(user("aluno").roles("ALUNO"))).andExpect(status().isForbidden());
        mvc.perform(get(rota).with(user("aluno").roles("ALUNO"))).andExpect(status().isForbidden());
        mvc.perform(get(rota).with(user("admin").roles("ADMIN"))).andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {OFERTAS, PONTOS})
    void rejeitaPaginacaoInvalida(String rota) throws Exception {
        mvc.perform(get(rota).param("size", "101").with(user("aluno").roles("ALUNO")))
                .andExpect(status().isBadRequest());
        mvc.perform(get(rota).param("page", "-1").with(user("aluno").roles("ALUNO")))
                .andExpect(status().isBadRequest());
    }
}

