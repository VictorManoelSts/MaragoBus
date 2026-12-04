package com.maragogi.maragobus.service;
import com.maragogi.maragobus.integration.PostgresTestConfiguration;

import com.maragogi.maragobus.dto.datasemfuncionamento.CadastroDataSemFuncionamentoRequest;
import com.maragogi.maragobus.dto.datasemfuncionamento.DataSemFuncionamentoResponse;
import com.maragogi.maragobus.dto.reserva.CriacaoReservaRequest;
import com.maragogi.maragobus.dto.reserva.ReservaResponse;
import com.maragogi.maragobus.dto.solicitacaoadvertencia.AprovacaoSolicitacaoAdvertenciaRequest;
import com.maragogi.maragobus.dto.suspensao.DefinicaoDuracaoSuspensaoRequest;
import com.maragogi.maragobus.entity.*;
import com.maragogi.maragobus.enums.*;
import com.maragogi.maragobus.exception.RecursoNaoEncontradoException;
import com.maragogi.maragobus.exception.RegraNegocioException;
import com.maragogi.maragobus.repository.*;
import com.maragogi.maragobus.service.AnaliseSolicitacaoAdvertenciaService;
import com.maragogi.maragobus.service.DataSemFuncionamentoService;
import com.maragogi.maragobus.service.ReservaService;
import com.maragogi.maragobus.service.SuspensaoService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;
import java.time.*;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = "maragobus.eventos-reserva.instalar-gatilho=true")
@Import({PostgresTestConfiguration.class, DataSemFuncionamentoIntegrationTest.RelogioFixo.class})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class DataSemFuncionamentoIntegrationTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class RelogioFixo {
        @Bean
        @Primary
        RelogioControlado clockDataSemFuncionamentoTeste() {
            return new RelogioControlado();
        }
    }

    static class RelogioControlado extends Clock {
        private final AtomicReference<Instant> instante;
        private final ZoneId zona;

        RelogioControlado() {
            this(new AtomicReference<>(LocalDateTime.of(2026, 10, 12, 10, 0)
                    .atZone(ZoneId.of("America/Maceio")).toInstant()), ZoneOffset.UTC);
        }

        private RelogioControlado(AtomicReference<Instant> instante, ZoneId zona) {
            this.instante = instante;
            this.zona = zona;
        }

        void definir(String local) {
            instante.set(LocalDateTime.parse(local).atZone(ZoneId.of("America/Maceio")).toInstant());
        }

        @Override public ZoneId getZone() { return zona; }
        @Override public Clock withZone(ZoneId zone) { return new RelogioControlado(instante, zone); }
        @Override public Instant instant() { return instante.get(); }
    }

    @Autowired RelogioControlado relogio;
    @Autowired DataSemFuncionamentoService dataSemFuncionamentoService;
    @Autowired AnaliseSolicitacaoAdvertenciaService analiseService;
    @Autowired SuspensaoService suspensaoService;
    @Autowired ReservaService reservaService;
    @Autowired DataSemFuncionamentoRepository datasSemFuncionamento;
    @Autowired HistoricoDataSemFuncionamentoRepository historicoDatas;
    @Autowired SuspensaoRepository suspensoes;
    @Autowired AdvertenciaRepository advertencias;
    @Autowired SolicitacaoAdvertenciaRepository solicitacoes;
    @Autowired ReservaRepository reservas;
    @Autowired EventoReservaRepository eventos;
    @Autowired JdbcTemplate jdbc;
    @Autowired PerfilAlunoRepository perfis;
    @Autowired UsuarioRepository usuarios;
    @Autowired CursoOfertadoRepository ofertas;
    @Autowired PontoEmbarqueRepository pontos;
    @Autowired CursoRepository cursos;
    @Autowired FaculdadeRepository faculdades;
    @Autowired PlatformTransactionManager manager;
    @Autowired DataSource dataSource;
    @Autowired PostgreSQLContainer postgres;

    private TransactionTemplate transacao;
    private UUID adminId;
    private UUID motoristaId;
    private UUID alunoId;
    private UUID pontoId;

    @BeforeEach
    void preparar() throws Exception {
        assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
        relogio.definir("2026-10-12T10:00:00");
        try (var conexao = dataSource.getConnection()) {
            assertEquals(postgres.getJdbcUrl(), conexao.getMetaData().getURL());
            assertEquals("maragobus_integration_test", conexao.getCatalog());
        }
        transacao = new TransactionTemplate(manager);
        transacao.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        transacao.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        transacao.executeWithoutResult(status -> {
            limparBanco();

            var admin = usuarios.save(Usuario.builder().nome("Admin Teste").cpf("11144477735")
                    .telefone("82988888888").endereco("Rua Admin").email("admin@example.com")
                    .senha("hash-teste").tipoUsuario(TipoUsuario.ADMIN).build());
            var motorista = usuarios.save(Usuario.builder().nome("Motorista Teste").cpf("12345678901")
                    .telefone("82977777777").endereco("Rua Motorista").email("motorista@example.com")
                    .senha("hash-teste").tipoUsuario(TipoUsuario.MOTORISTA).build());
            var aluno = usuarios.save(Usuario.builder().nome("Aluno Teste").cpf("52998224725")
                    .telefone("82999999999").endereco("Rua Aluno").email("aluno@example.com")
                    .senha("hash-teste").tipoUsuario(TipoUsuario.ALUNO).build());
            var ponto = pontos.save(PontoEmbarque.builder().nome("Centro").build());
            var oferta = ofertas.save(CursoOfertado.builder()
                    .curso(cursos.save(Curso.builder().nome("Direito").build()))
                    .faculdade(faculdades.save(Faculdade.builder().nome("Faculdade").build()))
                    .modalidadeEnsino(ModalidadeEnsino.PRESENCIAL).build());
            perfis.save(PerfilAluno.builder().usuario(aluno).cursoOfertado(oferta)
                    .semestreAtual(4).pontoEmbarquePadrao(ponto).build());

            adminId = admin.getId();
            motoristaId = motorista.getId();
            alunoId = aluno.getId();
            pontoId = ponto.getId();
        });
    }

    @AfterEach
    void limparAposTeste() {
        transacao.executeWithoutResult(status -> limparBanco());
    }

    private void limparBanco() {
        jdbc.execute("truncate table eventos_reserva");
        jdbc.execute("truncate table historico_datas_sem_funcionamento");
        datasSemFuncionamento.deleteAllInBatch();
        jdbc.update("update advertencias set suspensao_id = null where suspensao_id is not null");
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

    private UUID novaSolicitacaoPendente(String descricao) {
        return transacao.execute(status -> solicitacoes.save(SolicitacaoAdvertencia.builder()
                .aluno(usuarios.findById(alunoId).orElseThrow())
                .motoristaSolicitante(usuarios.findById(motoristaId).orElseThrow())
                .descricao(descricao)
                .dataHoraSolicitacao(LocalDateTime.now(relogio.withZone(ZoneId.of("America/Maceio"))))
                .status(StatusSolicitacaoAdvertencia.PENDENTE)
                .build()).getId());
    }

    private UUID criarReservaConfirmada(LocalDate dataUtilizacao) {
        return transacao.execute(status -> reservas.save(Reserva.builder()
                .aluno(usuarios.findById(alunoId).orElseThrow())
                .pontoEmbarque(pontos.findById(pontoId).orElseThrow())
                .pontoEmbarqueNomeSnapshot("Ponto histórico")
                .faculdadeNomeSnapshot("Faculdade histórica")
                .cursoNomeSnapshot("Curso histórico")
                .dataUtilizacao(dataUtilizacao)
                .dataHoraReserva(dataUtilizacao.minusDays(1).atTime(18, 0))
                .statusReserva(StatusReserva.CONFIRMADA)
                .build()).getId());
    }

    @Test
    void deveCadastrarBloqueioCancelarReservasDaDataEBloquearNovaReserva() {
        LocalDate quarta = LocalDate.of(2026, 10, 14);
        LocalDate quinta = LocalDate.of(2026, 10, 15);
        UUID reservaQuartaId = criarReservaConfirmada(quarta);
        UUID reservaQuintaId = criarReservaConfirmada(quinta);

        var resposta = dataSemFuncionamentoService.cadastrar(
                adminId, new CadastroDataSemFuncionamentoRequest(quarta, "  Feriado municipal  "));

        assertAll(
                () -> assertNotNull(resposta.id()),
                () -> assertEquals(quarta, resposta.data()),
                () -> assertEquals("Feriado municipal", resposta.motivo()),
                () -> assertEquals(1L, resposta.reservasCanceladas()),
                () -> assertEquals(0L, resposta.suspensoesEstendidas())
        );

        UUID eventoId = transacao.execute(status -> {
            assertTrue(datasSemFuncionamento.existsByDataAndEstado(quarta, EstadoDataSemFuncionamento.ATIVA));

            var reservaQuarta = reservas.findById(reservaQuartaId).orElseThrow();
            assertEquals(StatusReserva.CANCELADA_SEM_FUNCIONAMENTO, reservaQuarta.getStatusReserva());
            assertEquals(LocalDateTime.of(2026, 10, 12, 10, 0), reservaQuarta.getDataHoraCancelamento());

            var reservaQuinta = reservas.findById(reservaQuintaId).orElseThrow();
            assertEquals(StatusReserva.CONFIRMADA, reservaQuinta.getStatusReserva());
            assertNull(reservaQuinta.getDataHoraCancelamento());
            assertTrue(eventos.findByReservaIdOrderByDataHoraEventoAscIdAsc(reservaQuintaId).isEmpty());

            var historico = eventos.findByReservaIdOrderByDataHoraEventoAscIdAsc(reservaQuartaId);
            assertEquals(1, historico.size());
            var evento = historico.getFirst();
            assertEquals(TipoEventoReserva.CANCELAMENTO_SEM_FUNCIONAMENTO, evento.getTipoEvento());
            assertEquals("SISTEMA", evento.getOrigem());
            assertEquals(StatusReserva.CONFIRMADA, evento.getStatusAnterior());
            assertEquals(reservaQuarta.getStatusReserva(), evento.getStatusNovo());
            assertEquals(reservaQuarta.getDataHoraCancelamento(), evento.getDataHoraEvento());
            assertEquals(adminId, evento.getAutorId());
            assertEquals("Admin Teste", evento.getAutorNomeSnapshot());
            assertEquals(TipoUsuario.ADMIN, evento.getAutorTipoSnapshot());
            assertEquals("Feriado municipal", evento.getMotivo());
            assertEquals(quarta, evento.getDataUtilizacaoSnapshot());
            assertEquals(pontoId, evento.getPontoEmbarqueIdSnapshot());
            assertEquals("Ponto histórico", evento.getPontoEmbarqueNomeSnapshot());
            assertEquals("Faculdade histórica", evento.getFaculdadeNomeSnapshot());
            assertEquals("Curso histórico", evento.getCursoNomeSnapshot());
            return evento.getId();
        });

        assertThrows(DataAccessException.class, () -> jdbc.update(
                "update eventos_reserva set motivo = 'Alterado' where id = ?", eventoId));
        assertThrows(DataAccessException.class, () -> jdbc.update(
                "delete from eventos_reserva where id = ?", eventoId));
        assertEquals("Feriado municipal", eventos.findById(eventoId).orElseThrow().getMotivo());

        // Mesmo na janela normal da quarta (terça às 18:00), a reserva deve ser rejeitada
        relogio.definir("2026-10-13T18:00:00");
        var erro = assertThrows(RegraNegocioException.class,
                () -> reservaService.cadastrar(alunoId, new CriacaoReservaRequest(quarta)));
        assertEquals("Não há funcionamento do transporte na data informada.", erro.getMessage());
    }

    @ParameterizedTest
    @CsvSource({"false, false", "true, false", "false, true", "true, true"})
    void deveCancelarReservaConcorrenteSomenteSeCriacaoConfirmar(boolean dataAutomatica, boolean rollback)
            throws Exception {
        relogio.definir("2026-10-14T17:00:00");
        LocalDate data = LocalDate.of(2026, 10, 15);
        var bloqueio = new CadastroDataSemFuncionamentoRequest(data, "Manutencao");

        try (var executor = Executors.newSingleThreadExecutor()) {
            var reserva = transacao.execute(status -> {
                var criada = reservar(dataAutomatica, data);
                reservas.flush();
                int pid = jdbc.queryForObject("select pg_backend_pid()", Integer.class);
                var bloqueioConcorrente = executor.submit(() -> dataSemFuncionamentoService.cadastrar(adminId, bloqueio));
                boolean aguardou = aguardarLockCalendario(pid, bloqueioConcorrente);
                if (rollback) {
                    status.setRollbackOnly();
                }
                return new ReservaComBloqueio(criada.id(), bloqueioConcorrente, aguardou);
            });

            assertEquals(rollback ? 0 : 1, reserva.bloqueio().get(10, TimeUnit.SECONDS).reservasCanceladas());
            assertTrue(reserva.aguardou(), "A alteração deve aguardar o lock compartilhado da reserva.");
            assertTrue(datasSemFuncionamento.existsByDataAndEstado(data, EstadoDataSemFuncionamento.ATIVA));
            var historico = eventos.findByReservaIdOrderByDataHoraEventoAscIdAsc(reserva.id());
            if (rollback) {
                assertFalse(reservas.existsById(reserva.id()));
                assertTrue(historico.isEmpty());
            } else {
                assertEquals(StatusReserva.CANCELADA_SEM_FUNCIONAMENTO,
                        reservas.findById(reserva.id()).orElseThrow().getStatusReserva());
                assertEquals(2, historico.size());
                assertEquals(1, historico.stream().filter(e -> e.getTipoEvento() == TipoEventoReserva.CRIACAO).count());
                assertEquals(1, historico.stream()
                        .filter(e -> e.getTipoEvento() == TipoEventoReserva.CANCELAMENTO_SEM_FUNCIONAMENTO).count());
            }
        }
    }

    @ParameterizedTest
    @CsvSource({"false, false", "true, false", "false, true", "true, true"})
    void deveReavaliarDisponibilidadeAposCalendarioConfirmarOuReverter(boolean dataAutomatica, boolean rollback)
            throws Exception {
        relogio.definir("2026-10-14T17:00:00");
        LocalDate data = LocalDate.of(2026, 10, 15);
        var bloqueio = new CadastroDataSemFuncionamentoRequest(data, "Manutencao");

        try (var executor = Executors.newSingleThreadExecutor()) {
            var tentativa = transacao.execute(status -> {
                dataSemFuncionamentoService.cadastrar(adminId, bloqueio);
                int pid = jdbc.queryForObject("select pg_backend_pid()", Integer.class);
                var reservaConcorrente = executor.submit(() -> reservar(dataAutomatica, data));
                boolean aguardou = aguardarLockCalendario(pid, reservaConcorrente);
                if (rollback) {
                    status.setRollbackOnly();
                }
                assertTrue(aguardou, "A reserva deve aguardar o lock exclusivo do calendário.");
                return reservaConcorrente;
            });

            assertEquals(!rollback, datasSemFuncionamento.existsByDataAndEstado(data, EstadoDataSemFuncionamento.ATIVA));
            if (!rollback && !dataAutomatica) {
                var erro = assertThrows(ExecutionException.class, () -> tentativa.get(10, TimeUnit.SECONDS));
                var causa = assertInstanceOf(RegraNegocioException.class, erro.getCause());
                assertEquals("Não há funcionamento do transporte na data informada.", causa.getMessage());
                assertEquals(0, reservas.count());
                assertEquals(0, eventos.count());
            } else {
                var criada = tentativa.get(10, TimeUnit.SECONDS);
                assertEquals(rollback ? data : data.plusDays(1), criada.dataUtilizacao());
                assertEquals(StatusReserva.CONFIRMADA, reservas.findById(criada.id()).orElseThrow().getStatusReserva());
                if (dataAutomatica) {
                    assertEquals(criada.id(), reservaService.reservarProximaDataDisponivel(alunoId).id());
                }
                assertEquals(1, reservas.count());
                assertEquals(1, eventos.count());
            }
        }
    }

    private ReservaResponse reservar(boolean dataAutomatica, LocalDate data) {
        return dataAutomatica ? reservaService.reservarProximaDataDisponivel(alunoId)
                : reservaService.cadastrar(alunoId, new CriacaoReservaRequest(data));
    }

    private boolean aguardarLockCalendario(int pidBloqueador, Future<?> concorrente) {
        long limite = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!concorrente.isDone() && System.nanoTime() < limite) {
            if (Boolean.TRUE.equals(jdbc.queryForObject("""
                    select exists (
                        select 1 from pg_locks
                        where locktype = 'advisory' and not granted
                          and ? = any(pg_blocking_pids(pid))
                    )
                    """, Boolean.class, pidBloqueador))) {
                return true;
            }
            try {
                Thread.sleep(25);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
        return false;
    }

    private record ReservaComBloqueio(UUID id,
            Future<DataSemFuncionamentoResponse> bloqueio,
            boolean aguardou) {}

    @Test
    void deveReverterBloqueioECancelamentoQuandoEventoFalharNoPostgres() {
        LocalDate data = LocalDate.of(2026, 10, 14);
        UUID reservaId = criarReservaConfirmada(data);

        jdbc.execute("""
                create function falhar_evento_teste() returns trigger language plpgsql as $$
                begin
                    raise exception 'FALHA_CONTROLADA_EVENTO' using errcode = '23514';
                end $$;
                """);
        try {
            jdbc.execute("""
                    create trigger falhar_evento_teste after insert on eventos_reserva
                    for each row execute function falhar_evento_teste()
                    """);
            var erro = assertThrows(DataIntegrityViolationException.class, () ->
                    dataSemFuncionamentoService.cadastrar(adminId,
                            new CadastroDataSemFuncionamentoRequest(data, "Feriado municipal")));
            assertTrue(erro.getMostSpecificCause().getMessage().contains("FALHA_CONTROLADA_EVENTO"));
        } finally {
            jdbc.execute("drop trigger if exists falhar_evento_teste on eventos_reserva");
            jdbc.execute("drop function falhar_evento_teste()");
        }

        transacao.executeWithoutResult(status -> {
            assertFalse(datasSemFuncionamento.existsByDataAndEstado(data, EstadoDataSemFuncionamento.ATIVA));
            var reserva = reservas.findById(reservaId).orElseThrow();
            assertEquals(StatusReserva.CONFIRMADA, reserva.getStatusReserva());
            assertNull(reserva.getDataHoraCancelamento());
            assertTrue(eventos.findByReservaIdOrderByDataHoraEventoAscIdAsc(reservaId).isEmpty());
        });
    }

    @Test
    void deveAnteciparAberturaDaReservaEPularDataBloqueadaNoPainelDoAluno() {
        // Quarta 14/10 às 17:00 com quinta 15/10 bloqueada -> reserva de sexta 16/10 já abre
        relogio.definir("2026-10-14T17:00:00");
        LocalDate quintaBloqueada = LocalDate.of(2026, 10, 15);
        LocalDate sexta = LocalDate.of(2026, 10, 16);

        dataSemFuncionamentoService.cadastrar(
                adminId, new CadastroDataSemFuncionamentoRequest(quintaBloqueada, "Ponto facultativo"));

        relogio.definir("2026-10-14T16:59:59");
        assertThrows(RegraNegocioException.class,
                () -> reservaService.cadastrar(alunoId, new CriacaoReservaRequest(sexta)));
        relogio.definir("2026-10-14T17:00:00");
        var reservaSexta = reservaService.cadastrar(alunoId, new CriacaoReservaRequest(sexta));
        assertEquals(sexta, reservaSexta.dataUtilizacao());
        assertEquals(StatusReserva.CONFIRMADA, reservaSexta.statusReserva());

        var painel = reservaService.consultarPainel(alunoId);
        assertNull(painel.reservaAtual());
        assertNotNull(painel.proximaReserva());
        assertEquals(sexta, painel.proximaReserva().dataUtilizacao());
        assertEquals(StatusReserva.CONFIRMADA, painel.proximaReserva().statusReserva());
    }

    @Test
    void deveEstenderSuspensaoVigentePulandoFimDeSemanaECancelarReservaNaNovaDataFim() {
        relogio.definir("2026-10-13T09:30:00");
        for (int i = 1; i <= 5; i++) {
            analiseService.aprovar(adminId, novaSolicitacaoPendente("Adv " + i),
                    new AprovacaoSolicitacaoAdvertenciaRequest(null));
        }
        var aprovacao6 = analiseService.aprovar(adminId, novaSolicitacaoPendente("Adv 6"),
                new AprovacaoSolicitacaoAdvertenciaRequest("Gatilho 3 dias"));
        suspensaoService.definirDuracao(adminId, aprovacao6.suspensaoId(),
                new DefinicaoDuracaoSuspensaoRequest(3, "Reincidência"));
        assertNotNull(aprovacao6.suspensaoId());

        LocalDate quintaBloqueada = LocalDate.of(2026, 10, 15);
        LocalDate segundaNovaDataFim = LocalDate.of(2026, 10, 19);
        UUID reservaSegundaId = criarReservaConfirmada(segundaNovaDataFim);

        relogio.definir("2026-10-14T09:30:00");
        // Bloqueio da quinta-feira interna à suspensão -> dataFim estendida de Sex(16) para Seg(19)
        var resposta = dataSemFuncionamentoService.cadastrar(
                adminId, new CadastroDataSemFuncionamentoRequest(quintaBloqueada, "Manutenção preventiva"));

        assertEquals(1L, resposta.suspensoesEstendidas());

        transacao.executeWithoutResult(status -> {
            var suspensao = suspensoes.findById(aprovacao6.suspensaoId()).orElseThrow();
            assertEquals(LocalDate.of(2026, 10, 14), suspensao.getDataInicio());
            assertEquals(segundaNovaDataFim, suspensao.getDataFim());

            var reservaSegunda = reservas.findById(reservaSegundaId).orElseThrow();
            assertEquals(StatusReserva.CANCELADA_POR_SUSPENSAO, reservaSegunda.getStatusReserva());
            assertEquals(LocalDateTime.of(2026, 10, 14, 9, 30), reservaSegunda.getDataHoraCancelamento());

            var historico = eventos.findByReservaIdOrderByDataHoraEventoAscIdAsc(reservaSegundaId);
            assertEquals(1, historico.size());
            var evento = historico.getFirst();
            assertEquals(TipoEventoReserva.CANCELAMENTO_POR_SUSPENSAO, evento.getTipoEvento());
            assertEquals("SISTEMA", evento.getOrigem());
            assertEquals(StatusReserva.CONFIRMADA, evento.getStatusAnterior());
            assertEquals(reservaSegunda.getStatusReserva(), evento.getStatusNovo());
            assertEquals(reservaSegunda.getDataHoraCancelamento(), evento.getDataHoraEvento());
            assertEquals(adminId, evento.getAutorId());
            assertTrue(evento.getMotivo().contains(quintaBloqueada.toString()));
        });

        // Na sexta às 18:00 (janela da segunda aberta), o aluno segue bloqueado pela suspensão estendida
        relogio.definir("2026-10-16T18:00:00");
        var erro = assertThrows(RegraNegocioException.class,
                () -> reservaService.cadastrar(alunoId, new CriacaoReservaRequest(segundaNovaDataFim)));
        assertEquals("O aluno está suspenso para a data de utilização informada.", erro.getMessage());
    }

    @Test
    void devePularDataSemFuncionamentoJaCadastradaAoAplicarNovaSuspensao() {
        // Segunda 12/10 às 18:00 com terça 13/10 já bloqueada -> suspensão de 1 dia deve cair na quarta 14/10
        relogio.definir("2026-10-12T18:00:00");
        LocalDate tercaBloqueada = LocalDate.of(2026, 10, 13);
        LocalDate quarta = LocalDate.of(2026, 10, 14);

        dataSemFuncionamentoService.cadastrar(
                adminId, new CadastroDataSemFuncionamentoRequest(tercaBloqueada, "Recesso"));

        analiseService.aprovar(adminId, novaSolicitacaoPendente("Adv 1"), new AprovacaoSolicitacaoAdvertenciaRequest(null));
        analiseService.aprovar(adminId, novaSolicitacaoPendente("Adv 2"), new AprovacaoSolicitacaoAdvertenciaRequest(null));
        var aprovacao3 = analiseService.aprovar(adminId, novaSolicitacaoPendente("Adv 3"),
                new AprovacaoSolicitacaoAdvertenciaRequest(null));
        suspensaoService.definirDuracao(adminId, aprovacao3.suspensaoId(),
                new DefinicaoDuracaoSuspensaoRequest(1, "Reincidência"));

        assertNotNull(aprovacao3.suspensaoId());
        transacao.executeWithoutResult(status -> {
            var suspensao = suspensoes.findById(aprovacao3.suspensaoId()).orElseThrow();
            assertEquals(quarta, suspensao.getDataInicio());
            assertEquals(quarta, suspensao.getDataFim());
        });
    }

    @Test
    void deveReativarSemApagarHistoricoSemRestaurarReservaEPermitirNovaApenasNaJanela() {
        LocalDate quarta = LocalDate.of(2026, 10, 14);
        UUID reservaOriginal = criarReservaConfirmada(quarta);
        var bloqueio = new CadastroDataSemFuncionamentoRequest(quarta, "Recesso");

        var cadastro = dataSemFuncionamentoService.cadastrar(adminId, bloqueio);
        assertEquals(EstadoDataSemFuncionamento.ATIVA, cadastro.estado());
        assertEquals(1, cadastro.reservasCanceladas());

        dataSemFuncionamentoService.reativar(adminId, cadastro.id(), "Recesso cancelado");

        // O registro continua consultável, agora REATIVADA, com autoria e motivo da reativação.
        var reativada = dataSemFuncionamentoService.consultarPorId(adminId, cadastro.id());
        assertEquals(quarta, reativada.data());
        assertEquals(EstadoDataSemFuncionamento.REATIVADA, reativada.estado());
        assertEquals(adminId, reativada.reativadoPorId());
        assertEquals("Recesso cancelado", reativada.motivoReativacao());
        assertNotNull(reativada.dataHoraReativacao());
        assertEquals("Recesso", reativada.motivo());
        assertEquals(1, datasSemFuncionamento.count());

        // Histórico: bloqueio e reativação, na ordem, com estado anterior e efeitos do bloqueio.
        var eventosCalendario = dataSemFuncionamentoService
                .consultarHistorico(adminId, cadastro.id(), 0, 10).getContent();
        assertEquals(2, eventosCalendario.size());
        assertEquals(TipoEventoDataSemFuncionamento.BLOQUEIO, eventosCalendario.get(0).tipoEvento());
        assertNull(eventosCalendario.get(0).estadoAnterior());
        assertEquals(EstadoDataSemFuncionamento.ATIVA, eventosCalendario.get(0).estadoNovo());
        assertEquals(1, eventosCalendario.get(0).reservasCanceladas());
        assertEquals(TipoEventoDataSemFuncionamento.REATIVACAO, eventosCalendario.get(1).tipoEvento());
        assertEquals(EstadoDataSemFuncionamento.ATIVA, eventosCalendario.get(1).estadoAnterior());
        assertEquals(EstadoDataSemFuncionamento.REATIVADA, eventosCalendario.get(1).estadoNovo());
        assertEquals("Recesso cancelado", eventosCalendario.get(1).motivo());
        assertEquals(adminId, eventosCalendario.get(1).autorId());

        // Reserva cancelada não volta; nova reserva só quando a janela real abre (terça 17h).
        assertEquals(StatusReserva.CANCELADA_SEM_FUNCIONAMENTO,
                reservas.findById(reservaOriginal).orElseThrow().getStatusReserva());
        relogio.definir("2026-10-13T16:59:59");
        assertThrows(RegraNegocioException.class,
                () -> reservaService.cadastrar(alunoId, new CriacaoReservaRequest(quarta)));
        relogio.definir("2026-10-13T17:00:00");
        var novaReserva = reservaService.cadastrar(alunoId, new CriacaoReservaRequest(quarta));
        assertNotEquals(reservaOriginal, novaReserva.id());
        assertEquals(StatusReserva.CONFIRMADA, novaReserva.statusReserva());
        assertEquals(StatusReserva.CANCELADA_SEM_FUNCIONAMENTO,
                reservas.findById(reservaOriginal).orElseThrow().getStatusReserva());
        assertEquals(1, eventos.findByReservaIdOrderByDataHoraEventoAscIdAsc(reservaOriginal).size());
    }

    @Test
    void deveBloquearNovamenteDataReativadaReaproveitandoRegistroEAcumulandoHistorico() {
        LocalDate quarta = LocalDate.of(2026, 10, 14);
        var primeiro = dataSemFuncionamentoService.cadastrar(
                adminId, new CadastroDataSemFuncionamentoRequest(quarta, "Recesso"));
        dataSemFuncionamentoService.reativar(adminId, primeiro.id(), null);

        var segundo = dataSemFuncionamentoService.cadastrar(
                adminId, new CadastroDataSemFuncionamentoRequest(quarta, "Manutenção"));

        // Uma única configuração por data: mesmo id, estado ATIVA de novo, sem resíduos da reativação.
        assertEquals(primeiro.id(), segundo.id());
        assertEquals(EstadoDataSemFuncionamento.ATIVA, segundo.estado());
        assertEquals("Manutenção", segundo.motivo());
        assertNull(segundo.reativadoPorId());
        assertNull(segundo.dataHoraReativacao());
        assertNull(segundo.motivoReativacao());
        assertEquals(1, datasSemFuncionamento.count());
        assertThrows(RegraNegocioException.class, () -> dataSemFuncionamentoService.cadastrar(
                adminId, new CadastroDataSemFuncionamentoRequest(quarta, "Duplicado")));

        var historicoCompleto = dataSemFuncionamentoService.consultarHistorico(adminId, primeiro.id(), 0, 10)
                .getContent();
        assertEquals(List.of(TipoEventoDataSemFuncionamento.BLOQUEIO, TipoEventoDataSemFuncionamento.REATIVACAO,
                        TipoEventoDataSemFuncionamento.REBLOQUEIO),
                historicoCompleto.stream().map(e -> e.tipoEvento()).toList());
        assertEquals(EstadoDataSemFuncionamento.REATIVADA, historicoCompleto.get(2).estadoAnterior());
        assertEquals("Recesso", historicoCompleto.get(2).motivoAnterior());
        assertEquals("Manutenção", historicoCompleto.get(2).motivo());
    }

    @Test
    void deveRejeitarReativacaoRepetidaSemDuplicarHistorico() {
        LocalDate quarta = LocalDate.of(2026, 10, 14);
        var cadastro = dataSemFuncionamentoService.cadastrar(
                adminId, new CadastroDataSemFuncionamentoRequest(quarta, "Recesso"));

        dataSemFuncionamentoService.reativar(adminId, cadastro.id(), null);
        assertThrows(RegraNegocioException.class,
                () -> dataSemFuncionamentoService.reativar(adminId, cadastro.id(), null));

        assertEquals(2, historicoDatas.count());
        var reativacao = dataSemFuncionamentoService.consultarHistorico(adminId, cadastro.id(), 0, 10)
                .getContent().get(1);
        assertEquals(DataSemFuncionamentoService.MOTIVO_REATIVACAO_PADRAO, reativacao.motivo());
        assertThrows(RecursoNaoEncontradoException.class,
                () -> dataSemFuncionamentoService.reativar(adminId, UUID.randomUUID(), null));
    }

    @Test
    void deveSerializarReativacoesConcorrentesERegistrarUmaUnicaTransicao() throws Exception {
        var cadastro = dataSemFuncionamentoService.cadastrar(adminId,
                new CadastroDataSemFuncionamentoRequest(LocalDate.of(2026, 10, 14), "Recesso"));
        var executor = Executors.newFixedThreadPool(2);
        try {
            var largada = new java.util.concurrent.CountDownLatch(1);
            List<Future<Boolean>> tentativas = new java.util.ArrayList<>();
            for (int i = 0; i < 2; i++) {
                tentativas.add(executor.submit(() -> {
                    largada.await();
                    try {
                        dataSemFuncionamentoService.reativar(adminId, cadastro.id(), "Concorrente");
                        return true;
                    } catch (RegraNegocioException esperado) {
                        return false;
                    }
                }));
            }
            largada.countDown();
            long sucessos = 0;
            for (var tentativa : tentativas) {
                if (tentativa.get(30, TimeUnit.SECONDS)) {
                    sucessos++;
                }
            }
            assertEquals(1, sucessos);
        } finally {
            executor.shutdownNow();
        }
        assertEquals(2, historicoDatas.count());
    }

    @Test
    void deveFiltrarPorEstadoEIgnorarDatasReativadasNosCalculosDeSuspensao() {
        // Segunda 12/10 às 18:00: terça 13/10 foi bloqueada e reativada -> volta a ser dia efetivo.
        relogio.definir("2026-10-12T18:00:00");
        LocalDate terca = LocalDate.of(2026, 10, 13);
        var bloqueio = dataSemFuncionamentoService.cadastrar(
                adminId, new CadastroDataSemFuncionamentoRequest(terca, "Recesso"));
        dataSemFuncionamentoService.cadastrar(adminId,
                new CadastroDataSemFuncionamentoRequest(LocalDate.of(2026, 10, 16), "Feriado"));
        dataSemFuncionamentoService.reativar(adminId, bloqueio.id(), "Recesso cancelado");

        assertEquals(1, dataSemFuncionamentoService
                .consultarTodas(adminId, 0, 10, EstadoDataSemFuncionamento.ATIVA).getTotalElements());
        assertEquals(1, dataSemFuncionamentoService
                .consultarTodas(adminId, 0, 10, EstadoDataSemFuncionamento.REATIVADA).getTotalElements());
        assertEquals(2, dataSemFuncionamentoService.consultarTodas(adminId, 0, 10).getTotalElements());
        assertEquals(java.util.Set.of(LocalDate.of(2026, 10, 16)),
                datasSemFuncionamento.findDatasAPartirDe(LocalDate.of(2026, 10, 12)));
        assertEquals(java.util.Set.of(), datasSemFuncionamento.findDatasNoPeriodo(terca, terca));

        analiseService.aprovar(adminId, novaSolicitacaoPendente("Adv 1"), new AprovacaoSolicitacaoAdvertenciaRequest(null));
        analiseService.aprovar(adminId, novaSolicitacaoPendente("Adv 2"), new AprovacaoSolicitacaoAdvertenciaRequest(null));
        var aprovacao3 = analiseService.aprovar(adminId, novaSolicitacaoPendente("Adv 3"),
                new AprovacaoSolicitacaoAdvertenciaRequest(null));
        suspensaoService.definirDuracao(adminId, aprovacao3.suspensaoId(),
                new DefinicaoDuracaoSuspensaoRequest(1, "Reincidência"));

        transacao.executeWithoutResult(status -> {
            var suspensao = suspensoes.findById(aprovacao3.suspensaoId()).orElseThrow();
            assertEquals(terca, suspensao.getDataInicio());
            assertEquals(terca, suspensao.getDataFim());
        });
    }

    @Test
    void deveReverterReativacaoQuandoHistoricoFalhaNoPostgres() {
        LocalDate quarta = LocalDate.of(2026, 10, 14);
        var cadastro = dataSemFuncionamentoService.cadastrar(
                adminId, new CadastroDataSemFuncionamentoRequest(quarta, "Recesso"));

        jdbc.execute("alter table historico_datas_sem_funcionamento "
                + "add constraint teste_rejeitar_reativacao check (tipo_evento <> 'REATIVACAO')");
        try {
            assertThrows(RuntimeException.class,
                    () -> dataSemFuncionamentoService.reativar(adminId, cadastro.id(), null));
        } finally {
            jdbc.execute("alter table historico_datas_sem_funcionamento drop constraint teste_rejeitar_reativacao");
        }

        // Falha do histórico obrigatório reverte a mudança de estado (GAP-022).
        assertEquals(EstadoDataSemFuncionamento.ATIVA,
                dataSemFuncionamentoService.consultarPorId(adminId, cadastro.id()).estado());
        assertEquals(1, historicoDatas.count());
    }

    @Test
    void deveRejeitarUsuariosSemAdministradorAtivo() {
        assertThrows(AccessDeniedException.class,
                () -> dataSemFuncionamentoService.consultarTodas(alunoId, 0, 10));
        assertThrows(AccessDeniedException.class,
                () -> dataSemFuncionamentoService.consultarHistorico(motoristaId, UUID.randomUUID(), 0, 10));
        assertThrows(AccessDeniedException.class,
                () -> dataSemFuncionamentoService.reativar(alunoId, UUID.randomUUID(), null));
        assertThrows(AccessDeniedException.class,
                () -> dataSemFuncionamentoService.reativar(motoristaId, UUID.randomUUID(), null));

        transacao.executeWithoutResult(status -> usuarios.findById(adminId).orElseThrow().setAtivo(false));
        assertThrows(AccessDeniedException.class,
                () -> dataSemFuncionamentoService.consultarPorId(adminId, UUID.randomUUID()));
        assertThrows(AccessDeniedException.class,
                () -> dataSemFuncionamentoService.reativar(adminId, UUID.randomUUID(), null));
    }

    @Test
    void deveConsultarPaginadoRejeitarDuplicidadeEReativarSomenteDataFutura() {
        LocalDate quarta = LocalDate.of(2026, 10, 14);
        LocalDate sexta = LocalDate.of(2026, 10, 16);

        var rQuarta = dataSemFuncionamentoService.cadastrar(
                adminId, new CadastroDataSemFuncionamentoRequest(quarta, "Feriado 1"));
        var rSexta = dataSemFuncionamentoService.cadastrar(
                adminId, new CadastroDataSemFuncionamentoRequest(sexta, "Feriado 2"));

        assertThrows(RegraNegocioException.class, () -> dataSemFuncionamentoService.cadastrar(
                adminId, new CadastroDataSemFuncionamentoRequest(quarta, "Duplicado")));

        var pagina = dataSemFuncionamentoService.consultarTodas(adminId, 0, 10);
        assertEquals(2, pagina.getTotalElements());
        assertEquals(quarta, pagina.getContent().get(0).data());
        assertEquals(sexta, pagina.getContent().get(1).data());

        // Reativação de data futura permitida; o registro não é apagado
        dataSemFuncionamentoService.reativar(adminId, rSexta.id(), null);
        assertEquals(2, datasSemFuncionamento.count());
        assertEquals(1, dataSemFuncionamentoService
                .consultarTodas(adminId, 0, 10, EstadoDataSemFuncionamento.ATIVA).getTotalElements());

        // Avançando para quinta 15/10, quarta 14/10 vira passada e não pode mais ser reativada
        relogio.definir("2026-10-15T10:00:00");
        assertThrows(RegraNegocioException.class, () -> dataSemFuncionamentoService.reativar(adminId, rQuarta.id(), null));
        assertThrows(RegraNegocioException.class, () -> dataSemFuncionamentoService.cadastrar(
                adminId, new CadastroDataSemFuncionamentoRequest(quarta, "Data passada")));
        assertEquals(2, datasSemFuncionamento.count());
    }
}
