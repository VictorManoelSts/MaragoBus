package com.maragogi.maragobus.integration;

import com.maragogi.maragobus.entity.*;
import com.maragogi.maragobus.enums.ModalidadeEnsino;
import com.maragogi.maragobus.enums.StatusReserva;
import com.maragogi.maragobus.enums.TipoUsuario;
import com.maragogi.maragobus.repository.*;
import com.maragogi.maragobus.service.ConsultaReservasMotoristaService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Import(PostgresTestConfiguration.class)
class ListasOperacionaisMotoristaIntegrationTest {

    @Autowired ConsultaReservasMotoristaService consultaService;
    @Autowired LeituraAvisoAlunoRepository leituras;
    @Autowired AvisoAdministrativoRepository avisos;
    @Autowired HistoricoDistribuicaoTransporteRepository historicoDistribuicoes;
    @Autowired ItemDistribuicaoTransporteRepository itensDistribuicao;
    @Autowired DistribuicaoTransporteRepository distribuicoes;
    @Autowired DataSemFuncionamentoRepository datasSemFuncionamento;
    @Autowired SuspensaoRepository suspensoes;
    @Autowired AdvertenciaRepository advertencias;
    @Autowired SolicitacaoAdvertenciaRepository solicitacoes;
    @Autowired ReservaRepository reservas;
    @Autowired PerfilAlunoRepository perfis;
    @Autowired UsuarioRepository usuarios;
    @Autowired CursoOfertadoRepository ofertas;
    @Autowired PontoEmbarqueRepository pontos;
    @Autowired CursoRepository cursos;
    @Autowired FaculdadeRepository faculdades;
    @Autowired PlatformTransactionManager manager;
    @Autowired JdbcTemplate jdbc;

    private TransactionTemplate transacao;
    private final LocalDate dataUtilizacao = LocalDate.of(2026, 10, 14);

    private UUID motoristaId;
    private UUID alunoConfirmadoId;
    private UUID faculdadeOriginalId;
    private UUID faculdadeNovaId;
    private UUID ofertaNovaId;
    private UUID pontoOriginalId;

    @BeforeEach
    void preparar() {
        transacao = new TransactionTemplate(manager);
        transacao.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        transacao.executeWithoutResult(status -> {
            limparBanco();

            var motorista = usuarios.save(Usuario.builder().nome("Motorista Operacional").cpf("11144477735")
                    .telefone("82988888881").endereco("Rua Motorista").email("motorista@example.com")
                    .senha("hash-teste").tipoUsuario(TipoUsuario.MOTORISTA).build());
            var aluno1 = usuarios.save(Usuario.builder().nome("Beatriz Costa").cpf("52998224725")
                    .telefone("82999999991").endereco("Rua A").email("beatriz@example.com")
                    .senha("hash-teste").tipoUsuario(TipoUsuario.ALUNO).build());
            var aluno2 = usuarios.save(Usuario.builder().nome("Carlos Lima").cpf("39053344705")
                    .telefone("82999999992").endereco("Rua B").email("carlos@example.com")
                    .senha("hash-teste").tipoUsuario(TipoUsuario.ALUNO).build());

            var ponto1 = pontos.save(PontoEmbarque.builder().nome("Praça Central").build());
            var curso = cursos.save(Curso.builder().nome("Direito").build());
            var facOriginal = faculdades.save(Faculdade.builder().nome("Faculdade Original").build());
            var facNova = faculdades.save(Faculdade.builder().nome("Faculdade Nova").build());

            var ofertaOriginal = ofertas.save(CursoOfertado.builder()
                    .curso(curso).faculdade(facOriginal).modalidadeEnsino(ModalidadeEnsino.PRESENCIAL).build());
            var ofertaNova = ofertas.save(CursoOfertado.builder()
                    .curso(curso).faculdade(facNova).modalidadeEnsino(ModalidadeEnsino.PRESENCIAL).build());

            perfis.save(PerfilAluno.builder().usuario(aluno1).cursoOfertado(ofertaOriginal)
                    .semestreAtual(3).pontoEmbarquePadrao(ponto1).build());
            perfis.save(PerfilAluno.builder().usuario(aluno2).cursoOfertado(ofertaOriginal)
                    .semestreAtual(5).pontoEmbarquePadrao(ponto1).build());

            // Reserva confirmada com snapshot da Faculdade Original
            reservas.save(Reserva.builder()
                    .aluno(aluno1)
                    .pontoEmbarque(ponto1)
                    .pontoEmbarqueNomeSnapshot("Praça Central")
                    .faculdadeIdSnapshot(facOriginal.getId())
                    .faculdadeNomeSnapshot("Faculdade Original")
                    .cursoNomeSnapshot("Direito")
                    .dataUtilizacao(dataUtilizacao)
                    .dataHoraReserva(LocalDateTime.of(2026, 10, 14, 8, 30))
                    .statusReserva(StatusReserva.CONFIRMADA)
                    .build());

            // Reserva cancelada (não deve entrar nos totais nem na lista)
            reservas.save(Reserva.builder()
                    .aluno(aluno2)
                    .pontoEmbarque(ponto1)
                    .pontoEmbarqueNomeSnapshot("Praça Central")
                    .faculdadeIdSnapshot(facOriginal.getId())
                    .faculdadeNomeSnapshot("Faculdade Original")
                    .cursoNomeSnapshot("Direito")
                    .dataUtilizacao(dataUtilizacao)
                    .dataHoraReserva(LocalDateTime.of(2026, 10, 14, 8, 40))
                    .statusReserva(StatusReserva.CANCELADA_PELO_ALUNO)
                    .dataHoraCancelamento(LocalDateTime.of(2026, 10, 14, 9, 0))
                    .build());

            motoristaId = motorista.getId();
            alunoConfirmadoId = aluno1.getId();
            faculdadeOriginalId = facOriginal.getId();
            faculdadeNovaId = facNova.getId();
            ofertaNovaId = ofertaNova.getId();
            pontoOriginalId = ponto1.getId();
        });
    }

