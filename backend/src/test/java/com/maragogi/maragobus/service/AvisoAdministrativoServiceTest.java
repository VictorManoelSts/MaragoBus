package com.maragogi.maragobus.service;

import com.maragogi.maragobus.dto.aviso.*;
import com.maragogi.maragobus.entity.*;
import com.maragogi.maragobus.enums.EscopoAviso;
import com.maragogi.maragobus.enums.TipoUsuario;
import com.maragogi.maragobus.exception.RecursoNaoEncontradoException;
import com.maragogi.maragobus.exception.RegraNegocioException;
import com.maragogi.maragobus.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AvisoAdministrativoServiceTest {

    @Mock
    private AvisoAdministrativoRepository avisos;
    @Mock
    private HistoricoVersaoAvisoAdministrativoRepository historicoVersoes;
    @Mock
    private LeituraAvisoAlunoRepository leituras;
    @Mock
    private UsuarioRepository usuarios;
    @Mock
    private PerfilAlunoRepository perfis;
    @Mock
    private FaculdadeRepository faculdades;

    private static final ZoneId FUSO = ZoneId.of("America/Maceio");
    private final Clock clockFixo = Clock.fixed(Instant.parse("2026-11-29T20:00:00Z"), ZoneOffset.UTC);
    private final Clock clockServico = clockFixo.withZone(FUSO);

    private AvisoAdministrativoService service;

    @BeforeEach
    void setUp() {
        service = new AvisoAdministrativoService(
                avisos,
                historicoVersoes,
                leituras,
                usuarios,
                perfis,
                faculdades,
                clockFixo
        );
    }

    @Test
    void deveRejeitarAvisoGeralComFaculdadeDestino() {
        UUID adminId = UUID.randomUUID();
        when(usuarios.findById(adminId)).thenReturn(Optional.of(usuarioAtivo(adminId, TipoUsuario.ADMIN)));

        CriacaoAvisoAdministrativoRequest req = new CriacaoAvisoAdministrativoRequest(
                "Aviso geral",
                "Conteudo geral",
                EscopoAviso.GERAL,
                UUID.randomUUID(),
                null
        );

        assertThrows(RegraNegocioException.class, () -> service.publicar(adminId, req));
        verify(avisos, never()).saveAndFlush(any());
    }

    @Test
    void deveRejeitarAvisoPorFaculdadeSemFaculdadeDestino() {
        UUID adminId = UUID.randomUUID();
        when(usuarios.findById(adminId)).thenReturn(Optional.of(usuarioAtivo(adminId, TipoUsuario.ADMIN)));

        CriacaoAvisoAdministrativoRequest req = new CriacaoAvisoAdministrativoRequest(
                "Aviso de faculdade",
                "Conteudo especifico",
                EscopoAviso.POR_FACULDADE,
                null,
                null
        );

        assertThrows(RegraNegocioException.class, () -> service.publicar(adminId, req));
        verify(avisos, never()).saveAndFlush(any());
    }

    @Test
    void deveRejeitarExpiracaoNoPassadoAoPublicar() {
        UUID adminId = UUID.randomUUID();
        when(usuarios.findById(adminId)).thenReturn(Optional.of(usuarioAtivo(adminId, TipoUsuario.ADMIN)));

        LocalDateTime passado = LocalDateTime.now(clockServico).minusMinutes(1);
        CriacaoAvisoAdministrativoRequest req = new CriacaoAvisoAdministrativoRequest(
                "Aviso expirado",
                "Conteudo",
                EscopoAviso.GERAL,
                null,
                passado
        );

        assertThrows(RegraNegocioException.class, () -> service.publicar(adminId, req));
        verify(avisos, never()).saveAndFlush(any());
    }

    @Test
    void deveEditarAvisoRegistrandoNovaVersaoEPreservandoLeituraExistente() {
        UUID adminId = UUID.randomUUID();
        UUID avisoId = UUID.randomUUID();
        Usuario admin = usuarioAtivo(adminId, TipoUsuario.ADMIN);

        AvisoAdministrativo aviso = AvisoAdministrativo.builder()
                .id(avisoId)
                .titulo("Titulo original")
                .conteudo("Conteudo original")
                .escopo(EscopoAviso.GERAL)
                .administradorResponsavel(admin)
                .dataHoraPublicacao(LocalDateTime.now(clockServico).minusHours(2))
                .arquivado(false)
                .build();

        when(usuarios.findById(adminId)).thenReturn(Optional.of(admin));
        when(avisos.findByIdComDetalhes(avisoId)).thenReturn(Optional.of(aviso));
        when(avisos.saveAndFlush(any(AvisoAdministrativo.class))).thenAnswer(inv -> inv.getArgument(0));
        when(historicoVersoes.countByAvisoId(avisoId)).thenReturn(1L);

        LocalDateTime expiracaoFutura = LocalDateTime.now(clockServico).plusDays(3);
        EdicaoAvisoAdministrativoRequest edicao = new EdicaoAvisoAdministrativoRequest(
                "Titulo atualizado",
                "Conteudo atualizado",
                EscopoAviso.GERAL,
                null,
                expiracaoFutura
        );

        AvisoAdministrativoResponse resp = service.editar(adminId, avisoId, edicao);

        assertEquals("Titulo atualizado", resp.titulo());
        assertEquals("Conteudo atualizado", resp.conteudo());
        assertEquals(expiracaoFutura, resp.dataHoraExpiracao());
        verify(historicoVersoes).saveAndFlush(any(HistoricoVersaoAvisoAdministrativo.class));
        verify(leituras, never()).delete(any());
        verify(leituras, never()).deleteAll(any());
    }

    @Test
    void deveBloqueiarMarcarComoLidoQuandoAvisoEstiverExpirado() {
        UUID alunoId = UUID.randomUUID();
        UUID faculdadeId = UUID.randomUUID();
        UUID avisoId = UUID.randomUUID();

        Usuario aluno = usuarioAtivo(alunoId, TipoUsuario.ALUNO);
        Faculdade faculdade = Faculdade.builder().id(faculdadeId).nome("Faculdade").ativo(true).build();
        Curso curso = Curso.builder().id(UUID.randomUUID()).nome("ADS").ativo(true).build();
        CursoOfertado oferta = CursoOfertado.builder()
                .id(UUID.randomUUID())
                .curso(curso)
                .faculdade(faculdade)
                .ativo(true)
                .build();
        PerfilAluno perfil = PerfilAluno.builder().usuario(aluno).cursoOfertado(oferta).build();

        AvisoAdministrativo expirado = AvisoAdministrativo.builder()
                .id(avisoId)
                .titulo("Aviso vencido")
                .conteudo("Ja expirou")
                .escopo(EscopoAviso.GERAL)
                .administradorResponsavel(usuarioAtivo(UUID.randomUUID(), TipoUsuario.ADMIN))
                .dataHoraPublicacao(LocalDateTime.now(clockServico).minusDays(2))
                .dataHoraExpiracao(LocalDateTime.now(clockServico).minusSeconds(1))
                .arquivado(false)
                .build();

        when(usuarios.findById(alunoId)).thenReturn(Optional.of(aluno));
        when(perfis.findByUsuarioId(alunoId)).thenReturn(Optional.of(perfil));
        when(avisos.findByIdComDetalhes(avisoId)).thenReturn(Optional.of(expirado));

        assertThrows(RegraNegocioException.class, () -> service.marcarComoLido(alunoId, avisoId));
        verify(leituras, never()).saveAndFlush(any());
    }

    @Test
    void deveLancarNotFoundAoArquivarAvisoInexistente() {
        UUID adminId = UUID.randomUUID();
        UUID avisoId = UUID.randomUUID();
        when(usuarios.findById(adminId)).thenReturn(Optional.of(usuarioAtivo(adminId, TipoUsuario.ADMIN)));
        when(avisos.findByIdComDetalhes(avisoId)).thenReturn(Optional.empty());

        assertThrows(RecursoNaoEncontradoException.class, () -> service.arquivar(adminId, avisoId));
    }

    private Usuario usuarioAtivo(UUID id, TipoUsuario tipo) {
        return Usuario.builder()
                .id(id)
                .nome("Usuário Teste")
                .email(tipo.name().toLowerCase() + "@teste.edu.br")
                .tipoUsuario(tipo)
                .ativo(true)
                .build();
    }
}