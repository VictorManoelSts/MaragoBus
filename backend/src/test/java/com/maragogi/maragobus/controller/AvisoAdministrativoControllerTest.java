package com.maragogi.maragobus.controller;

import com.maragogi.maragobus.dto.aviso.*;
import com.maragogi.maragobus.enums.EscopoAviso;
import com.maragogi.maragobus.exception.RecursoNaoEncontradoException;
import com.maragogi.maragobus.exception.RegraNegocioException;
import com.maragogi.maragobus.service.AvisoAdministrativoService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = AvisoAdministrativoController.class)
@Import(AvisoAdministrativoControllerTest.TestSecurityConfig.class)
@ActiveProfiles("curso-local")
class AvisoAdministrativoControllerTest {

    @TestConfiguration
    @EnableMethodSecurity
    static class TestSecurityConfig {
        @Bean
        SecurityFilterChain testSecurityFilterChain(HttpSecurity http) throws Exception {
            return http
                    .csrf(AbstractHttpConfigurer::disable)
                    .authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                    .build();
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AvisoAdministrativoService avisoAdministrativoService;

    @Test
    void deveRetornar403QuandoAlunoTentaPublicarAviso() throws Exception {
        UUID alunoId = UUID.randomUUID();

        mockMvc.perform(post("/api/avisos")
                        .with(authentication(auth(alunoId, "ROLE_ALUNO")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "titulo": "Aviso bloqueado",
                                  "conteudo": "Tentativa indevida de publicacao.",
                                  "escopo": "GERAL"
                                }
                                """))
                .andExpect(status().isForbidden());
    }

    @Test
    void devePublicarAvisoComoAdminRetornando201() throws Exception {
        UUID adminId = UUID.randomUUID();
        UUID avisoId = UUID.randomUUID();
        AvisoAdministrativoResponse resposta = exemploAdmin(avisoId, adminId, false);

        when(avisoAdministrativoService.publicar(eq(adminId), any(CriacaoAvisoAdministrativoRequest.class)))
                .thenReturn(resposta);

        mockMvc.perform(post("/api/avisos")
                        .with(authentication(auth(adminId, "ROLE_ADMIN")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "titulo": "Manutencao programada",
                                  "conteudo": "Linhas operara em horario especial amanha.",
                                  "escopo": "GERAL"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(avisoId.toString()))
                .andExpect(jsonPath("$.escopo").value("GERAL"));
    }

    @Test
    void deveEditarAvisoComoAdminRetornando200() throws Exception {
        UUID adminId = UUID.randomUUID();
        UUID avisoId = UUID.randomUUID();
        AvisoAdministrativoResponse resposta = exemploAdmin(avisoId, adminId, false);

        when(avisoAdministrativoService.editar(eq(adminId), eq(avisoId), any(EdicaoAvisoAdministrativoRequest.class)))
                .thenReturn(resposta);

        mockMvc.perform(put("/api/avisos/{id}", avisoId)
                        .with(authentication(auth(adminId, "ROLE_ADMIN")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "titulo": "Titulo editado",
                                  "conteudo": "Conteudo atualizado do aviso.",
                                  "escopo": "GERAL"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(avisoId.toString()));
    }

    @Test
    void deveConsultarHistoricoComoAdminRetornando200() throws Exception {
        UUID adminId = UUID.randomUUID();
        UUID avisoId = UUID.randomUUID();
        HistoricoVersaoAvisoResponse versao = new HistoricoVersaoAvisoResponse(
                UUID.randomUUID(),
                avisoId,
                1,
                "Versao 1",
                "Conteudo v1",
                EscopoAviso.GERAL,
                null,
                null,
                null,
                adminId,
                "Coordenação",
                LocalDateTime.of(2026, 11, 29, 17, 0)
        );

        when(avisoAdministrativoService.consultarHistorico(adminId, avisoId))
                .thenReturn(List.of(versao));

        mockMvc.perform(get("/api/avisos/{id}/historico", avisoId)
                        .with(authentication(auth(adminId, "ROLE_ADMIN"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].numeroVersao").value(1))
                .andExpect(jsonPath("$[0].titulo").value("Versao 1"));
    }

    @Test
    void deveRetornar409QuandoRegraDeNegocioFalharAoArquivar() throws Exception {
        UUID adminId = UUID.randomUUID();
        UUID avisoId = UUID.randomUUID();

        when(avisoAdministrativoService.arquivar(adminId, avisoId))
                .thenThrow(new RegraNegocioException("O aviso já está arquivado."));

        mockMvc.perform(post("/api/avisos/{id}/arquivar", avisoId)
                        .with(authentication(auth(adminId, "ROLE_ADMIN"))))
                .andExpect(status().isConflict());
    }

    @Test
    void deveRetornar404QuandoAvisoNaoExistirAoMarcarLido() throws Exception {
        UUID alunoId = UUID.randomUUID();
        UUID avisoId = UUID.randomUUID();

        when(avisoAdministrativoService.marcarComoLido(alunoId, avisoId))
                .thenThrow(new RecursoNaoEncontradoException("Aviso não encontrado."));

        mockMvc.perform(post("/api/avisos/{id}/leitura", avisoId)
                        .with(authentication(auth(alunoId, "ROLE_ALUNO"))))
                .andExpect(status().isNotFound());
    }

    @Test
    void deveListarAvisosSegmentadosDoAlunoComPaginacao() throws Exception {
        UUID alunoId = UUID.randomUUID();
        AvisoAlunoResponse item = exemploAluno(UUID.randomUUID(), false);

        when(avisoAdministrativoService.consultarParaAluno(eq(alunoId), eq(0), isNull()))
                .thenReturn(new PageImpl<>(List.of(item), PageRequest.of(0, 10), 1));

        mockMvc.perform(get("/api/avisos/aluno")
                        .with(authentication(auth(alunoId, "ROLE_ALUNO"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].titulo").value("Aviso para alunos"))
                .andExpect(jsonPath("$.content[0].lido").value(false));
    }

    private UsernamePasswordAuthenticationToken auth(UUID usuarioId, String role) {
        return new UsernamePasswordAuthenticationToken(
                usuarioId,
                null,
                List.of(new SimpleGrantedAuthority(role))
        );
    }

    private AvisoAdministrativoResponse exemploAdmin(UUID avisoId, UUID adminId, boolean arquivado) {
        return new AvisoAdministrativoResponse(
                avisoId,
                "Manutencao programada",
                "Linhas operara em horario especial amanha.",
                EscopoAviso.GERAL,
                null,
                null,
                adminId,
                "Coordenação",
                LocalDateTime.of(2026, 11, 29, 17, 0),
                null,
                arquivado,
                arquivado ? LocalDateTime.of(2026, 11, 29, 17, 5) : null,
                arquivado ? adminId : null,
                arquivado ? "Coordenação" : null
        );
    }

    private AvisoAlunoResponse exemploAluno(UUID avisoId, boolean lido) {
        return new AvisoAlunoResponse(
                avisoId,
                "Aviso para alunos",
                "Conteudo segmentado.",
                EscopoAviso.POR_FACULDADE,
                UUID.randomUUID(),
                "Faculdade Central",
                LocalDateTime.of(2026, 11, 29, 17, 0),
                null,
                lido,
                lido ? LocalDateTime.of(2026, 11, 29, 17, 10) : null
        );
    }
}