    @AfterEach
    void limparAposTeste() {
        transacao.executeWithoutResult(status -> limparBanco());
    }

    private void limparBanco() {
        jdbc.execute("truncate table eventos_reserva");
        leituras.deleteAllInBatch();
        avisos.deleteAllInBatch();
        historicoDistribuicoes.deleteAllInBatch();
        itensDistribuicao.deleteAllInBatch();
        distribuicoes.deleteAllInBatch();
        datasSemFuncionamento.deleteAllInBatch();
        suspensoes.deleteAllInBatch();
        advertencias.deleteAllInBatch();
        solicitacoes.deleteAllInBatch();
        reservas.deleteAllInBatch();
        perfis.deleteAllInBatch();
        usuarios.deleteAllInBatch();
        ofertas.deleteAllInBatch();
        pontos.deleteAllInBatch();
        cursos.deleteAllInBatch();
        faculdades.deleteAllInBatch();
    }

    @Test
    void deveManterAgrupamentoPorSnapshotAposTrocaDeFaculdadeEExcluirCanceladas() {
        // Alterar faculdade do aluno e renomear ponto/faculdade originais após a reserva
        transacao.executeWithoutResult(status -> {
            var perfil = perfis.findByUsuarioId(alunoConfirmadoId).orElseThrow();
            var novaOferta = ofertas.findById(ofertaNovaId).orElseThrow();
            perfil.setCursoOfertado(novaOferta);
            perfis.save(perfil);

            var facOriginal = faculdades.findById(faculdadeOriginalId).orElseThrow();
            facOriginal.setNome("Faculdade Renomeada");
            faculdades.save(facOriginal);

            var ponto = pontos.findById(pontoOriginalId).orElseThrow();
            ponto.setNome("Ponto Renomeado");
            pontos.save(ponto);
        });

        // Resumo operacional: somente 1 reserva confirmada, agrupada pela Faculdade Original (snapshot)
        var resumo = consultaService.consultarResumo(motoristaId, dataUtilizacao);
        assertEquals(1L, resumo.totalReservas());
        assertEquals(1, resumo.faculdades().size());

        var faculdadeResumo = resumo.faculdades().getFirst();
        assertEquals(faculdadeOriginalId, faculdadeResumo.faculdadeId());
        assertEquals("Faculdade Original", faculdadeResumo.faculdadeNome());
        assertEquals(1L, faculdadeResumo.totalReservas());
        assertEquals("Praça Central", faculdadeResumo.pontosEmbarque().getFirst().pontoEmbarqueNome());

        // Lista de passageiros filtrada pela faculdade original retorna o aluno com snapshot preservado
        var paginaOriginal = consultaService.consultarPassageirosConfirmados(
                motoristaId, dataUtilizacao, faculdadeOriginalId, pontoOriginalId, 0, 10);
        assertEquals(1, paginaOriginal.getTotalElements());
        assertEquals("Beatriz Costa", paginaOriginal.getContent().getFirst().alunoNome());
        assertEquals("Faculdade Original", paginaOriginal.getContent().getFirst().faculdadeNome());
        assertEquals("Praça Central", paginaOriginal.getContent().getFirst().pontoEmbarqueNome());

        // Filtrar pela faculdade nova do perfil atual não deve trazer a reserva antiga
        var paginaNova = consultaService.consultarPassageirosConfirmados(
                motoristaId, dataUtilizacao, faculdadeNovaId, null, 0, 10);
        assertEquals(0, paginaNova.getTotalElements());
    }
}