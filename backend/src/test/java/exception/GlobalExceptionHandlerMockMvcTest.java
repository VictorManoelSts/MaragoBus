package com.maragogi.maragobus.exception;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class GlobalExceptionHandlerMockMvcTest {

    private MockMvc mockMvc;

    record PayloadTeste(@NotBlank(message = "O nome é obrigatório.") String nome) {
    }

    @RestController
    @RequestMapping("/api/erro-probe")
    static class ErroProbeController {

        @PostMapping("/validacao")
        String validar(@Valid @RequestBody PayloadTeste payload) {
            return payload.nome();
        }

        @GetMapping("/uuid/{id}")
        String buscarPorUuid(@PathVariable UUID id) {
            return id.toString();
        }

        @GetMapping("/nao-encontrado")
        String naoEncontrado() {
            throw new RecursoNaoEncontradoException("Curso não encontrado.");
        }

        @GetMapping("/conflito-negocio")
        String conflitoNegocio() {
            throw new RegraNegocioException("Já existe um curso com este nome.");
        }

        @GetMapping("/conflito-integridade")
        String conflitoIntegridade() {
            throw new DataIntegrityViolationException("duplicate key value violates unique constraint uk_curso_nome");
        }

        @GetMapping("/erro-inesperado")
        String erroInesperado() {
            throw new RuntimeException("Falha SQL interna com hash $2a$10$abcdef1234567890SECRET");
        }
    }

    @BeforeEach
    void configurar() {
        mockMvc = MockMvcBuilders.standaloneSetup(new ErroProbeController())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void deveRetornar400ParaJsonInvalido() throws Exception {
        mockMvc.perform(post("/api/erro-probe/validacao")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nome\": "))
                .andExpect(status().isBadRequest())
                .andExpect(header().exists(GlobalExceptionHandler.HEADER_CORRELATION_ID))
                .andExpect(jsonPath("$.codigo").value("PAYLOAD_INVALIDO"))
                .andExpect(jsonPath("$.mensagem").isNotEmpty())
                .andExpect(jsonPath("$.instante").isNotEmpty())
                .andExpect(jsonPath("$.correlationId").isNotEmpty());
    }

    @Test
    void deveRetornar400ParaUuidMalformado() throws Exception {
        mockMvc.perform(get("/api/erro-probe/uuid/nao-eh-um-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("PARAMETRO_INVALIDO"))
                .andExpect(jsonPath("$.detalhes[0].campo").value("id"))
                .andExpect(jsonPath("$.correlationId").isNotEmpty());
    }

    @Test
    void deveRetornar400ComDetalhesParaBeanValidation() throws Exception {
        mockMvc.perform(post("/api/erro-probe/validacao")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nome\": \"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("VALIDACAO_INVALIDA"))
                .andExpect(jsonPath("$.detalhes[0].campo").value("nome"))
                .andExpect(jsonPath("$.detalhes[0].mensagem").value("O nome é obrigatório."));
    }

    @Test
    void deveRetornar404ParaEntidadeInexistente() throws Exception {
        mockMvc.perform(get("/api/erro-probe/nao-encontrado")
                        .header(GlobalExceptionHandler.HEADER_CORRELATION_ID, "corr-404-teste"))
                .andExpect(status().isNotFound())
                .andExpect(header().string(GlobalExceptionHandler.HEADER_CORRELATION_ID, "corr-404-teste"))
                .andExpect(jsonPath("$.codigo").value("RECURSO_NAO_ENCONTRADO"))
                .andExpect(jsonPath("$.mensagem").value("Curso não encontrado."))
                .andExpect(jsonPath("$.correlationId").value("corr-404-teste"));
    }

    @Test
    void deveRetornar409ParaConflitoDeNegocioEIntegridadeSemVazarSql() throws Exception {
        mockMvc.perform(get("/api/erro-probe/conflito-negocio"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("CONFLITO_NEGOCIO"))
                .andExpect(jsonPath("$.mensagem").value("Já existe um curso com este nome."));

        mockMvc.perform(get("/api/erro-probe/conflito-integridade"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("CONFLITO_INTEGRIDADE"))
                .andExpect(content().string(not(containsString("uk_curso_nome"))));
    }

    @Test
    void deveRetornar500SeguroSemStackTraceOuHashDeSenha() throws Exception {
        mockMvc.perform(get("/api/erro-probe/erro-inesperado"))
                .andExpect(status().isInternalServerError())
                .andExpect(header().exists(GlobalExceptionHandler.HEADER_CORRELATION_ID))
                .andExpect(jsonPath("$.codigo").value("ERRO_INTERNO"))
                .andExpect(jsonPath("$.correlationId").isNotEmpty())
                .andExpect(content().string(not(containsString("$2a$10$"))))
                .andExpect(content().string(not(containsString("SECRET"))))
                .andExpect(content().string(not(containsString("RuntimeException"))))
                .andExpect(content().string(not(containsString("ErroProbeController"))));
    }
}