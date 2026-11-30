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
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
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

    private void reservar(Usuario aluno, PontoEmbarque ponto, Faculdade faculdade, StatusReserva status, int minuto) {
        reservas.save(Reserva.builder()
                .aluno(aluno).pontoEmbarque(ponto)
                .pontoEmbarqueNomeSnapshot(ponto.getNome())
                .faculdadeIdSnapshot(faculdade.getId()).faculdadeNomeSnapshot(faculdade.getNome())
                .cursoNomeSnapshot("Direito")
                .dataUtilizacao(dataUtilizacao)
                .dataHoraReserva(LocalDateTime.of(2026, 10, 14, 7, minuto))
                .statusReserva(status)
                .dataHoraCancelamento(status == StatusReserva.CONFIRMADA ? null : LocalDateTime.of(2026, 10, 14, 9, 30))
                .build());
    }

    private Usuario novoAluno(String nome, int numero, CursoOfertado oferta, PontoEmbarque ponto) {
        var aluno = usuarios.save(Usuario.builder().nome(nome).cpf(String.format("%011d", 70000 + numero))
                .telefone("82999990" + numero).endereco("Rua " + numero).email("aluno" + numero + "@example.com")
                .senha("hash-teste").tipoUsuario(TipoUsuario.ALUNO).build());
        perfis.save(PerfilAluno.builder().usuario(aluno).cursoOfertado(oferta).semestreAtual(2)
                .pontoEmbarquePadrao(ponto).build());
        return aluno;
    }

    @Test
    void deveManterTotaisEPaginacaoCoerentesPorFaculdadeEPontoSemDuplicarNemIncluirCanceladas() {
        transacao.executeWithoutResult(status -> {
            var ponto1 = pontos.findById(pontoOriginalId).orElseThrow();
            var ponto2 = pontos.save(PontoEmbarque.builder().nome("Terminal").build());
            var facOriginal = faculdades.findById(faculdadeOriginalId).orElseThrow();
            var facNova = faculdades.findById(faculdadeNovaId).orElseThrow();
            var ofertaOriginal = perfis.findByUsuarioId(alunoConfirmadoId).orElseThrow().getCursoOfertado();
            var ofertaNova = ofertas.findById(ofertaNovaId).orElseThrow();

            // Homônima de "Beatriz Costa" no mesmo ponto e faculdade: dois passageiros distintos, nunca fundidos.
            reservar(novoAluno("Beatriz Costa", 10, ofertaOriginal, ponto1), ponto1, facOriginal, StatusReserva.CONFIRMADA, 1);
            reservar(novoAluno("Daniel Souza", 11, ofertaNova, ponto1), ponto1, facNova, StatusReserva.CONFIRMADA, 2);
            reservar(novoAluno("Eva Rocha", 12, ofertaNova, ponto2), ponto2, facNova, StatusReserva.CONFIRMADA, 3);
            reservar(novoAluno("Fabio Alves", 13, ofertaOriginal, ponto2), ponto2, facOriginal, StatusReserva.CONFIRMADA, 4);
            // Canceladas (de qualquer causa) não entram em lista nem em total.
            reservar(novoAluno("Gina Dias", 14, ofertaNova, ponto2), ponto2, facNova, StatusReserva.CANCELADA_POR_SUSPENSAO, 5);
            reservar(novoAluno("Hugo Lima", 15, ofertaOriginal, ponto1), ponto1, facOriginal, StatusReserva.CANCELADA_PELO_ALUNO, 6);
        });

        // Confirmadas: Original = 2 (ponto1) + 1 (ponto2) = 3; Nova = 1 (ponto1) + 1 (ponto2) = 2; total = 5.
        var resumo = consultaService.consultarResumo(motoristaId, dataUtilizacao);
        assertEquals(5L, resumo.totalReservas());
        assertEquals(2, resumo.quantidadeFaculdades());
        var original = resumo.faculdades().stream().filter(f -> f.faculdadeId().equals(faculdadeOriginalId)).findFirst().orElseThrow();
        var nova = resumo.faculdades().stream().filter(f -> f.faculdadeId().equals(faculdadeNovaId)).findFirst().orElseThrow();
        assertEquals(3L, original.totalReservas());
        assertEquals(2L, nova.totalReservas());
        assertEquals(original.totalReservas(), original.pontosEmbarque().stream().mapToLong(p -> p.totalReservas()).sum());
        assertEquals(nova.totalReservas(), nova.pontosEmbarque().stream().mapToLong(p -> p.totalReservas()).sum());
        assertEquals(2L, original.pontosEmbarque().stream().filter(p -> p.pontoEmbarqueId().equals(pontoOriginalId))
                .findFirst().orElseThrow().totalReservas());

        // Paginação: totalElements idêntico em todas as páginas, sem duplicidade entre páginas, sem canceladas.
        var vistos = new HashSet<UUID>();
        var nomes = new ArrayList<String>();
        for (int pagina = 0; pagina < 3; pagina++) {
            var resultado = consultaService.consultarPassageirosConfirmados(motoristaId, dataUtilizacao, null, null, pagina, 2);
            assertEquals(5L, resultado.getTotalElements());
            assertEquals(3, resultado.getTotalPages());
            assertEquals(pagina < 2 ? 2 : 1, resultado.getContent().size());
            resultado.getContent().forEach(p -> {
                assertTrue(vistos.add(p.reservaId()), "reserva repetida entre páginas: " + p.reservaId());
                nomes.add(p.alunoNome());
            });
        }
        assertEquals(5, vistos.size());
        assertFalse(nomes.contains("Gina Dias"));
        assertFalse(nomes.contains("Hugo Lima"));
        assertEquals(2, nomes.stream().filter("Beatriz Costa"::equals).count());
        var alem = consultaService.consultarPassageirosConfirmados(motoristaId, dataUtilizacao, null, null, 3, 2);
        assertTrue(alem.getContent().isEmpty());
        assertEquals(5L, alem.getTotalElements());

        // Os totais filtrados da lista batem com os totais do resumo.
        assertEquals(original.totalReservas(), consultaService.consultarPassageirosConfirmados(
                motoristaId, dataUtilizacao, faculdadeOriginalId, null, 0, 50).getTotalElements());
        assertEquals(nova.totalReservas(), consultaService.consultarPassageirosConfirmados(
                motoristaId, dataUtilizacao, faculdadeNovaId, null, 0, 50).getTotalElements());
        assertEquals(2L, consultaService.consultarPassageirosConfirmados(
                motoristaId, dataUtilizacao, faculdadeOriginalId, pontoOriginalId, 0, 50).getTotalElements());
        List<UUID> ordemPrimeiraConsulta = consultaService.consultarPassageirosConfirmados(
                motoristaId, dataUtilizacao, null, null, 0, 50).getContent().stream().map(p -> p.reservaId()).toList();
        List<UUID> ordemSegundaConsulta = consultaService.consultarPassageirosConfirmados(
                motoristaId, dataUtilizacao, null, null, 0, 50).getContent().stream().map(p -> p.reservaId()).toList();
        assertEquals(ordemPrimeiraConsulta, ordemSegundaConsulta);
    }

    @Test
    void deveManterReservaConfirmadaSemSnapshotNoGrupoDesconhecidoSemInferirFaculdadePeloPerfilAtual() {
        // O perfil do aluno ainda aponta para a Faculdade Original, mas a reserva confirmada não tem snapshot.
        transacao.executeWithoutResult(status -> jdbc.update(
                "update reservas set faculdade_id_snapshot = null, faculdade_nome_snapshot = null where status_reserva = 'CONFIRMADA'"));

        var resumo = consultaService.consultarResumo(motoristaId, dataUtilizacao);
        assertEquals(1L, resumo.totalReservas());
        assertEquals(0, resumo.quantidadeFaculdades());
        assertNull(resumo.faculdades().getFirst().faculdadeId());
        assertNull(resumo.faculdades().getFirst().faculdadeNome());

        // A reserva continua listada (total coerente com o resumo), mas nunca é atribuída à faculdade atual do perfil.
        var todas = consultaService.consultarPassageirosConfirmados(motoristaId, dataUtilizacao, null, null, 0, 10);
        assertEquals(1L, todas.getTotalElements());
        assertNull(todas.getContent().getFirst().faculdadeId());
        assertEquals(0L, consultaService.consultarPassageirosConfirmados(
                motoristaId, dataUtilizacao, faculdadeOriginalId, null, 0, 10).getTotalElements());
    }

    @Test
    void naoDeveTratarReservaCanceladaSemSnapshotComoInconsistencia() {
        transacao.executeWithoutResult(status -> jdbc.update(
                "update reservas set faculdade_id_snapshot = null, faculdade_nome_snapshot = null where status_reserva <> 'CONFIRMADA'"));

        assertEquals(1L, consultaService.consultarResumo(motoristaId, dataUtilizacao).totalReservas());
        assertEquals(1L, consultaService.consultarPassageirosConfirmados(
                motoristaId, dataUtilizacao, null, null, 0, 10).getTotalElements());
    }
}
