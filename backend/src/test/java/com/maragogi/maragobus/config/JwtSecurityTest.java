package com.maragogi.maragobus.config;

import com.maragogi.maragobus.controller.AuthController;
import com.maragogi.maragobus.controller.CursoController;
import com.maragogi.maragobus.entity.Usuario;
import com.maragogi.maragobus.repository.SessaoAutenticadaRepository;
import com.maragogi.maragobus.entity.SessaoAutenticada;
import com.maragogi.maragobus.enums.TipoUsuario;
import com.maragogi.maragobus.repository.UsuarioRepository;
import com.maragogi.maragobus.security.AutenticacaoService;
import com.maragogi.maragobus.service.CursoService;
import com.maragogi.maragobus.service.UsuarioService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import javax.crypto.spec.SecretKeySpec;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest({AuthController.class, CursoController.class})
@Import({CorsConfig.class, JwtConfig.class, PasswordConfig.class, AutenticacaoService.class})
class JwtSecurityTest {
    private static final String CPF = "52998224725";
    private static final String SENHA = "SenhaCorreta";
    private static final String CURSOS = "/api/cursos";

    @Autowired MockMvc mvc;
    @Autowired PasswordEncoder senhas;
    @Autowired JwtEncoder encoder;
    @MockitoBean UsuarioRepository usuarios;
    @MockitoBean SessaoAutenticadaRepository sessoes;
    @MockitoBean CursoService cursos;
    @MockitoBean UsuarioService cadastro;

