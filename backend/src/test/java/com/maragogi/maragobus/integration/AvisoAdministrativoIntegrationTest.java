package com.maragogi.maragobus.integration;

import com.maragogi.maragobus.dto.aviso.*;
import com.maragogi.maragobus.entity.*;
import com.maragogi.maragobus.enums.EscopoAviso;
import com.maragogi.maragobus.enums.ModalidadeEnsino;
import com.maragogi.maragobus.enums.TipoUsuario;
import com.maragogi.maragobus.exception.RegraNegocioException;
import com.maragogi.maragobus.repository.*;
import com.maragogi.maragobus.service.AvisoAdministrativoService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Import(PostgresTestConfiguration.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Transactional
class AvisoAdministrativoIntegrationTest {

    private static final AtomicInteger SEQUENCIA_CPF = new AtomicInteger(100000000);
    private static final AtomicInteger SEQUENCIA_TELEFONE = new AtomicInteger(10000000);

    @Autowired
    private AvisoAdministrativoService avisoAdministrativoService;

    @Autowired
    private AvisoAdministrativoRepository avisoRepository;

    @Autowired
    private HistoricoVersaoAvisoAdministrativoRepository historicoRepository;

    @Autowired
    private LeituraAvisoAlunoRepository leituraRepository;

    @Autowired
    private UsuarioRepository usuarioRepository;

    @Autowired
    private FaculdadeRepository faculdadeRepository;

    @Autowired
    private CursoRepository cursoRepository;

    @Autowired
    private CursoOfertadoRepository cursoOfertadoRepository;

    @Autowired
    private PontoEmbarqueRepository pontoEmbarqueRepository;

    @Autowired
    private PerfilAlunoRepository perfilAlunoRepository;

    @Autowired
    private Clock clock;

    private Usuario admin;
    private Usuario alunoFaculdadeA;
    private Usuario alunoFaculdadeB;
    private Faculdade faculdadeA;
    private Faculdade faculdadeB;

    private String proximoCpf() {
        int base = SEQUENCIA_CPF.incrementAndGet();
        return String.format("%09d01", base);
    }

    private String proximoTelefone() {
        int base = SEQUENCIA_TELEFONE.incrementAndGet();
        return String.format("829%08d", base);
    }

    @BeforeEach
    void setUp() {
        String sufixo = UUID.randomUUID().toString().substring(0, 8);

        admin = usuarioRepository.saveAndFlush(Usuario.builder()
                .nome("Admin " + sufixo)
                .email("admin." + sufixo + "@maragobus.edu.br")
                .cpf(proximoCpf())
                .telefone(proximoTelefone())
                .endereco("Rua Central, 100 - Maragogi/AL")
                .senha("senha-teste-123")
                .tipoUsuario(TipoUsuario.ADMIN)
                .ativo(true)
                .build());

        faculdadeA = faculdadeRepository.saveAndFlush(Faculdade.builder()
                .nome("Faculdade Norte " + sufixo)
                .ativo(true)
                .build());

        faculdadeB = faculdadeRepository.saveAndFlush(Faculdade.builder()
                .nome("Faculdade Sul " + sufixo)
                .ativo(true)
                .build());

        Curso curso = cursoRepository.saveAndFlush(Curso.builder()
                .nome("Sistemas de Informação " + sufixo)
                .ativo(true)
                .build());

        CursoOfertado ofertaA = cursoOfertadoRepository.saveAndFlush(CursoOfertado.builder()
                .curso(curso)
                .faculdade(faculdadeA)
                .modalidadeEnsino(ModalidadeEnsino.PRESENCIAL)
                .ativo(true)
                .build());

        CursoOfertado ofertaB = cursoOfertadoRepository.saveAndFlush(CursoOfertado.builder()
                .curso(curso)
                .faculdade(faculdadeB)
                .modalidadeEnsino(ModalidadeEnsino.PRESENCIAL)
                .ativo(true)
                .build());

        PontoEmbarque pontoEmbarque = pontoEmbarqueRepository.saveAndFlush(PontoEmbarque.builder()
                .nome("Ponto Central " + sufixo)
                .ativo(true)
                .build());

        alunoFaculdadeA = usuarioRepository.saveAndFlush(Usuario.builder()
                .nome("Aluno A " + sufixo)
                .email("aluno.a." + sufixo + "@maragobus.edu.br")
                .cpf(proximoCpf())
                .telefone(proximoTelefone())
                .endereco("Av. Principal, 200 - Maragogi/AL")
                .senha("senha-teste-123")
                .tipoUsuario(TipoUsuario.ALUNO)
                .ativo(true)
                .build());
        perfilAlunoRepository.saveAndFlush(PerfilAluno.builder()
                .usuario(alunoFaculdadeA)
                .cursoOfertado(ofertaA)
                .pontoEmbarquePadrao(pontoEmbarque)
                .semestreAtual(1)
                .build());

        alunoFaculdadeB = usuarioRepository.saveAndFlush(Usuario.builder()
                .nome("Aluno B " + sufixo)
                .email("aluno.b." + sufixo + "@maragobus.edu.br")
                .cpf(proximoCpf())
                .telefone(proximoTelefone())
                .endereco("Rua das Flores, 300 - Maragogi/AL")
                .senha("senha-teste-123")
                .tipoUsuario(TipoUsuario.ALUNO)
                .ativo(true)
                .build());
        perfilAlunoRepository.saveAndFlush(PerfilAluno.builder()
                .usuario(alunoFaculdadeB)
                .cursoOfertado(ofertaB)
                .pontoEmbarquePadrao(pontoEmbarque)
                .semestreAtual(1)
                .build());
    }

    @Test
    void deveSegmentarPorFaculdadeRegistrarLeituraIdempotenteEArquivarOcultandoDoAluno() {
        AvisoAdministrativoResponse geral = avisoAdministrativoService.publicar(
                admin.getId(),
                new CriacaoAvisoAdministrativoRequest(
                        "Aviso geral da rede",
                        "Válido para todas as faculdades.",
                        EscopoAviso.GERAL,
                        null,
                        null
                )
        );

        AvisoAdministrativoResponse apenasA = avisoAdministrativoService.publicar(
                admin.getId(),
                new CriacaoAvisoAdministrativoRequest(
                        "Aviso exclusivo Faculdade A",
                        "Somente alunos da Faculdade A devem ver.",
                        EscopoAviso.POR_FACULDADE,
                        faculdadeA.getId(),
                        null
                )
        );

        Page<AvisoAlunoResponse> paginaA = avisoAdministrativoService.consultarParaAluno(alunoFaculdadeA.getId(), 0, 10);
        Page<AvisoAlunoResponse> paginaB = avisoAdministrativoService.consultarParaAluno(alunoFaculdadeB.getId(), 0, 10);

        assertEquals(2, paginaA.getTotalElements());
        assertEquals(1, paginaB.getTotalElements());
        assertEquals(geral.id(), paginaB.getContent().get(0).id());

        AvisoAlunoResponse primeiraLeitura = avisoAdministrativoService.marcarComoLido(alunoFaculdadeA.getId(), apenasA.id());
        AvisoAlunoResponse segundaLeitura = avisoAdministrativoService.marcarComoLido(alunoFaculdadeA.getId(), apenasA.id());

        assertTrue(primeiraLeitura.lido());
        assertTrue(segundaLeitura.lido());
        assertEquals(primeiraLeitura.dataHoraLeitura(), segundaLeitura.dataHoraLeitura());
        assertEquals(1, leituraRepository.count());

        avisoAdministrativoService.arquivar(admin.getId(), apenasA.id());

        Page<AvisoAlunoResponse> paginaAAposArquivar = avisoAdministrativoService.consultarParaAluno(alunoFaculdadeA.getId(), 0, 10);
        assertEquals(1, paginaAAposArquivar.getTotalElements());
        assertEquals(geral.id(), paginaAAposArquivar.getContent().get(0).id());

        Page<AvisoAdministrativoResponse> semArquivados = avisoAdministrativoService.consultarParaAdministracao(
                admin.getId(), false, 0, 10);
        Page<AvisoAdministrativoResponse> comArquivados = avisoAdministrativoService.consultarParaAdministracao(
                admin.getId(), true, 0, 10);

        assertEquals(1, semArquivados.getTotalElements());
        assertEquals(2, comArquivados.getTotalElements());
    }

    @Test
    void deveEditarAvisoRegistrarHistoricoPreservarLeituraERespeitarExpiracao() {
        AvisoAdministrativoResponse publicado = avisoAdministrativoService.publicar(
                admin.getId(),
                new CriacaoAvisoAdministrativoRequest(
                        "Título v1",
                        "Conteúdo v1",
                        EscopoAviso.GERAL,
                        null,
                        null
                )
        );

        AvisoAlunoResponse leituraInicial = avisoAdministrativoService.marcarComoLido(
                alunoFaculdadeA.getId(), publicado.id());
        assertTrue(leituraInicial.lido());

        LocalDateTime expiracaoFutura = LocalDateTime.now(clock).plusHours(6);
        AvisoAdministrativoResponse editado = avisoAdministrativoService.editar(
                admin.getId(),
                publicado.id(),
                new EdicaoAvisoAdministrativoRequest(
                        "Título v2",
                        "Conteúdo v2",
                        EscopoAviso.POR_FACULDADE,
                        faculdadeA.getId(),
                        expiracaoFutura
                )
        );

        assertEquals("Título v2", editado.titulo());
        assertEquals(EscopoAviso.POR_FACULDADE, editado.escopo());
        assertEquals(faculdadeA.getId(), editado.faculdadeDestinoId());
        assertEquals(expiracaoFutura, editado.dataHoraExpiracao());

        List<HistoricoVersaoAvisoResponse> historico = avisoAdministrativoService.consultarHistorico(
                admin.getId(), publicado.id());
        assertEquals(2, historico.size());
        assertEquals(1, historico.get(0).numeroVersao());
        assertEquals("Título v1", historico.get(0).titulo());
        assertEquals(2, historico.get(1).numeroVersao());
        assertEquals("Título v2", historico.get(1).titulo());

        assertFalse(historicoRepository.findByAvisoIdOrderByNumeroVersaoAsc(publicado.id()).isEmpty());

        Page<AvisoAlunoResponse> listaA = avisoAdministrativoService.consultarParaAluno(alunoFaculdadeA.getId(), 0, 10);
        assertEquals(1, listaA.getTotalElements());
        assertTrue(listaA.getContent().get(0).lido());
        assertEquals(leituraInicial.dataHoraLeitura(), listaA.getContent().get(0).dataHoraLeitura());

        Page<AvisoAlunoResponse> listaB = avisoAdministrativoService.consultarParaAluno(alunoFaculdadeB.getId(), 0, 10);
        assertEquals(0, listaB.getTotalElements());

        AvisoAdministrativo entidade = avisoRepository.findById(publicado.id()).orElseThrow();
        entidade.setDataHoraExpiracao(LocalDateTime.now(clock).minusMinutes(5));
        avisoRepository.saveAndFlush(entidade);

        Page<AvisoAlunoResponse> listaAExpirado = avisoAdministrativoService.consultarParaAluno(alunoFaculdadeA.getId(), 0, 10);
        assertEquals(0, listaAExpirado.getTotalElements());
        assertThrows(RegraNegocioException.class,
                () -> avisoAdministrativoService.marcarComoLido(alunoFaculdadeB.getId(), publicado.id()));
    }
}