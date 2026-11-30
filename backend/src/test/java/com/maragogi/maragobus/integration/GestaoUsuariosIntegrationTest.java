package com.maragogi.maragobus.integration;

import com.maragogi.maragobus.dto.perfilaluno.AtualizacaoPerfilAlunoRequest;
import com.maragogi.maragobus.dto.perfilaluno.AutoedicaoPerfilAlunoRequest;
import com.maragogi.maragobus.dto.usuario.AtualizacaoUsuarioAdminRequest;
import com.maragogi.maragobus.dto.usuario.CadastroUsuarioAdminRequest;
import com.maragogi.maragobus.dto.usuario.CadastroUsuarioRequest;
import com.maragogi.maragobus.entity.*;
import com.maragogi.maragobus.enums.*;
import com.maragogi.maragobus.exception.RegraNegocioException;
import com.maragogi.maragobus.repository.*;
import com.maragogi.maragobus.service.GestaoUsuariosService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.annotation.DirtiesContext;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Import(PostgresTestConfiguration.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class GestaoUsuariosIntegrationTest {
    @Autowired GestaoUsuariosService gestao;
    @Autowired UsuarioRepository usuarios;
    @Autowired ReservaRepository reservas;
    @Autowired EventoReservaRepository eventos;
    @Autowired PontoEmbarqueRepository pontos;
    @Autowired CursoRepository cursos;
    @Autowired FaculdadeRepository faculdades;
    @Autowired CursoOfertadoRepository ofertas;
    @Autowired Clock clock;

    @Test
    void preservaSnapshotsECancelaSomenteReservasFuturas() {
        var admin = admin("52998224725");
        var ponto = pontos.save(PontoEmbarque.builder().nome("Praça").build());
        var novoPonto = pontos.save(PontoEmbarque.builder().nome("Terminal").build());
        var oferta = oferta("Direito", "Faculdade Original");
        var novaOferta = oferta("Engenharia", "Faculdade Nova");
        var cadastro = new CadastroUsuarioAdminRequest(TipoUsuario.ALUNO, dados("11144477735", "aluno@example.com"),
                oferta.getId(), 1, ponto.getId());
        var alunoId = gestao.cadastrar(admin, cadastro).id();
        assertThrows(RegraNegocioException.class, () -> gestao.cadastrar(admin, cadastro));
        assertThrows(RegraNegocioException.class, () -> gestao.cadastrar(admin, new CadastroUsuarioAdminRequest(
                TipoUsuario.MOTORISTA, dados("12345678909", "ALUNO@example.com"), null, null, null)));
        assertThrows(RegraNegocioException.class, () -> gestao.cadastrar(admin, new CadastroUsuarioAdminRequest(
                TipoUsuario.MOTORISTA, dados("11144477735", "outro@example.com"), null, null, null)));

        var agora = LocalDateTime.now(clock);
        var hoje = reserva(alunoId, ponto, oferta, agora, 0);
        var futura = reserva(alunoId, ponto, oferta, agora, 1);
        gestao.atualizarPerfil(alunoId, new AutoedicaoPerfilAlunoRequest("82988888888", "Rua B", novoPonto.getId()));
        var autoeditado = gestao.consultarPerfil(alunoId);
        assertEquals("82988888888", autoeditado.telefone());
        assertEquals("Rua B", autoeditado.endereco());
        assertEquals(novoPonto.getId(), autoeditado.perfilAluno().pontoEmbarquePadraoId());
        assertEquals(oferta.getId(), autoeditado.perfilAluno().cursoOfertadoId());
        var atualizado = gestao.atualizar(admin, alunoId, new AtualizacaoUsuarioAdminRequest("Nome Atualizado", "11144477735",
                "82988888888", "Rua B", null, null,
                new AtualizacaoPerfilAlunoRequest(novaOferta.getId(), 2, novoPonto.getId())));
        assertEquals(novaOferta.getId(), atualizado.perfilAluno().cursoOfertadoId());
        assertThrows(RegraNegocioException.class, () -> gestao.atualizar(admin, alunoId,
                new AtualizacaoUsuarioAdminRequest("Nome Atualizado", "11144477735", "82988888888",
                        "Rua B", null, "novo@example.com", null)));
        assertEquals("aluno@example.com", gestao.consultarPerfil(alunoId).email());
        var preservada = reservas.findById(futura).orElseThrow();
        assertEquals(StatusReserva.CONFIRMADA, preservada.getStatusReserva());
        assertEquals("Direito", preservada.getCursoNomeSnapshot());
        assertEquals("Faculdade Original", preservada.getFaculdadeNomeSnapshot());
        assertEquals("Praça", preservada.getPontoEmbarqueNomeSnapshot());

        gestao.desativar(admin, alunoId);
        gestao.desativar(admin, alunoId);
        assertThrows(AccessDeniedException.class, () -> gestao.consultarPerfil(alunoId));
        gestao.reativar(admin, alunoId);
        assertTrue(gestao.consultarPerfil(alunoId).ativo());
        assertEquals(StatusReserva.CONFIRMADA, reservas.findById(hoje).orElseThrow().getStatusReserva());
        assertTrue(eventos.findByReservaIdOrderByDataHoraEventoAscIdAsc(hoje).isEmpty());
        assertEquals(StatusReserva.CANCELADA_POR_DESATIVACAO,
                reservas.findById(futura).orElseThrow().getStatusReserva());
        var historico = eventos.findByReservaIdOrderByDataHoraEventoAscIdAsc(futura);
        assertEquals(1, historico.size());
        assertEquals(TipoEventoReserva.CANCELAMENTO_POR_DESATIVACAO, historico.getFirst().getTipoEvento());
        assertEquals(admin, historico.getFirst().getAutorId());
        assertEquals("Praça", historico.getFirst().getPontoEmbarqueNomeSnapshot());
    }

    @Test
    void apenasUmaDesativacaoCruzadaDeAdministradoresPodeVencer() throws Exception {
        var primeiro = admin("93541134780");
        var segundo = admin("98765432100");
        assertThrows(RegraNegocioException.class, () -> gestao.desativar(primeiro, primeiro));
        var prontos = new CountDownLatch(2);
        var iniciar = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var a = executor.submit(() -> tentarDesativar(primeiro, segundo, prontos, iniciar));
            var b = executor.submit(() -> tentarDesativar(segundo, primeiro, prontos, iniciar));
            boolean ambosProntos = prontos.await(5, TimeUnit.SECONDS);
            iniciar.countDown();
            assertTrue(ambosProntos);
            assertNotEquals(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
        }
        var ativo = usuarios.findAll().stream()
                .filter(u -> u.isAtivo() && u.getTipoUsuario() == TipoUsuario.ADMIN).toList();
        assertEquals(1, ativo.size());
        var inativo = ativo.getFirst().getId().equals(primeiro) ? segundo : primeiro;
        assertThrows(AccessDeniedException.class, () -> gestao.listar(inativo, PageRequest.of(0, 10)));
    }

    private boolean tentarDesativar(UUID admin, UUID alvo, CountDownLatch prontos, CountDownLatch iniciar)
            throws InterruptedException {
        prontos.countDown();
        assertTrue(iniciar.await(5, TimeUnit.SECONDS));
        try {
            gestao.desativar(admin, alvo);
            return true;
        } catch (AccessDeniedException esperado) {
            return false;
        }
    }

    private UUID admin(String cpf) {
        return usuarios.save(Usuario.builder().nome("Admin").cpf(cpf).email(cpf + "@example.com")
                .telefone("82999999999").endereco("Rua A").senha("hash-teste")
                .tipoUsuario(TipoUsuario.ADMIN).build()).getId();
    }

    private CadastroUsuarioRequest dados(String cpf, String email) {
        return new CadastroUsuarioRequest("Aluno", cpf, "82999999999", "Rua A", null, email, "Senha@2026");
    }

    private CursoOfertado oferta(String curso, String faculdade) {
        return ofertas.save(CursoOfertado.builder().curso(cursos.save(Curso.builder().nome(curso).build()))
                .faculdade(faculdades.save(Faculdade.builder().nome(faculdade).build()))
                .modalidadeEnsino(ModalidadeEnsino.PRESENCIAL).build());
    }

    private UUID reserva(UUID alunoId, PontoEmbarque ponto, CursoOfertado oferta, LocalDateTime agora, int dias) {
        return reservas.save(Reserva.builder().aluno(usuarios.getReferenceById(alunoId)).pontoEmbarque(ponto)
                .dataUtilizacao(agora.toLocalDate().plusDays(dias)).dataHoraReserva(agora)
                .pontoEmbarqueNomeSnapshot(ponto.getNome()).faculdadeIdSnapshot(oferta.getFaculdade().getId())
                .faculdadeNomeSnapshot(oferta.getFaculdade().getNome())
                .cursoNomeSnapshot(oferta.getCurso().getNome()).build()).getId();
    }
}
