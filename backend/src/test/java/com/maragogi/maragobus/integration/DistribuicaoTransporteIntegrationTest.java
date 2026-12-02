package com.maragogi.maragobus.integration;

import com.maragogi.maragobus.dto.distribuicao.ItemDistribuicaoRequest;
import com.maragogi.maragobus.dto.distribuicao.DistribuicaoTransporteResponse;
import com.maragogi.maragobus.dto.distribuicao.PublicarDistribuicaoRequest;
import com.maragogi.maragobus.dto.distribuicao.SalvarDistribuicaoRequest;
import com.maragogi.maragobus.entity.*;
import com.maragogi.maragobus.enums.*;
import com.maragogi.maragobus.exception.RecursoNaoEncontradoException;
import com.maragogi.maragobus.exception.RegraNegocioException;
import com.maragogi.maragobus.repository.*;
import com.maragogi.maragobus.service.DistribuicaoTransporteService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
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
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Import({PostgresTestConfiguration.class, DistribuicaoTransporteIntegrationTest.RelogioFixo.class})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class DistribuicaoTransporteIntegrationTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class RelogioFixo {
        @Bean
        @Primary
        RelogioControlado clockDistribuicaoTeste() {
            return new RelogioControlado();
        }
    }

    static class RelogioControlado extends Clock {
        private final AtomicReference<Instant> instante;
        private final ZoneId zona;

        RelogioControlado() {
            this(new AtomicReference<>(LocalDateTime.of(2026, 10, 14, 10, 0)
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
    @Autowired DistribuicaoTransporteService distribuicaoService;
    @Autowired HistoricoDistribuicaoTransporteRepository historicoRepository;
    @Autowired ItemDistribuicaoTransporteRepository itensRepository;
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
    @Autowired DataSource dataSource;
    @Autowired PostgreSQLContainer postgres;
    @Autowired JdbcTemplate jdbc;

    private TransactionTemplate transacao;
    private UUID motorista1Id;
    private UUID motorista2Id;
    private UUID alunoAId;
    private UUID alunoBId;
    private UUID faculdadeAId;
    private UUID faculdadeBId;

    @BeforeEach
    void preparar() throws Exception {
        assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
        relogio.definir("2026-10-14T11:00:00");
        try (var conexao = dataSource.getConnection()) {
            assertEquals(postgres.getJdbcUrl(), conexao.getMetaData().getURL());
            assertEquals("maragobus_integration_test", conexao.getCatalog());
        }
        transacao = new TransactionTemplate(manager);
        transacao.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        transacao.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        transacao.executeWithoutResult(status -> {
            limparBanco();

            var m1 = usuarios.save(Usuario.builder().nome("Motorista Um").cpf("11144477735")
                    .telefone("82988888881").endereco("Rua 1").email("m1@example.com")
                    .senha("hash-teste").tipoUsuario(TipoUsuario.MOTORISTA).build());
            var m2 = usuarios.save(Usuario.builder().nome("Motorista Dois").cpf("12345678901")
                    .telefone("82988888882").endereco("Rua 2").email("m2@example.com")
                    .senha("hash-teste").tipoUsuario(TipoUsuario.MOTORISTA).build());
            var alunoA = usuarios.save(Usuario.builder().nome("Aluno A").cpf("52998224725")
                    .telefone("82999999991").endereco("Rua A").email("alunoa@example.com")
                    .senha("hash-teste").tipoUsuario(TipoUsuario.ALUNO).build());
            var alunoB = usuarios.save(Usuario.builder().nome("Aluno B").cpf("98765432100")
                    .telefone("82999999992").endereco("Rua B").email("alunob@example.com")
                    .senha("hash-teste").tipoUsuario(TipoUsuario.ALUNO).build());

            var ponto = pontos.save(PontoEmbarque.builder().nome("Centro").build());
            var curso = cursos.save(Curso.builder().nome("Sistemas").build());
            var facA = faculdades.save(Faculdade.builder().nome("Faculdade A").build());
            var facB = faculdades.save(Faculdade.builder().nome("Faculdade B").build());

            var ofertaA = ofertas.save(CursoOfertado.builder()
                    .curso(curso).faculdade(facA).modalidadeEnsino(ModalidadeEnsino.PRESENCIAL).build());
            var ofertaB = ofertas.save(CursoOfertado.builder()
                    .curso(curso).faculdade(facB).modalidadeEnsino(ModalidadeEnsino.PRESENCIAL).build());

            perfis.save(PerfilAluno.builder().usuario(alunoA).cursoOfertado(ofertaA)
                    .semestreAtual(3).pontoEmbarquePadrao(ponto).build());
            perfis.save(PerfilAluno.builder().usuario(alunoB).cursoOfertado(ofertaB)
                    .semestreAtual(3).pontoEmbarquePadrao(ponto).build());

            LocalDate data = LocalDate.of(2026, 10, 14);
            reservas.save(Reserva.builder().aluno(alunoA).pontoEmbarque(ponto).dataUtilizacao(data)
                    .faculdadeIdSnapshot(facA.getId()).faculdadeNomeSnapshot(facA.getNome()).cursoNomeSnapshot(curso.getNome())
                    .dataHoraReserva(LocalDateTime.of(2026, 10, 13, 18, 0)).statusReserva(StatusReserva.CONFIRMADA).build());
            reservas.save(Reserva.builder().aluno(alunoB).pontoEmbarque(ponto).dataUtilizacao(data)
                    .faculdadeIdSnapshot(facB.getId()).faculdadeNomeSnapshot(facB.getNome()).cursoNomeSnapshot(curso.getNome())
                    .dataHoraReserva(LocalDateTime.of(2026, 10, 13, 18, 5)).statusReserva(StatusReserva.CONFIRMADA).build());

            motorista1Id = m1.getId();
            motorista2Id = m2.getId();
            alunoAId = alunoA.getId();
            alunoBId = alunoB.getId();
            faculdadeAId = facA.getId();
            faculdadeBId = facB.getId();
        });
    }

    @AfterEach
    void limparAposTeste() {
        transacao.executeWithoutResult(status -> limparBanco());
    }

    private void limparBanco() {
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS revisoes_operacionais_distribuicao (
                    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
                    data_utilizacao DATE NOT NULL
                )
                """);
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS publicacoes_distribuicao_transporte (
                    distribuicao_id UUID NOT NULL REFERENCES distribuicoes_transporte(id),
                    numero_versao INTEGER NOT NULL,
                    autor_id UUID NOT NULL REFERENCES usuarios(id),
                    autor_nome TEXT NOT NULL,
                    publicada_em TIMESTAMP NOT NULL,
                    atribuicoes JSONB NOT NULL,
                    revisao_operacional BIGINT,
                    PRIMARY KEY (distribuicao_id, numero_versao)
                )
                """);
        jdbc.execute("""
                CREATE OR REPLACE FUNCTION impedir_mutacao_publicacao_distribuicao() RETURNS TRIGGER
                LANGUAGE plpgsql AS $$
                BEGIN
                    RAISE EXCEPTION 'Publicações de distribuição são imutáveis';
                END;
                $$
                """);
        jdbc.execute("""
                DROP TRIGGER IF EXISTS publicacao_distribuicao_imutavel ON publicacoes_distribuicao_transporte;
                CREATE TRIGGER publicacao_distribuicao_imutavel
                    BEFORE UPDATE OR DELETE ON publicacoes_distribuicao_transporte
                    FOR EACH ROW EXECUTE FUNCTION impedir_mutacao_publicacao_distribuicao();
                """);
        jdbc.execute("""
                CREATE OR REPLACE FUNCTION incrementar_revisao_operacional_distribuicao(data DATE) RETURNS VOID
                LANGUAGE sql AS $$
                    INSERT INTO revisoes_operacionais_distribuicao (data_utilizacao) VALUES (data);
                $$
                """);
        jdbc.execute("""
                CREATE OR REPLACE FUNCTION invalidar_distribuicao_por_reserva() RETURNS TRIGGER
                LANGUAGE plpgsql AS $$
                DECLARE
                    data_anterior DATE;
                    data_nova DATE;
                    data_afetada DATE;
                BEGIN
                    IF tg_op = 'UPDATE' AND
                        (old.data_utilizacao, old.status_reserva, old.aluno_id, old.ponto_embarque_id,
                         old.ponto_embarque_nome_snapshot, old.faculdade_id_snapshot)
                        IS NOT DISTINCT FROM
                        (new.data_utilizacao, new.status_reserva, new.aluno_id, new.ponto_embarque_id,
                         new.ponto_embarque_nome_snapshot, new.faculdade_id_snapshot) THEN
                        RETURN NULL;
                    END IF;
                    IF tg_op <> 'INSERT' AND old.status_reserva = 'CONFIRMADA' THEN
                        data_anterior := old.data_utilizacao;
                    END IF;
                    IF tg_op <> 'DELETE' AND new.status_reserva = 'CONFIRMADA' THEN
                        data_nova := new.data_utilizacao;
                    END IF;
                    FOR data_afetada IN SELECT DISTINCT d FROM unnest(ARRAY[data_anterior, data_nova]) d
                                        WHERE d IS NOT NULL ORDER BY d LOOP
                        PERFORM incrementar_revisao_operacional_distribuicao(data_afetada);
                    END LOOP;
                    RETURN NULL;
                END;
                $$
                """);
        jdbc.execute("""
                DROP TRIGGER IF EXISTS reserva_revalidar_distribuicao ON reservas;
                CREATE TRIGGER reserva_revalidar_distribuicao
                    AFTER INSERT OR UPDATE OR DELETE ON reservas
                    FOR EACH ROW EXECUTE FUNCTION invalidar_distribuicao_por_reserva();
                """);
        jdbc.execute("""
                CREATE OR REPLACE FUNCTION invalidar_distribuicao_por_motorista() RETURNS TRIGGER
                LANGUAGE plpgsql AS $$
                DECLARE
                    data_afetada DATE;
                BEGIN
                    FOR data_afetada IN
                        SELECT d.data_utilizacao
                        FROM distribuicoes_transporte d
                                 JOIN LATERAL (
                            SELECT p.atribuicoes FROM publicacoes_distribuicao_transporte p
                            WHERE p.distribuicao_id = d.id ORDER BY p.numero_versao DESC LIMIT 1
                        ) ultima ON TRUE
                        WHERE ultima.atribuicoes @> jsonb_build_array(jsonb_build_object('motorista_id', old.id))
                        ORDER BY d.data_utilizacao
                    LOOP
                        PERFORM incrementar_revisao_operacional_distribuicao(data_afetada);
                    END LOOP;
                    RETURN NULL;
                END;
                $$
                """);
        jdbc.execute("""
                DROP TRIGGER IF EXISTS motorista_revalidar_distribuicao ON usuarios;
                CREATE TRIGGER motorista_revalidar_distribuicao
                    AFTER UPDATE OF ativo, tipo_usuario ON usuarios
                    FOR EACH ROW WHEN (old.ativo AND old.tipo_usuario = 'MOTORISTA'
                    AND (NOT new.ativo OR new.tipo_usuario <> 'MOTORISTA'))
                    EXECUTE FUNCTION invalidar_distribuicao_por_motorista();
                """);

        jdbc.execute("ALTER TABLE publicacoes_distribuicao_transporte DISABLE TRIGGER publicacao_distribuicao_imutavel");
        try {
            jdbc.execute("DELETE FROM publicacoes_distribuicao_transporte");
        } finally {
            jdbc.execute("ALTER TABLE publicacoes_distribuicao_transporte ENABLE TRIGGER publicacao_distribuicao_imutavel");
        }
        jdbc.execute("DELETE FROM revisoes_operacionais_distribuicao");
        historicoRepository.deleteAllInBatch();
        itensRepository.deleteAllInBatch();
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
    void deveExecutarFluxoCompartilhadoExigindoCoberturaDeFaculdadesERegistrandoAuditoria() {
        LocalDate data = LocalDate.of(2026, 10, 14);

        var r1 = distribuicaoService.salvarRascunho(motorista1Id, new SalvarDistribuicaoRequest(
                data, null, List.of(new ItemDistribuicaoRequest(faculdadeAId, motorista1Id))));
        assertEquals(StatusDistribuicaoTransporte.RASCUNHO, r1.status());
        assertEquals(1, r1.numeroRevisao());

        assertThrows(RegraNegocioException.class, () ->
                distribuicaoService.publicar(motorista1Id, new PublicarDistribuicaoRequest(data, r1.versao())));

        relogio.definir("2026-10-14T11:30:00");
        var r2 = distribuicaoService.salvarRascunho(motorista2Id, new SalvarDistribuicaoRequest(
                data, r1.versao(), List.of(
                new ItemDistribuicaoRequest(faculdadeAId, motorista1Id),
                new ItemDistribuicaoRequest(faculdadeBId, motorista2Id)
        )));
        assertEquals(2, r2.numeroRevisao());
        assertEquals(motorista2Id, r2.ultimoEditorId());
        assertTrue(r2.versao() > r1.versao());

        relogio.definir("2026-10-14T12:00:00");
        var publicada = distribuicaoService.publicar(motorista1Id, new PublicarDistribuicaoRequest(data, r2.versao()));
        assertEquals(StatusDistribuicaoTransporte.PUBLICADA, publicada.status());
        assertEquals(3, publicada.numeroRevisao());
        assertEquals(motorista1Id, publicada.publicadoPorId());
        assertEquals(2, publicada.itens().size());

        var historico = distribuicaoService.consultarHistorico(motorista2Id, data, 0, 10);
        assertEquals(3, historico.getTotalElements());
        assertEquals(AcaoAuditoriaDistribuicao.PUBLICACAO, historico.getContent().get(0).acao());
        assertEquals(AcaoAuditoriaDistribuicao.EDICAO, historico.getContent().get(1).acao());
        assertEquals(AcaoAuditoriaDistribuicao.CRIACAO, historico.getContent().get(2).acao());
    }

    @Test
    void devePreservarSnapshotERegistrarTransferenciaComAutorReal() {
        var data = LocalDate.of(2026, 10, 14);
        assertEquals(EstadoOperacionalDistribuicao.SEM_PUBLICACAO,
                distribuicaoService.consultarParaAluno(alunoAId).estadoOperacional());
        var primeira = publicarCompleta(data);
        assertEquals(1, primeira.ultimaPublicacao().numeroVersao());
        assertEquals("Motorista Um", distribuicaoService.consultarParaAluno(alunoAId)
                .atribuicaoAtual().motoristaNome());
        var reaberta = distribuicaoService.reabrir(motorista2Id, new PublicarDistribuicaoRequest(data, primeira.versao()));
        assertEquals(primeira.ultimaPublicacao(), reaberta.ultimaPublicacao());
        var editada = distribuicaoService.salvarRascunho(motorista2Id, new SalvarDistribuicaoRequest(data,
                reaberta.versao(), List.of(new ItemDistribuicaoRequest(faculdadeAId, motorista2Id),
                new ItemDistribuicaoRequest(faculdadeBId, motorista2Id))));
        assertEquals(primeira.ultimaPublicacao(), editada.ultimaPublicacao());
        var segunda = distribuicaoService.publicar(motorista2Id, new PublicarDistribuicaoRequest(data, editada.versao()));
        assertEquals(2, segunda.ultimaPublicacao().numeroVersao());
        assertEquals(motorista2Id, segunda.ultimaPublicacao().autorId());
        assertEquals(motorista1Id.toString(), jdbc.queryForObject("""
                select atribuicoes -> 0 ->> 'motorista_id'
                from publicacoes_distribuicao_transporte where numero_versao = 1
                """, String.class));
        assertThrows(org.springframework.dao.DataAccessException.class, () -> jdbc.update("""
                update publicacoes_distribuicao_transporte set atribuicoes = '[]' where numero_versao = 1
                """));
        var historico = distribuicaoService.consultarHistorico(motorista1Id, data, 0, 10).getContent();
        for (var acao : List.of(AcaoAuditoriaDistribuicao.TRANSFERENCIA, AcaoAuditoriaDistribuicao.REABERTURA)) {
            assertTrue(historico.stream().anyMatch(h -> h.acao() == acao
                    && motorista2Id.equals(h.motoristaResponsavelId())));
        }
    }

    @Test
    void deveRevalidarAposAlteracaoCancelamentoEDesativacaoSemAtribuirSubstituto() {
        var data = LocalDate.of(2026, 10, 14);
        var primeira = publicarCompleta(data);
        jdbc.update("update reservas set ponto_embarque_nome_snapshot = 'Novo ponto' where faculdade_id_snapshot = ?",
                faculdadeAId);
        assertPendente(data, 1);
        var segunda = distribuicaoService.publicar(motorista1Id, new PublicarDistribuicaoRequest(data, primeira.versao()));
        jdbc.update("update reservas set status_reserva = 'CANCELADA_PELO_ALUNO' where faculdade_id_snapshot = ?",
                faculdadeBId);
        assertPendente(data, 2);
        var editada = distribuicaoService.salvarRascunho(motorista1Id, new SalvarDistribuicaoRequest(data,
                segunda.versao(), List.of(new ItemDistribuicaoRequest(faculdadeAId, motorista1Id))));
        var terceira = distribuicaoService.publicar(motorista1Id, new PublicarDistribuicaoRequest(data, editada.versao()));
        assertEquals(1, terceira.ultimaPublicacao().atribuicoes().size());
        jdbc.update("update usuarios set ativo = false where id = ?", motorista1Id);
        assertPendente(data, 3);
        assertEquals(StatusDistribuicaoTransporte.DESATUALIZADA,
                distribuicaoService.consultarPorData(motorista2Id, data).status());
        assertThrows(RegraNegocioException.class, () -> distribuicaoService.publicar(motorista2Id,
                new PublicarDistribuicaoRequest(data, terceira.versao())));
        jdbc.update("update usuarios set ativo = false where id = ?", motorista2Id);
        assertThrows(RegraNegocioException.class, () -> distribuicaoService.publicar(motorista2Id,
                new PublicarDistribuicaoRequest(data, terceira.versao())));
        assertPendente(data, 3);
        assertEquals(motorista1Id.toString(), jdbc.queryForObject("""
                select atribuicoes -> 0 ->> 'motorista_id'
                from publicacoes_distribuicao_transporte where numero_versao = 3
                """, String.class));
    }

    @Test
    void deveReverterSnapshotAuditoriaEEstadoNaMesmaTransacao() {
        var data = LocalDate.of(2026, 10, 14);
        var rascunho = criarRascunhoCompleto(data);
        transacao.executeWithoutResult(tx -> {
            distribuicaoService.publicar(motorista1Id, new PublicarDistribuicaoRequest(data, rascunho.versao()));
            tx.setRollbackOnly();
        });
        assertEquals(EstadoOperacionalDistribuicao.SEM_PUBLICACAO,
                distribuicaoService.consultarParaAluno(alunoAId).estadoOperacional());
        assertEquals(rascunho, distribuicaoService.consultarPorData(motorista1Id, data));
        assertEquals(1, distribuicaoService.consultarHistorico(motorista1Id, data, 0, 10).getTotalElements());
    }

    @Test
    void deveRevalidarQuandoAlteracoesDeReservasConfirmamForaDaOrdem() throws Exception {
        var data = LocalDate.of(2026, 10, 14);
        var primeira = publicarCompleta(data);
        var alterada = new CountDownLatch(1);
        var liberarCommit = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var anterior = executor.submit(() -> transacao.executeWithoutResult(tx -> {
                jdbc.update("update reservas set ponto_embarque_nome_snapshot = 'Ponto A' where faculdade_id_snapshot = ?",
                        faculdadeAId);
                alterada.countDown();
                try {
                    assertTrue(liberarCommit.await(15, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
            }));
            try {
                assertTrue(alterada.await(5, TimeUnit.SECONDS));
                var segunda = executor.submit(() -> {
                    jdbc.update("update reservas set ponto_embarque_nome_snapshot = 'Ponto B' where faculdade_id_snapshot = ?",
                            faculdadeBId);
                    return distribuicaoService.publicar(motorista1Id,
                            new PublicarDistribuicaoRequest(data, primeira.versao()));
                }).get(10, TimeUnit.SECONDS);
                assertEquals(EstadoOperacionalDistribuicao.ATUALIZADA, segunda.ultimaPublicacao().estadoOperacional());
            } finally {
                liberarCommit.countDown();
            }
            anterior.get(5, TimeUnit.SECONDS);
        }
        assertPendente(data, 2);
    }

    @Test
    void deveGerarUmaUnicaPublicacaoParaDoisMotoristasComAMesmaVersao() throws Exception {
        var data = LocalDate.of(2026, 10, 14);
        var rascunho = criarRascunhoCompleto(data);
        var pedido = new PublicarDistribuicaoRequest(data, rascunho.versao());
        var iniciar = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var primeira = executor.submit(() -> {
                assertTrue(iniciar.await(5, TimeUnit.SECONDS));
                return distribuicaoService.publicar(motorista1Id, pedido);
            });
            var segunda = executor.submit(() -> {
                assertTrue(iniciar.await(5, TimeUnit.SECONDS));
                return distribuicaoService.publicar(motorista2Id, pedido);
            });
            iniciar.countDown();
            int sucessos = 0;
            for (var tentativa : List.of(primeira, segunda)) {
                try {
                    assertEquals(1, tentativa.get(15, TimeUnit.SECONDS).ultimaPublicacao().numeroVersao());
                    sucessos++;
                } catch (ExecutionException e) {
                    assertInstanceOf(RegraNegocioException.class, e.getCause());
                    assertTrue(e.getCause().getMessage().contains("Conflito de versão"));
                }
            }
            assertEquals(1, sucessos);
        }
        assertEquals(1, jdbc.queryForObject("select count(*) from publicacoes_distribuicao_transporte", Integer.class));
    }

    @Test
    void devePublicarSemAtribuicoesQuandoNaoHaReservasConfirmadasAntesDaMeiaNoite() {
        var data = LocalDate.of(2026, 10, 14);
        jdbc.update("update reservas set status_reserva = 'CANCELADA_PELO_ALUNO'");
        relogio.definir("2026-10-14T23:59:59");
        var rascunho = distribuicaoService.salvarRascunho(motorista1Id,
                new SalvarDistribuicaoRequest(data, null, List.of()));
        var publicada = distribuicaoService.publicar(motorista1Id, new PublicarDistribuicaoRequest(data, rascunho.versao()));
        assertTrue(publicada.ultimaPublicacao().atribuicoes().isEmpty());
        assertEquals(EstadoOperacionalDistribuicao.ATUALIZADA, publicada.ultimaPublicacao().estadoOperacional());
    }

    @Test
    void deveMigrarPublicacaoLegadaPreservandoRascunhoESinalizandoRevalidacao() {
        var data = LocalDate.of(2026, 10, 14);
        var rascunho = criarRascunhoCompleto(data);
        jdbc.execute("create schema legado_distribuicao");
        try {
            for (String tabela : List.of("usuarios", "faculdades", "reservas", "distribuicoes_transporte",
                    "itens_distribuicao_transporte", "historico_distribuicoes_transporte")) {
                jdbc.execute("create table legado_distribuicao." + tabela + " (like public." + tabela
                        + " including all)");
                jdbc.execute("insert into legado_distribuicao." + tabela + " select * from public." + tabela);
            }
            jdbc.update("""
                    update legado_distribuicao.distribuicoes_transporte
                    set status = 'PUBLICADA', publicado_por_id = ?, data_hora_publicacao = timestamp '2026-10-14 12:00'
                    where id = ?
                    """, motorista1Id, rascunho.id());
            jdbc.execute("""
                    create table legado_distribuicao.publicacoes_distribuicao_transporte (
                        distribuicao_id uuid not null,
                        numero_versao integer not null,
                        autor_id uuid not null,
                        autor_nome text not null,
                        publicada_em timestamp not null,
                        atribuicoes jsonb not null,
                        revisao_operacional bigint,
                        primary key (distribuicao_id, numero_versao)
                    )
                    """);
            jdbc.update("""
                    insert into legado_distribuicao.publicacoes_distribuicao_transporte
                    (distribuicao_id, numero_versao, autor_id, autor_nome, publicada_em, atribuicoes)
                    select d.id, 1, u.id, u.nome, d.data_hora_publicacao,
                           coalesce((
                               select jsonb_agg(jsonb_build_object(
                                   'faculdade_id', f.id, 'faculdade_nome', f.nome,
                                   'motorista_id', m.id, 'motorista_nome', m.nome) order by f.nome, f.id)
                               from legado_distribuicao.itens_distribuicao_transporte i
                               join legado_distribuicao.faculdades f on f.id = i.faculdade_id
                               join legado_distribuicao.usuarios m on m.id = i.motorista_id
                               where i.distribuicao_id = d.id
                           ), '[]'::jsonb)
                    from legado_distribuicao.distribuicoes_transporte d
                    join legado_distribuicao.usuarios u on u.id = d.publicado_por_id
                    where d.id = ?
                    """, rascunho.id());
            assertEquals(2, jdbc.queryForObject("""
                    select jsonb_array_length(atribuicoes)
                    from legado_distribuicao.publicacoes_distribuicao_transporte
                    where distribuicao_id = ? and autor_id = ? and revisao_operacional is null
                    """, Integer.class, rascunho.id(), motorista1Id));
            assertEquals(2, jdbc.queryForObject("""
                    select count(*) from legado_distribuicao.itens_distribuicao_transporte where distribuicao_id = ?
                    """, Integer.class, rascunho.id()));
        } finally {
            jdbc.execute("drop schema legado_distribuicao cascade");
        }
    }

    private DistribuicaoTransporteResponse publicarCompleta(LocalDate data) {
        var rascunho = criarRascunhoCompleto(data);
        return distribuicaoService.publicar(motorista1Id, new PublicarDistribuicaoRequest(data, rascunho.versao()));
    }

    private DistribuicaoTransporteResponse criarRascunhoCompleto(LocalDate data) {
        return distribuicaoService.salvarRascunho(motorista1Id, new SalvarDistribuicaoRequest(data, null,
                List.of(new ItemDistribuicaoRequest(faculdadeAId, motorista1Id),
                        new ItemDistribuicaoRequest(faculdadeBId, motorista2Id))));
    }

    private void assertPendente(LocalDate data, int versao) {
        var aluno = distribuicaoService.consultarParaAluno(alunoAId);
        assertEquals(EstadoOperacionalDistribuicao.DESATUALIZADA, aluno.estadoOperacional());
        assertEquals(versao, aluno.numeroVersao());
        assertNull(aluno.atribuicaoAtual());
    }

    // ---- Consulta do aluno: snapshot imutável e sinalização operacional no PostgreSQL ----

    @Test
    void alunoVeAusenciaAntesDaPrimeiraPublicacaoMesmoComRascunhoCompleto() {
        criarRascunhoCompleto(LocalDate.of(2026, 10, 14));

        var resposta = distribuicaoService.consultarParaAluno(alunoAId);

        assertEquals(EstadoOperacionalDistribuicao.SEM_PUBLICACAO, resposta.estadoOperacional());
        assertFalse(resposta.atualizacaoPendente());
        assertNull(resposta.numeroVersao());
        assertNull(resposta.atribuicaoAtual());
        assertNull(resposta.ultimaAtribuicaoPublicada());
    }

    @Test
    void alunoMantemUltimaPublicacaoDuranteReaberturaEVeNovoMotoristaSoAposPublicarSemAlterarSnapshotAnterior() {
        var data = LocalDate.of(2026, 10, 14);
        var primeira = publicarCompleta(data);
        var reaberta = distribuicaoService.reabrir(motorista2Id, new PublicarDistribuicaoRequest(data, primeira.versao()));
        var editada = distribuicaoService.salvarRascunho(motorista2Id, new SalvarDistribuicaoRequest(data,
                reaberta.versao(), List.of(new ItemDistribuicaoRequest(faculdadeAId, motorista2Id),
                new ItemDistribuicaoRequest(faculdadeBId, motorista2Id))));

        assertEquals(StatusDistribuicaoTransporte.RASCUNHO, distribuicaoService.consultarPorData(motorista1Id, data).status());
        var durante = distribuicaoService.consultarParaAluno(alunoAId);
        assertEquals(EstadoOperacionalDistribuicao.ATUALIZADA, durante.estadoOperacional());
        assertFalse(durante.atualizacaoPendente());
        assertEquals(1, durante.numeroVersao());
        assertEquals("Motorista Um", durante.atribuicaoAtual().motoristaNome());

        distribuicaoService.publicar(motorista2Id, new PublicarDistribuicaoRequest(data, editada.versao()));
        var depois = distribuicaoService.consultarParaAluno(alunoAId);
        assertEquals(2, depois.numeroVersao());
        assertFalse(depois.atualizacaoPendente());
        assertEquals("Motorista Dois", depois.atribuicaoAtual().motoristaNome());
        assertEquals(motorista1Id.toString(), jdbc.queryForObject("""
                select atribuicoes -> 0 ->> 'motorista_id'
                from publicacoes_distribuicao_transporte where numero_versao = 1
                """, String.class));
    }

    @Test
    void alunoNaoVePublicacaoNaoCommitadaEContinuaNaAnteriorAteOCommit() throws Exception {
        var data = LocalDate.of(2026, 10, 14);
        var primeira = publicarCompleta(data);
        var reaberta = distribuicaoService.reabrir(motorista2Id, new PublicarDistribuicaoRequest(data, primeira.versao()));
        var publicada = new CountDownLatch(1);
        var liberarCommit = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(1)) {
            var publicacao = executor.submit(() -> transacao.execute(tx -> {
                var resposta = distribuicaoService.publicar(motorista2Id,
                        new PublicarDistribuicaoRequest(data, reaberta.versao()));
                publicada.countDown();
                try {
                    assertTrue(liberarCommit.await(15, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
                return resposta;
            }));
            try {
                assertTrue(publicada.await(15, TimeUnit.SECONDS));
                var durante = distribuicaoService.consultarParaAluno(alunoAId);
                assertEquals(1, durante.numeroVersao());
                assertEquals(EstadoOperacionalDistribuicao.ATUALIZADA, durante.estadoOperacional());
            } finally {
                liberarCommit.countDown();
            }
            publicacao.get(15, TimeUnit.SECONDS);
        }
        assertEquals(2, distribuicaoService.consultarParaAluno(alunoAId).numeroVersao());
    }

    @Test
    void alteracaoDeReservaSinalizaPendenciaSemTratarMotoristaAnteriorComoConfirmacao() {
        var data = LocalDate.of(2026, 10, 14);
        publicarCompleta(data);
        assertEquals(EstadoOperacionalDistribuicao.ATUALIZADA,
                distribuicaoService.consultarParaAluno(alunoAId).estadoOperacional());

        jdbc.update("update reservas set ponto_embarque_nome_snapshot = 'Outro ponto' where aluno_id = ?", alunoBId);

        var pendente = distribuicaoService.consultarParaAluno(alunoAId);
        assertEquals(EstadoOperacionalDistribuicao.DESATUALIZADA, pendente.estadoOperacional());
        assertTrue(pendente.atualizacaoPendente());
        assertEquals(1, pendente.numeroVersao());
        assertNull(pendente.atribuicaoAtual());
        assertEquals("Motorista Um", pendente.ultimaAtribuicaoPublicada().motoristaNome());
    }

    @Test
    void cancelamentoDaReservaEncerraAConsultaDoTitularEMarcaPendenciaParaOsDemais() {
        var data = LocalDate.of(2026, 10, 14);
        publicarCompleta(data);

        jdbc.update("update reservas set status_reserva = 'CANCELADA_PELO_ALUNO' where aluno_id = ?", alunoAId);

        assertThrows(RecursoNaoEncontradoException.class, () -> distribuicaoService.consultarParaAluno(alunoAId));
        var outro = distribuicaoService.consultarParaAluno(alunoBId);
        assertTrue(outro.atualizacaoPendente());
        assertNull(outro.atribuicaoAtual());
        assertEquals("Motorista Dois", outro.ultimaAtribuicaoPublicada().motoristaNome());
    }

    @Test
    void motoristaDesativadoOuBloqueadoNaoApareceComoResponsavelAtualDoAluno() {
        var data = LocalDate.of(2026, 10, 14);
        publicarCompleta(data);

        // Bloqueio não passa pelo gatilho de revisão: a consulta reavalia a elegibilidade do motorista.
        jdbc.update("update usuarios set bloqueado = true where id = ?", motorista1Id);
        var bloqueado = distribuicaoService.consultarParaAluno(alunoAId);
        assertTrue(bloqueado.atualizacaoPendente());
        assertNull(bloqueado.atribuicaoAtual());
        assertEquals("Motorista Um", bloqueado.ultimaAtribuicaoPublicada().motoristaNome());
        var semAlteracao = distribuicaoService.consultarParaAluno(alunoBId);
        assertEquals(EstadoOperacionalDistribuicao.ATUALIZADA, semAlteracao.estadoOperacional());
        assertEquals("Motorista Dois", semAlteracao.atribuicaoAtual().motoristaNome());

        // Desativação aciona o gatilho e invalida a publicação do dia para todos.
        jdbc.update("update usuarios set ativo = false where id = ?", motorista2Id);
        var desativado = distribuicaoService.consultarParaAluno(alunoBId);
        assertTrue(desativado.atualizacaoPendente());
        assertNull(desativado.atribuicaoAtual());
        assertEquals("Motorista Dois", desativado.ultimaAtribuicaoPublicada().motoristaNome());
    }

    @Test
    void faculdadeSemAtribuicaoNaPublicacaoFicaPendenteSemMotoristaEExigeNovaCobertura() {
        var data = LocalDate.of(2026, 10, 14);
        publicarCompleta(data);
        var faculdadeCId = transacao.execute(status ->
                faculdades.save(Faculdade.builder().nome("Faculdade C").build()).getId());

        jdbc.update("""
                update reservas set faculdade_id_snapshot = ?, faculdade_nome_snapshot = 'Faculdade C'
                where aluno_id = ?
                """, faculdadeCId, alunoAId);

        var semAtribuicao = distribuicaoService.consultarParaAluno(alunoAId);
        assertEquals(EstadoOperacionalDistribuicao.DESATUALIZADA, semAtribuicao.estadoOperacional());
        assertTrue(semAtribuicao.atualizacaoPendente());
        assertNull(semAtribuicao.atribuicaoAtual());
        assertNull(semAtribuicao.ultimaAtribuicaoPublicada());
        var versaoAtual = distribuicaoService.consultarPorData(motorista1Id, data).versao();
        assertThrows(RegraNegocioException.class, () -> distribuicaoService.publicar(motorista1Id,
                new PublicarDistribuicaoRequest(data, versaoAtual)));
    }

    @Test
    void deveSerializarEdicoesSimultaneasERejeitarVersaoObsoletaNoPostgres() throws Exception {
        LocalDate data = LocalDate.of(2026, 10, 14);
        var inicial = distribuicaoService.salvarRascunho(motorista1Id, new SalvarDistribuicaoRequest(
                data, null, List.of(new ItemDistribuicaoRequest(faculdadeAId, motorista1Id))));

        var primeiraSalva = new CountDownLatch(1);
        var liberarCommit = new CountDownLatch(1);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var edicaoMotorista1 = executor.submit(() -> transacao.execute(status -> {
                var resp = distribuicaoService.salvarRascunho(motorista1Id, new SalvarDistribuicaoRequest(
                        data, inicial.versao(), List.of(
                        new ItemDistribuicaoRequest(faculdadeAId, motorista1Id),
                        new ItemDistribuicaoRequest(faculdadeBId, motorista1Id)
                )));
                primeiraSalva.countDown();
                try { assertTrue(liberarCommit.await(15, TimeUnit.SECONDS)); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IllegalStateException(e); }
                return resp;
            }));

            try {
                assertTrue(primeiraSalva.await(15, TimeUnit.SECONDS));
                var edicaoMotorista2 = executor.submit(() -> distribuicaoService.salvarRascunho(
                        motorista2Id, new SalvarDistribuicaoRequest(
                                data, inicial.versao(), List.of(
                                new ItemDistribuicaoRequest(faculdadeAId, motorista2Id)
                        ))));

                assertTrue(aguardarLockEmDistribuicoes(), "A segunda edição deve aguardar o lock pessimista da distribuição.");
                liberarCommit.countDown();

                var resp1 = edicaoMotorista1.get(15, TimeUnit.SECONDS);
                assertEquals(2, resp1.numeroRevisao());

                var erro = assertThrows(ExecutionException.class, () -> edicaoMotorista2.get(15, TimeUnit.SECONDS));
                assertInstanceOf(RegraNegocioException.class, erro.getCause());
                assertTrue(erro.getCause().getMessage().contains("Conflito de versão"));
            } finally {
                liberarCommit.countDown();
            }
        }
    }

    private boolean aguardarLockEmDistribuicoes() throws InterruptedException {
        long limite = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < limite) {
            boolean bloqueada = Boolean.TRUE.equals(jdbc.queryForObject("""
                    select exists(select 1 from pg_stat_activity
                    where datname = current_database() and pid <> pg_backend_pid()
                    and wait_event_type = 'Lock' and query like '%distribuicoes_transporte%')
                    """, Boolean.class));
            if (bloqueada) {
                return true;
            }
            Thread.sleep(25);
        }
        return false;
    }
}