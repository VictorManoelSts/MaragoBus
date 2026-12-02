package com.maragogi.maragobus.config;

import com.maragogi.maragobus.controller.AuthController;
import com.maragogi.maragobus.controller.DistribuicaoAlunoController;
import com.maragogi.maragobus.dto.distribuicao.DistribuicaoAlunoResponse;
import com.maragogi.maragobus.entity.SessaoAutenticada;
import com.maragogi.maragobus.entity.Usuario;
import com.maragogi.maragobus.enums.EstadoOperacionalDistribuicao;
import com.maragogi.maragobus.enums.TipoUsuario;
import com.maragogi.maragobus.repository.SessaoAutenticadaRepository;
import com.maragogi.maragobus.repository.UsuarioRepository;
import com.maragogi.maragobus.security.AutenticacaoService;
import com.maragogi.maragobus.service.DistribuicaoTransporteService;
import com.maragogi.maragobus.service.UsuarioService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Regras declarativas de segurança de GET /api/alunos/distribuicao com a cadeia e o JWT reais. */
@WebMvcTest({AuthController.class, DistribuicaoAlunoController.class})
@Import({CorsConfig.class, JwtConfig.class, PasswordConfig.class, AutenticacaoService.class})
class DistribuicaoAlunoSecurityTest {
    private static final String ROTA = "/api/alunos/distribuicao";
    private static final String CPF = "52998224725";
    private static final String SENHA = "SenhaCorreta";

    @Autowired MockMvc mvc;
    @Autowired PasswordEncoder senhas;
    @MockitoBean UsuarioRepository usuarios;
    @MockitoBean SessaoAutenticadaRepository sessoes;
    @MockitoBean UsuarioService cadastro;
    @MockitoBean DistribuicaoTransporteService distribuicoes;

    @Test
    void exigeAutenticacao() throws Exception {
        mvc.perform(get(ROTA)).andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(jsonPath("$.codigo").value("NAO_AUTENTICADO"));
        mvc.perform(get(ROTA).header("Authorization", "Bearer invalido")).andExpect(status().isUnauthorized());
        mvc.perform(get(ROTA).header("Authorization", "Basic dXNlcjpwYXNz")).andExpect(status().isUnauthorized());
        verifyNoInteractions(distribuicoes);
    }

    @ParameterizedTest
    @EnumSource(value = TipoUsuario.class, names = {"MOTORISTA", "ADMIN"})
    void negaPerfisQueNaoSaoAluno(TipoUsuario perfil) throws Exception {
        usuario(perfil);
        mvc.perform(get(ROTA).header("Authorization", "Bearer " + token()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.codigo").value("ACESSO_NEGADO"));
        verifyNoInteractions(distribuicoes);
    }

    @Test
    void permiteAlunoEUsaSomenteAIdentidadeDoToken() throws Exception {
        var aluno = usuario(TipoUsuario.ALUNO);
        when(distribuicoes.consultarParaAluno(aluno.getId())).thenReturn(new DistribuicaoAlunoResponse(
                LocalDate.of(2026, 10, 14), EstadoOperacionalDistribuicao.SEM_PUBLICACAO, false,
                null, null, null, "Ainda não há distribuição divulgada para hoje."));

        mvc.perform(get(ROTA).param("alunoId", UUID.randomUUID().toString())
                        .param("faculdadeId", UUID.randomUUID().toString())
                        .param("data", "2020-01-01")
                        .header("Authorization", "Bearer " + token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estadoOperacional").value("SEM_PUBLICACAO"));
        verify(distribuicoes).consultarParaAluno(eq(aluno.getId()));
    }

    private Usuario usuario(TipoUsuario perfil) {
        var usuario = Usuario.builder().id(UUID.randomUUID()).tipoUsuario(perfil)
                .senha(senhas.encode(SENHA)).build();
        when(usuarios.buscarHashPorCpf(CPF)).thenReturn(Optional.of(usuario.getSenha()));
        when(usuarios.bloquearPorCpf(CPF)).thenReturn(Optional.of(usuario));
        when(usuarios.findById(usuario.getId())).thenReturn(Optional.of(usuario));
        when(sessoes.buscar(any(), eq(usuario.getId()))).thenAnswer(chamada -> Optional.of(
                new SessaoAutenticada(chamada.getArgument(0), usuario.getId(), Instant.now(),
                        Instant.now().plusSeconds(900), null)));
        return usuario;
    }

    private String token() throws Exception {
        return com.jayway.jsonpath.JsonPath.read(mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"cpf":"%s","senha":"%s"}
                                """.formatted(CPF, SENHA)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.accessToken");
    }
}