    @Test
    void restringeJwtParaTrocaObrigatoriaEUsaSomenteATitularidadeDoToken() throws Exception {
        var usuario = usuario(TipoUsuario.ADMIN);
        usuario.setAlteracaoSenhaObrigatoria(true);
        when(usuarios.bloquearParaAutenticacao(usuario.getId())).thenReturn(Optional.of(usuario));
        String token = bearer(token());
        mvc.perform(get(CURSOS).header("Authorization", token)).andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/logout-all").header("Authorization", token)).andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/alterar-senha").header("Authorization", token)
                        .header("X-Admin-Id", UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"senhaAtual":"SenhaCorreta","novaSenha":"NovaSenhaFicticia89!"}
                                """))
                .andExpect(status().isNoContent());
        org.mockito.Mockito.verify(cadastro).alterarSenha(eq(usuario.getId()), any());
        org.mockito.Mockito.verify(sessoes).revogarTodas(eq(usuario.getId()), any(), eq("ALTERACAO_SENHA"));
    }

    @Test
    void autenticaCpfFormatadoComBCrypt() throws Exception {
        usuario(TipoUsuario.ADMIN);
        when(cursos.listar(any(), anyBoolean())).thenReturn(Page.empty());

        String token = com.jayway.jsonpath.JsonPath.read(login("529.982.247-25", SENHA)
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().doesNotExist("Set-Cookie"))
                .andExpect(jsonPath("$.refreshToken").isString())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(900))
                .andReturn().getResponse().getContentAsString(), "$.accessToken");
        mvc.perform(get(CURSOS).header("Authorization", bearer(token))).andExpect(status().isOk());
    }

    @Test
    void autenticaCpfDeOnzeDigitosJaPersistidoNoCadastroLegado() throws Exception {
        var usuario = Usuario.builder().id(UUID.randomUUID()).tipoUsuario(TipoUsuario.ALUNO)
                .senha(senhas.encode(SENHA)).build();
        when(usuarios.buscarHashPorCpf("12345678901")).thenReturn(Optional.of(usuario.getSenha()));
        when(usuarios.bloquearPorCpf("12345678901")).thenReturn(Optional.of(usuario));
        login("123.456.789-01", SENHA).andExpect(status().isOk());
    }

    @Test
    void respostaNeutraParaSenhaIncorretaECpfInexistente() throws Exception {
        usuario(TipoUsuario.ADMIN);
        rejeitarLogin(CPF, "OutraSenha");
        rejeitarLogin("11144477735", SENHA);
    }

    @ParameterizedTest
    @ValueSource(strings = {"inativa", "desabilitada", "bloqueada"})
    void rejeitaContaIndisponivelNoLoginEDepoisDaEmissao(String estado) throws Exception {
        Usuario usuario = usuario(TipoUsuario.ADMIN);
        String token = token();
        switch (estado) {
            case "inativa" -> usuario.setAtivo(false);
            case "desabilitada" -> usuario.setHabilitado(false);
            case "bloqueada" -> usuario.setBloqueado(true);
            default -> throw new AssertionError(estado);
        }
        rejeitarLogin(CPF, SENHA);
        negarToken(token);
    }

    @Test
    void exigeTokenMesmoEmPostSemCsrfEIgnoraAutenticacaoDaSessao() throws Exception {
        var autenticacao = UsernamePasswordAuthenticationToken.authenticated(UUID.randomUUID(), null,
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));
        var sessao = new MockHttpSession();
        sessao.setAttribute("SPRING_SECURITY_CONTEXT", new SecurityContextImpl(autenticacao));

        mvc.perform(post(CURSOS).session(sessao)).andExpect(status().isUnauthorized());
        mvc.perform(get(CURSOS).header("Authorization", "Basic dXNlcjpwYXNz"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(CURSOS).cookie(new jakarta.servlet.http.Cookie("accessToken", "valor")))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/fora-da-api")).andExpect(status().isForbidden());
    }

    @Test
    void refreshExigeJsonEIgnoraTokenEmCookieOuParametro() throws Exception {
        String token = "A".repeat(43);
        mvc.perform(post("/api/auth/refresh").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .content("refreshToken=" + token))
                .andExpect(status().isUnsupportedMediaType());
        mvc.perform(post("/api/auth/refresh").contentType(MediaType.APPLICATION_JSON).content("{}")
                        .param("refreshToken", token).cookie(new jakarta.servlet.http.Cookie("refreshToken", token)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.refreshToken").doesNotExist());
    }

    @Test
    void rejeitaJwtExpiradoAdulteradoAssinadoComOutraChaveOuMalformado() throws Exception {
        Usuario usuario = usuario(TipoUsuario.ADMIN);
        String[] partes = token().split("\\.");
        negarToken(partes[0] + "." + partes[1] + "A." + partes[2]);
        negarToken(assinar(encoder, usuario, Instant.now().minusSeconds(901)));
        negarToken(assinar(encoder, usuario, Instant.now().minusSeconds(1)));
        byte[] outraChave = new byte[32];
        new SecureRandom().nextBytes(outraChave);
        negarToken(assinar(NimbusJwtEncoder.withSecretKey(new SecretKeySpec(outraChave, "HmacSHA256"))
                .build(), usuario, Instant.now().minusSeconds(1)));
        negarToken("invalido");
    }

    @Test
    void aplicaPerfilAtualESeparaAsOperacoesPorPerfil() throws Exception {
        Usuario usuario = usuario(TipoUsuario.ADMIN);
        String token = bearer(token());
        String reserva = "/api/reservas/" + UUID.randomUUID();
        mvc.perform(post(reserva + "/cancelamento").header("Authorization", token))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/motorista/distribuicoes/rascunho").header("Authorization", token))
                .andExpect(status().isForbidden());

        usuario.setTipoUsuario(TipoUsuario.MOTORISTA);
        mvc.perform(patch(reserva + "/ponto").header("Authorization", token))
                .andExpect(status().isForbidden());
        usuario.setTipoUsuario(TipoUsuario.ALUNO);
        mvc.perform(get(CURSOS).header("Authorization", token)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.codigo").value("ACESSO_NEGADO"));
        mvc.perform(get("/api/motorista/reservas/resumo").header("Authorization", token))
                .andExpect(status().isForbidden());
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

    private void negarToken(String token) throws Exception {
        mvc.perform(get(CURSOS).header("Authorization", bearer(token)))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(jsonPath("$.codigo").value("NAO_AUTENTICADO"));
    }

    private void rejeitarLogin(String cpf, String senha) throws Exception {
        login(cpf, senha).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.codigo").value("NAO_AUTENTICADO"))
                .andExpect(jsonPath("$.mensagem").value("Autenticação necessária para acessar este recurso."))
                .andExpect(jsonPath("$.detalhes").isEmpty())
                .andExpect(jsonPath("$.accessToken").doesNotExist());
    }

    private String token() throws Exception {
        return com.jayway.jsonpath.JsonPath.read(login(CPF, SENHA).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.accessToken");
    }

    private String assinar(JwtEncoder chave, Usuario usuario, Instant emissao) {
        var claims = JwtClaimsSet.builder().issuer(JwtConfig.EMISSOR).subject(usuario.getId().toString())
                .issuedAt(emissao).expiresAt(emissao.plusSeconds(900)).build();
        return chave.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }

    private String bearer(String token) {
        return "Bearer " + token;
    }

    private ResultActions login(String cpf, String senha) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"cpf":"%s","senha":"%s"}
                        """.formatted(cpf, senha)));
    }
}
