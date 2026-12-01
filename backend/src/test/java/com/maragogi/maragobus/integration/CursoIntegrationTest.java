package com.maragogi.maragobus.integration;

import com.maragogi.maragobus.dto.curso.CadastroCursoRequest;
import com.maragogi.maragobus.dto.cursoofertado.CadastroCursoOfertadoRequest;
import com.maragogi.maragobus.entity.Curso;
import com.maragogi.maragobus.entity.CursoOfertado;
import com.maragogi.maragobus.entity.Faculdade;
import com.maragogi.maragobus.enums.ModalidadeEnsino;
import com.maragogi.maragobus.exception.RegraNegocioException;
import com.maragogi.maragobus.repository.CursoOfertadoRepository;
import com.maragogi.maragobus.repository.CursoRepository;
import com.maragogi.maragobus.repository.FaculdadeRepository;
import com.maragogi.maragobus.service.CursoOfertadoService;
import com.maragogi.maragobus.service.CursoService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLException;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = "spring.jpa.properties.hibernate.jdbc.log.errors=false")
@Import(PostgresTestConfiguration.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class CursoIntegrationTest {
    @Autowired private CursoService cursos;
    @Autowired private CursoOfertadoService ofertas;
    @Autowired private CursoRepository repositorio;
    @Autowired private FaculdadeRepository faculdades;
    @Autowired private CursoOfertadoRepository ofertasRepository;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private JdbcTemplate jdbc;

    private TransactionTemplate novaTransacao() {
        var tt = new TransactionTemplate(transactionManager);
        tt.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return tt;
    }

    @BeforeEach
    @AfterEach
    void limparBanco() {
        jdbc.execute("DELETE FROM perfis_aluno WHERE curso_ofertado_id IN (SELECT id FROM cursos_ofertados)");
        jdbc.execute("DELETE FROM cursos_ofertados");
        jdbc.execute("DELETE FROM cursos");
        jdbc.execute("DELETE FROM faculdades");
    }

    @Test
    void persisteDesativacaoFiltraPaginacaoEImpedeNovaOferta() {
        String sufixo = UUID.randomUUID().toString().substring(0, 8);
        var desativado = cursos.cadastrar(new CadastroCursoRequest("Curso fictício A " + sufixo));
        var ativo = cursos.cadastrar(new CadastroCursoRequest("Curso fictício B " + sufixo));
        var faculdade = faculdades.save(Faculdade.builder().nome("Faculdade fictícia " + sufixo).build());
        var oferta = ofertas.cadastrar(new CadastroCursoOfertadoRequest(
                desativado.id(), faculdade.getId(), ModalidadeEnsino.PRESENCIAL));

        cursos.desativar(desativado.id());

        var pagina = PageRequest.of(0, 1, Sort.by("nome", "id"));
        var todos = cursos.listar(pagina, false);
        assertThat(todos.getTotalElements()).isEqualTo(2);
        assertThat(todos.getContent()).containsExactly(cursos.buscarPorId(desativado.id()));
        assertThat(todos.getContent().getFirst().ativo()).isFalse();
        assertThat(cursos.listar(pagina.next(), false).getContent()).containsExactly(ativo);

        var ativos = cursos.listar(pagina, true);
        assertThat(ativos.getTotalElements()).isEqualTo(1);
        assertThat(ativos.getContent()).containsExactly(ativo);
        assertThat(ofertas.buscarPorId(oferta.id())).isEqualTo(oferta);
        assertThatThrownBy(() -> ofertas.cadastrar(new CadastroCursoOfertadoRequest(
                desativado.id(), faculdade.getId(), ModalidadeEnsino.EAD)))
                .isInstanceOf(RegraNegocioException.class)
                .hasMessage("O curso está inativo.");
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void postgresImpedeNomeDuplicadoMesmoQuandoOCursoEstaInativo(CapturedOutput logs) {
        String nomeUnico = "Curso fictício único " + UUID.randomUUID();
        novaTransacao().executeWithoutResult(status ->
                repositorio.saveAndFlush(Curso.builder().nome(nomeUnico).ativo(false).build()));

        assertThatThrownBy(() -> novaTransacao().executeWithoutResult(status ->
                repositorio.saveAndFlush(Curso.builder().nome(nomeUnico).build())))
                .isInstanceOf(DataIntegrityViolationException.class)
                .rootCause()
                .isInstanceOfSatisfying(SQLException.class, erro -> assertThat(erro.getSQLState()).isEqualTo("23505"));
        assertThat(logs.getAll()).doesNotContain(nomeUnico, "duplicate key value", "cursos_nome_key");
    }

    @Test
    void postgresImpedeOfertaDuplicadaMesmoQuandoInativa() {
        String sufixo = UUID.randomUUID().toString();
        var curso = repositorio.save(Curso.builder().nome("Curso da oferta única " + sufixo).build());
        var faculdade = faculdades.save(Faculdade.builder().nome("Faculdade da oferta única " + sufixo).build());
        var oferta = ofertasRepository.saveAndFlush(CursoOfertado.builder().curso(curso).faculdade(faculdade)
                .modalidadeEnsino(ModalidadeEnsino.PRESENCIAL).ativo(false).build());
        var dados = new CadastroCursoOfertadoRequest(curso.getId(), faculdade.getId(), ModalidadeEnsino.PRESENCIAL);
        assertThatThrownBy(() -> ofertas.cadastrar(dados)).isInstanceOf(RegraNegocioException.class);
        assertThat(ofertas.atualizarDados(oferta.getId(), dados).ativo()).isFalse();

        assertThatThrownBy(() -> novaTransacao().executeWithoutResult(status ->
                ofertasRepository.saveAndFlush(CursoOfertado.builder()
                        .curso(curso).faculdade(faculdade).modalidadeEnsino(ModalidadeEnsino.PRESENCIAL).build())))
                .isInstanceOf(DataIntegrityViolationException.class)
                .rootCause()
                .isInstanceOfSatisfying(SQLException.class, erro -> {
                    assertThat(erro.getSQLState()).isEqualTo("23505");
                    assertThat(erro.getMessage()).contains("uk_curso_faculdade_modalidade");
                });
    }
}
