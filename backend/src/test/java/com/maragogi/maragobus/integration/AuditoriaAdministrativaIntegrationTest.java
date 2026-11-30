package com.maragogi.maragobus.integration;

import com.maragogi.maragobus.entity.Curso;
import com.maragogi.maragobus.enums.TipoAcaoAuditoriaAdministrativa;
import com.maragogi.maragobus.exception.RegraNegocioException;
import com.maragogi.maragobus.repository.CursoRepository;
import com.maragogi.maragobus.repository.EventoAuditoriaAdministrativaRepository;
import com.maragogi.maragobus.service.AuditoriaAdministrativaService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Import(PostgresTestConfiguration.class)
class AuditoriaAdministrativaIntegrationTest {

    @Autowired AuditoriaAdministrativaService auditoriaService;
    @Autowired EventoAuditoriaAdministrativaRepository auditoriaRepository;
    @Autowired CursoRepository cursoRepository;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired JdbcTemplate jdbc;

    private TransactionTemplate transacao;

    @BeforeEach
    void preparar() {
        transacao = new TransactionTemplate(transactionManager);
        transacao.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        limpar();
        garantirTriggerAppendOnly();
    }

    private void garantirTriggerAppendOnly() {
        jdbc.execute("""
                CREATE OR REPLACE FUNCTION bloquear_mutacao_auditoria_administrativa()
                RETURNS TRIGGER AS $$
                BEGIN
                    RAISE EXCEPTION 'eventos_auditoria_administrativa é append-only: UPDATE e DELETE não são permitidos';
                END;
                $$ LANGUAGE plpgsql;
                """);
        jdbc.execute("DROP TRIGGER IF EXISTS trg_bloquear_mutacao_auditoria_administrativa ON eventos_auditoria_administrativa");
        jdbc.execute("""
                CREATE TRIGGER trg_bloquear_mutacao_auditoria_administrativa
                BEFORE UPDATE OR DELETE ON eventos_auditoria_administrativa
                FOR EACH ROW
                EXECUTE FUNCTION bloquear_mutacao_auditoria_administrativa()
                """);
    }

    @AfterEach
    void limparApos() {
        limpar();
    }

    private void limpar() {
        jdbc.execute("truncate table eventos_auditoria_administrativa");
        cursoRepository.deleteAllInBatch();
    }

    @Test
    void devePersistirAuditoriaNaMesmaTransacaoEBloquearUpdateEDeleteNoPostgres() {
        UUID adminId = UUID.randomUUID();
        UUID cursoId = transacao.execute(status -> {
            var curso = cursoRepository.save(Curso.builder().nome("Engenharia Civil").build());
            auditoriaService.registrarAcaoAdmin(
                    TipoAcaoAuditoriaAdministrativa.ATUALIZACAO_CURSO,
                    "Curso",
                    curso.getId(),
                    adminId,
                    "Cadastro inicial validado pelo admin",
                    "nome: Engenharia Civil",
                    "corr-pg-1"
            );
            return curso.getId();
        });

        var eventos = auditoriaRepository.findByEntidadeTipoAndEntidadeIdOrderByInstanteAsc("Curso", cursoId);
        assertEquals(1, eventos.size());
        var evento = eventos.getFirst();
        assertEquals(adminId, evento.getAutorId());
        assertEquals("corr-pg-1", evento.getCorrelationId());

        // Trigger no PostgreSQL deve bloquear UPDATE e DELETE
        assertThrows(DataAccessException.class, () ->
                jdbc.update("UPDATE eventos_auditoria_administrativa SET motivo = 'adulterado' WHERE id = ?", evento.getId()));
        assertThrows(DataAccessException.class, () ->
                jdbc.update("DELETE FROM eventos_auditoria_administrativa WHERE id = ?", evento.getId()));
    }

    @Test
    void deveFazerRollbackDaOperacaoQuandoAuditoriaObrigatoriaFalhar() {
        UUID adminId = UUID.randomUUID();

        assertThrows(RegraNegocioException.class, () -> transacao.executeWithoutResult(status -> {
            var curso = cursoRepository.saveAndFlush(Curso.builder().nome("Arquitetura").build());
            // Falha proposital por conter CPF completo na auditoria obrigatória
            auditoriaService.registrarAcaoAdmin(
                    TipoAcaoAuditoriaAdministrativa.ATUALIZACAO_CURSO,
                    "Curso",
                    curso.getId(),
                    adminId,
                    "Alteração solicitada por 123.456.789-01",
                    null,
                    "corr-rollback"
            );
        }));

        // Tanto o curso quanto o evento de auditoria devem ter sofrido rollback
        assertEquals(0, cursoRepository.count());
        assertEquals(0, auditoriaRepository.count());
    }

    @Test
    void deveSuportarGravacoesConcorrentesAppendOnlySemPerdaDeEventos() throws Exception {
        int threads = 8;
        UUID entidadeId = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();

        var executor = Executors.newFixedThreadPool(threads);
        var inicio = new CountDownLatch(1);
        var futuros = new ArrayList<Future<?>>();

        for (int i = 0; i < threads; i++) {
            final int indice = i;
            futuros.add(executor.submit(() -> {
                inicio.await();
                transacao.executeWithoutResult(status -> auditoriaService.registrarAcaoAdmin(
                        TipoAcaoAuditoriaAdministrativa.PUBLICACAO_AVISO,
                        "AvisoAdministrativo",
                        entidadeId,
                        adminId,
                        "Publicação concorrente #" + indice,
                        "versao: " + indice,
                        "corr-conc-" + indice
                ));
                return null;
            }));
        }

        inicio.countDown();
        for (var futuro : futuros) {
            futuro.get();
        }
        executor.shutdown();

        var eventos = auditoriaRepository.findByEntidadeTipoAndEntidadeIdOrderByInstanteAsc(
                "AvisoAdministrativo", entidadeId);
        assertEquals(threads, eventos.size());
    }
}