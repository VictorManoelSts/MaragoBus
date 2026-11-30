package com.maragogi.maragobus.controller;

import com.maragogi.maragobus.config.CorsConfig;
import com.maragogi.maragobus.dto.perfilaluno.AutoedicaoPerfilAlunoRequest;
import com.maragogi.maragobus.dto.usuario.UsuarioDetalheResponse;
import com.maragogi.maragobus.dto.usuario.UsuarioResponse;
import com.maragogi.maragobus.enums.TipoUsuario;
import com.maragogi.maragobus.exception.CpfInvalidoException;
import com.maragogi.maragobus.exception.RecursoNaoEncontradoException;
import com.maragogi.maragobus.exception.RegraNegocioException;
import com.maragogi.maragobus.security.AlunoAutenticado;
import com.maragogi.maragobus.service.GestaoUsuariosService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(UsuarioController.class)
@Import(CorsConfig.class)
@ActiveProfiles("curso-local")
class UsuarioControllerTest {
    @Autowired MockMvc mvc;
    @MockitoBean GestaoUsuariosService gestao;

    private static final String CADASTRO = """
            {"tipoUsuario":"MOTORISTA","dadosPessoais":{"nome":"Motorista","cpf":"52998224725",
            "telefone":"82999999999","endereco":"Rua A","email":"motorista@example.com","senha":"Senha@2026"}}
            """;

    @Test
    void cadastraComLocationESemSenha() throws Exception {
        var admin = UUID.randomUUID();
        var id = UUID.randomUUID();
        when(gestao.cadastrar(eq(admin), any())).thenReturn(new UsuarioDetalheResponse(id, "Motorista",
                "52998224725", "motorista@example.com", "82999999999", "Rua A", null,
                TipoUsuario.MOTORISTA, true, null));
        mvc.perform(post("/api/usuarios").with(authentication(auth(admin, "ADMIN"))).with(csrf())
                        .contentType("application/json").content(CADASTRO))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "http://localhost/api/usuarios/" + id))
                .andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.senha").doesNotExist());
    }

    @Test
    void rejeitaCadastroSemVinculoDeAluno() throws Exception {
        mvc.perform(post("/api/usuarios").with(authentication(auth(UUID.randomUUID(), "ADMIN"))).with(csrf())
                        .contentType("application/json").content(CADASTRO.replace("MOTORISTA", "ALUNO")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void retorna400QuandoOsDigitosDoCpfSaoInvalidos() throws Exception {
        var admin = UUID.randomUUID();
        when(gestao.cadastrar(eq(admin), any())).thenThrow(new CpfInvalidoException());
        mvc.perform(post("/api/usuarios").with(authentication(auth(admin, "ADMIN"))).with(csrf())
                        .contentType("application/json").content(CADASTRO.replace("52998224725", "12345678900")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void listaComPaginacaoEOrdenacaoEstavel() throws Exception {
        var admin = UUID.randomUUID();
        var pagina = PageRequest.of(1, 2, Sort.by("nome", "id"));
        when(gestao.listar(admin, pagina)).thenReturn(new PageImpl<UsuarioResponse>(List.of(), pagina, 4));
        mvc.perform(get("/api/usuarios?page=1&size=2").with(authentication(auth(admin, "ADMIN"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.number").value(1))
                .andExpect(jsonPath("$.page.totalElements").value(4));
        mvc.perform(get("/api/usuarios?size=101").with(authentication(auth(admin, "ADMIN"))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void retorna404ParaUsuarioAusenteE409ParaConflito() throws Exception {
        var admin = UUID.randomUUID();
        var id = UUID.randomUUID();
        when(gestao.consultar(admin, id)).thenThrow(new RecursoNaoEncontradoException("Usuário não encontrado."));
        when(gestao.cadastrar(eq(admin), any())).thenThrow(new RegraNegocioException("CPF já cadastrado."));
        mvc.perform(get("/api/usuarios/{id}", id).with(authentication(auth(admin, "ADMIN"))))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/usuarios").with(authentication(auth(admin, "ADMIN"))).with(csrf())
                        .contentType("application/json").content(CADASTRO))
                .andExpect(status().isConflict());
    }

    @Test
    void administradorNaoAcessaPerfilProprioDeAluno() throws Exception {
        mvc.perform(get("/api/alunos/me/perfil").with(authentication(auth(UUID.randomUUID(), "ADMIN"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void exigeAutenticacao() throws Exception {
        mvc.perform(get("/api/usuarios").accept("application/json")).andExpect(status().isUnauthorized());
    }

    @Test
    void alunoNaoGerenciaUsuarios() throws Exception {
        var aluno = auth(new AlunoAutenticado(UUID.randomUUID()), "ALUNO");
        mvc.perform(get("/api/usuarios").with(authentication(aluno)))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/usuarios").with(authentication(aluno)).with(csrf())
                        .contentType("application/json").content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void usaSomentePrincipalParaConsultarEAtualizarPerfil() throws Exception {
        UUID aluno = UUID.randomUUID();
        var outroUsuario = UUID.randomUUID().toString();
        var autenticacao = auth(new AlunoAutenticado(aluno), "ALUNO");
        mvc.perform(get("/api/alunos/me/perfil").param("usuarioId", outroUsuario)
                        .with(authentication(autenticacao)))
                .andExpect(status().isOk());
        verify(gestao).consultarPerfil(aluno);
        var ponto = UUID.randomUUID();
        mvc.perform(put("/api/alunos/me/perfil").param("usuarioId", outroUsuario)
                        .with(authentication(autenticacao)).with(csrf()).contentType("application/json")
                        .content("""
                                {"telefone":"82999999999","endereco":"Rua A","pontoEmbarquePadraoId":"%s"}
                                """.formatted(ponto)))
                .andExpect(status().isOk());
        verify(gestao).atualizarPerfil(aluno, new AutoedicaoPerfilAlunoRequest("82999999999", "Rua A", ponto));
    }

    @Test
    void validaCorpoDaAutoedicao() throws Exception {
        mvc.perform(put("/api/alunos/me/perfil")
                        .with(authentication(auth(new AlunoAutenticado(UUID.randomUUID()), "ALUNO"))))
                .andExpect(status().isBadRequest());
    }

    @ParameterizedTest
    @ValueSource(strings = {"nome", "cpf", "email", "cursoOfertadoId", "semestreAtual", "usuarioId", "ativo"})
    void rejeitaCamposAdministrativosNaAutoedicao(String campo) throws Exception {
        mvc.perform(put("/api/alunos/me/perfil").contentType("application/json")
                        .with(authentication(auth(new AlunoAutenticado(UUID.randomUUID()), "ALUNO"))).with(csrf())
                        .content("""
                                {"telefone":"82999999999","endereco":"Rua A",
                                "pontoEmbarquePadraoId":"d777b019-4dbb-4a9a-923a-14507157e9a5","%s":"Outro"}
                                """.formatted(campo)))
                .andExpect(status().isBadRequest());
    }

    private static UsernamePasswordAuthenticationToken auth(Object principal, String papel) {
        return new UsernamePasswordAuthenticationToken(principal, null,
                List.of(new SimpleGrantedAuthority("ROLE_" + papel)));
    }
}
