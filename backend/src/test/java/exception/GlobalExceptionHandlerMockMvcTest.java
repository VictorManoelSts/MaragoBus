package com.maragogi.maragobus.exception;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.*;

import java.sql.SQLException;
import java.util.UUID;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(OutputCaptureExtension.class)
class GlobalExceptionHandlerMockMvcTest {

    private static final String CPF_FICTICIO = "11122233300";
    private static final String EMAIL_FICTICIO = "pessoa@example.test";
    private static final String TOKEN_FICTICIO = "jwt.ficticio.probe";
    private static final String HASH_FICTICIO = "$2a$10$abcdef1234567890SECRET";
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
            throw new DataIntegrityViolationException("Falha de integridade",
                    new SQLException("uk_curso_nome, CPF=" + CPF_FICTICIO + ", e-mail=" + EMAIL_FICTICIO, "23505"));
        }

        @GetMapping("/erro-inesperado")
        String erroInesperado() {
            throw new RuntimeException("Falha interna com hash " + HASH_FICTICIO,
                    new IllegalStateException("Authorization: Bearer " + TOKEN_FICTICIO));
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
    void deveRetornar409ParaConflitoDeNegocioEIntegridadeSemVazarSql(CapturedOutput logs) throws Exception {
        mockMvc.perform(get("/api/erro-probe/conflito-negocio"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("CONFLITO_NEGOCIO"))
                .andExpect(jsonPath("$.mensagem").value("Já existe um curso com este nome."));

        String correlationId = UUID.randomUUID().toString();
        mockMvc.perform(get("/api/erro-probe/conflito-integridade")
                        .header(GlobalExceptionHandler.HEADER_CORRELATION_ID, correlationId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("CONFLITO_INTEGRIDADE"))
                .andExpect(jsonPath("$.correlationId").value(correlationId))
                .andExpect(content().string(not(containsString("uk_curso_nome"))));

        assertTrue(logs.getAll().contains("Conflito de integridade [correlationId=" + correlationId + "]"));
        assertTrue(logs.getAll().contains("sqlState=23505"));
        assertFalse(logs.getAll().contains("uk_curso_nome"));
        assertFalse(logs.getAll().contains(CPF_FICTICIO));
        assertFalse(logs.getAll().contains(EMAIL_FICTICIO));
    }

    @Test
    void deveRetornar500SeguroSemStackTraceOuHashDeSenha(CapturedOutput logs) throws Exception {
        mockMvc.perform(get("/api/erro-probe/erro-inesperado")
                        .header(GlobalExceptionHandler.HEADER_CORRELATION_ID, EMAIL_FICTICIO))
                .andExpect(status().isInternalServerError())
                .andExpect(header().string(GlobalExceptionHandler.HEADER_CORRELATION_ID, EMAIL_FICTICIO))
                .andExpect(jsonPath("$.codigo").value("ERRO_INTERNO"))
                .andExpect(jsonPath("$.correlationId").value(EMAIL_FICTICIO))
                .andExpect(content().string(not(containsString("$2a$10$"))))
                .andExpect(content().string(not(containsString("SECRET"))))
                .andExpect(content().string(not(containsString("RuntimeException"))))
                .andExpect(content().string(not(containsString("ErroProbeController"))));

        assertTrue(logs.getAll().contains("Erro interno inesperado"));
        assertTrue(logs.getAll().contains("RuntimeException"));
        assertFalse(logs.getAll().contains(EMAIL_FICTICIO));
        assertFalse(logs.getAll().contains(HASH_FICTICIO));
        assertFalse(logs.getAll().contains(TOKEN_FICTICIO));
        assertFalse(logs.getAll().contains("ErroProbeController.erroInesperado"));
    }
}
