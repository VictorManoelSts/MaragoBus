package com.maragogi.maragobus.integration;

import com.jayway.jsonpath.JsonPath;
import com.maragogi.maragobus.config.BootstrapAdminRunner;
import com.maragogi.maragobus.enums.TipoUsuario;
import com.maragogi.maragobus.repository.UsuarioRepository;
import com.maragogi.maragobus.service.BootstrapAdminService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"spring.flyway.enabled=true", "spring.jpa.hibernate.ddl-auto=validate"})
@Import(PostgresTestConfiguration.class)
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class BootstrapAdminIntegrationTest {
    private static final String CPF = "52998224725";
    private static final String EMAIL = "bootstrap@example.invalid";
    private final String senha = UUID.randomUUID().toString();

    @Autowired BootstrapAdminService bootstrap;
    @Autowired UsuarioRepository usuarios;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired JwtDecoder jwt;

    @BeforeEach
    void limparBanco() {
        jdbc.execute("TRUNCATE usuarios, eventos_auditoria_administrativa CASCADE");
    }

    @Test
    void criaAdminComBCryptAuditoriaELoginJwt(CapturedOutput logs) throws Exception {
        executar(configuracao());

        var admin = usuarios.findByCpf(CPF).orElseThrow();
        assertThat(admin.getTipoUsuario()).isEqualTo(TipoUsuario.ADMIN);
        assertThat(admin.podeAutenticar()).isTrue();
        assertThat(admin.getNome()).isEqualTo("Administrador Ficticio");
        assertThat(admin.getEmail()).isEqualTo(EMAIL);
        assertThat(new BCryptPasswordEncoder().matches(senha, admin.getSenha())).isTrue();

        var evento = jdbc.queryForMap("""
                SELECT tipo_acao, entidade_tipo, entidade_id, origem, autor_id, motivo, diff_minimo
                FROM eventos_auditoria_administrativa
                """);
        assertThat(evento).containsEntry("tipo_acao", "BOOTSTRAP_ADMIN")
                .containsEntry("entidade_tipo", "USUARIO").containsEntry("entidade_id", admin.getId())
                .containsEntry("origem", "SISTEMA").containsEntry("autor_id", null);
        assertThat(evento.toString()).doesNotContain(senha, admin.getSenha(), CPF, EMAIL);

        var resposta = mvc.perform(post("/api/auth/login").contentType("application/json")
                        .content("""
                                {"cpf":"%s","senha":"%s"}
                                """.formatted(CPF, senha)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(jwt.decode(JsonPath.read(resposta, "$.accessToken")).getSubject())
                .isEqualTo(admin.getId().toString());
        assertThat(logs.getAll()).doesNotContain(senha, admin.getSenha(), CPF, EMAIL);
    }

    @Test
    void desabilitadoPorPadraoOuExplicitamente() {
        contexto().run(ctx -> assertThat(ctx).doesNotHaveBean(BootstrapAdminRunner.class));
        configuracao().withPropertyValues("MARAGOBUS_BOOTSTRAP_ADMIN_ENABLED=false")
                .run(ctx -> assertThat(ctx).doesNotHaveBean(BootstrapAdminRunner.class));
        verificarVazio();
    }

    @Test
    void repeticaoPreservaIdEHash() {
        executar(configuracao());
        var original = usuarios.findByCpf(CPF).orElseThrow();
        executar(configuracao().withPropertyValues("MARAGOBUS_BOOTSTRAP_ADMIN_PASSWORD=" + UUID.randomUUID()));
        assertThat(usuarios.findAll()).singleElement().satisfies(admin -> {
            assertThat(admin.getId()).isEqualTo(original.getId());
            assertThat(admin.getSenha()).isEqualTo(original.getSenha());
        });
        assertThat(contarAuditorias()).isEqualTo(1);
    }

    @Test
    void concorrenciaComCredenciaisDistintasCriaUmUnicoAdmin() throws Exception {
        var barreira = new CyclicBarrier(2);
        Callable<Void> primeira = () -> {
            barreira.await(10, TimeUnit.SECONDS);
            executar(configuracao());
            return null;
        };
        Callable<Void> segunda = () -> {
            barreira.await(10, TimeUnit.SECONDS);
            executar(configuracao().withPropertyValues("MARAGOBUS_BOOTSTRAP_ADMIN_CPF=12345678909",
                    "MARAGOBUS_BOOTSTRAP_ADMIN_EMAIL=outro@example.invalid"));
            return null;
        };
        try (var executor = Executors.newFixedThreadPool(2)) {
            var a = executor.submit(primeira);
            var b = executor.submit(segunda);
            a.get(20, TimeUnit.SECONDS);
            b.get(20, TimeUnit.SECONDS);
        }
        assertThat(usuarios.count()).isEqualTo(1);
        assertThat(contarAuditorias()).isEqualTo(1);
    }

    @Test
    void configuracaoAusenteFalha() {
        verificarFalha(contexto().withPropertyValues("MARAGOBUS_BOOTSTRAP_ADMIN_ENABLED=true"));
        verificarVazio();
    }

    @ParameterizedTest
    @ValueSource(strings = {"CPF=11111111111", "EMAIL=invalido", "PASSWORD=curta", "PHONE=123",
            "NAME=", "ADDRESS="})
    void configuracaoInvalidaFalhaSemDados(String propriedade, CapturedOutput logs) {
        verificarFalha(configuracao().withPropertyValues("MARAGOBUS_BOOTSTRAP_ADMIN_" + propriedade));
        verificarVazio();
        assertThat(logs.getAll()).doesNotContain(senha, CPF, EMAIL);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void conflitoDeCpfOuEmailPreservaConta(boolean mesmoCpf) {
        UUID existente = inserirUsuario(mesmoCpf ? CPF : "12345678909",
                mesmoCpf ? "motorista@example.invalid" : "BOOTSTRAP@EXAMPLE.INVALID", TipoUsuario.MOTORISTA);
        verificarFalha(configuracao());
        assertThat(usuarios.findAll()).singleElement().satisfies(usuario -> {
            assertThat(usuario.getId()).isEqualTo(existente);
            assertThat(usuario.getTipoUsuario()).isEqualTo(TipoUsuario.MOTORISTA);
            assertThat(usuario.isAtivo()).isFalse();
        });
        assertThat(contarAuditorias()).isZero();
    }

    @Test
    void adminInativoImpedeBootstrapSemSerReativado() {
        UUID existente = inserirUsuario("12345678909", "inativo@example.invalid", TipoUsuario.ADMIN);
        executar(configuracao());
        assertThat(usuarios.findAll()).singleElement().satisfies(usuario -> {
            assertThat(usuario.getId()).isEqualTo(existente);
            assertThat(usuario.isAtivo()).isFalse();
        });
        assertThat(contarAuditorias()).isZero();
    }

    @Test
    void erroAoPersistirAuditoriaReverteUsuario(CapturedOutput logs) {
        jdbc.execute("""
                ALTER TABLE eventos_auditoria_administrativa ADD CONSTRAINT teste_rejeitar_bootstrap
                CHECK (tipo_acao <> 'BOOTSTRAP_ADMIN')
                """);
        try {
            verificarFalha(configuracao());
            verificarVazio();
            assertThat(logs.getAll()).doesNotContain(senha, CPF, EMAIL, "$2a$", "$2b$", "$2y$");
        } finally {
            jdbc.execute("ALTER TABLE eventos_auditoria_administrativa DROP CONSTRAINT teste_rejeitar_bootstrap");
        }
    }

    @Test
    void erroDeInsercaoNaoExpoeOsDadosDaLinha(CapturedOutput logs) {
        jdbc.execute("ALTER TABLE usuarios ADD CONSTRAINT teste_rejeitar_admin CHECK (tipo_usuario <> 'ADMIN')");
        try {
            verificarFalha(configuracao());
            verificarVazio();
            assertThat(logs.getAll()).doesNotContain(senha, CPF, EMAIL, "$2a$", "$2b$", "$2y$");
        } finally {
            jdbc.execute("ALTER TABLE usuarios DROP CONSTRAINT teste_rejeitar_admin");
        }
    }

    private ApplicationContextRunner contexto() {
        return new ApplicationContextRunner().withUserConfiguration(BootstrapAdminRunner.class)
                .withBean(BootstrapAdminService.class, () -> bootstrap);
    }

    private ApplicationContextRunner configuracao() {
        return contexto().withPropertyValues(
                "MARAGOBUS_BOOTSTRAP_ADMIN_ENABLED=true",
                "MARAGOBUS_BOOTSTRAP_ADMIN_CPF= 529.982.247-25 ",
                "MARAGOBUS_BOOTSTRAP_ADMIN_EMAIL= BOOTSTRAP@EXAMPLE.INVALID ",
                "MARAGOBUS_BOOTSTRAP_ADMIN_NAME= Administrador Ficticio ",
                "MARAGOBUS_BOOTSTRAP_ADMIN_PHONE= 82900000000 ",
                "MARAGOBUS_BOOTSTRAP_ADMIN_ADDRESS= Endereco Ficticio ",
                "MARAGOBUS_BOOTSTRAP_ADMIN_PASSWORD=" + senha);
    }

    private void executar(ApplicationContextRunner configuracao) {
        configuracao.run(ctx -> ctx.getBean(BootstrapAdminRunner.class).run(null));
    }

    private void verificarFalha(ApplicationContextRunner configuracao) {
        configuracao.run(ctx -> assertThatThrownBy(() -> ctx.getBean(BootstrapAdminRunner.class).run(null))
                .isInstanceOf(IllegalStateException.class).hasNoCause());
    }

    private UUID inserirUsuario(String cpf, String email, TipoUsuario tipo) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO usuarios (id, cpf, email, tipo_usuario, nome, telefone, endereco, senha, ativo)
                VALUES (?, ?, ?, ?, 'Conta ficticia', '82900000000', 'Endereco ficticio', ?, false)
                """, id, cpf, email, tipo.name(), new BCryptPasswordEncoder().encode(UUID.randomUUID().toString()));
        return id;
    }

    private long contarAuditorias() {
        return jdbc.queryForObject("SELECT count(*) FROM eventos_auditoria_administrativa", Long.class);
    }

    private void verificarVazio() {
        assertThat(usuarios.count()).isZero();
        assertThat(contarAuditorias()).isZero();
    }
}
