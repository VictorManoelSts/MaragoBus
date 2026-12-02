package com.maragogi.maragobus.controller;

import com.maragogi.maragobus.domain.reserva.RegrasTemporaisReserva;
import com.maragogi.maragobus.dto.distribuicao.ItemDistribuicaoResponse;
import com.maragogi.maragobus.dto.distribuicao.PublicacaoDistribuicaoResponse;
import com.maragogi.maragobus.entity.Reserva;
import com.maragogi.maragobus.entity.Usuario;
import com.maragogi.maragobus.enums.EstadoOperacionalDistribuicao;
import com.maragogi.maragobus.enums.StatusReserva;
import com.maragogi.maragobus.enums.TipoUsuario;
import com.maragogi.maragobus.repository.*;
import com.maragogi.maragobus.security.AlunoAutenticado;
import com.maragogi.maragobus.security.MotoristaAutenticado;
import com.maragogi.maragobus.service.DistribuicaoTransporteService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Contrato JSON de GET /api/alunos/distribuicao com o Service real. Os repositórios são simulados e a
 * sinalização de atualização pendente é fornecida como o PostgreSQL a calcula; o cálculo em si é
 * provado em DistribuicaoTransporteIntegrationTest.
 */
@WebMvcTest(DistribuicaoAlunoController.class)
@ActiveProfiles("curso-local")
@Import({DistribuicaoTransporteService.class, RegrasTemporaisReserva.class, DistribuicaoAlunoControllerTest.RelogioTeste.class})
class DistribuicaoAlunoControllerTest {
    private static final String ROTA = "/api/alunos/distribuicao";
    private static final ZoneId FUSO = ZoneId.of("America/Maceio");
    private static final LocalDate HOJE = LocalDate.of(2026, 10, 14);
    private static final UUID ALUNO = UUID.randomUUID();
    private static final UUID FACULDADE_A = UUID.randomUUID();
    private static final UUID FACULDADE_B = UUID.randomUUID();
    private static final UUID MOTORISTA_1 = UUID.randomUUID();
    private static final UUID MOTORISTA_2 = UUID.randomUUID();

    @Autowired private MockMvc mvc;
    @MockitoBean private DistribuicaoTransporteRepository distribuicoes;
    @MockitoBean private ItemDistribuicaoTransporteRepository itens;
    @MockitoBean private HistoricoDistribuicaoTransporteRepository historico;
    @MockitoBean private PublicacaoDistribuicaoRepository publicacoes;
    @MockitoBean private UsuarioRepository usuarios;
    @MockitoBean private FaculdadeRepository faculdades;
    @MockitoBean private DataSemFuncionamentoRepository calendario;
    @MockitoBean private ReservaRepository reservas;

    @TestConfiguration(proxyBeanMethods = false)
    static class RelogioTeste {
        @Bean
        Clock clock() {
            return Clock.fixed(LocalDateTime.of(2026, 10, 14, 12, 0).atZone(FUSO).toInstant(), FUSO);
        }
    }

    private final Usuario aluno = Usuario.builder().id(ALUNO).nome("Aluno Fictício")
            .tipoUsuario(TipoUsuario.ALUNO).build();

    @BeforeEach
    void preparar() {
        when(usuarios.findById(ALUNO)).thenReturn(Optional.of(aluno));
        when(usuarios.findById(MOTORISTA_1)).thenReturn(Optional.of(motorista(MOTORISTA_1, "Motorista Um")));
        when(usuarios.findById(MOTORISTA_2)).thenReturn(Optional.of(motorista(MOTORISTA_2, "Motorista Dois")));
        reservaConfirmadaDeHoje(FACULDADE_A);
    }

    @Test
    void antesDaPrimeiraPublicacaoInformaAusenciaSemConsultarRascunho() throws Exception {
        when(publicacoes.buscarUltima(HOJE)).thenReturn(Optional.empty());

        mvc.perform(get(ROTA).with(comoAluno(ALUNO)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dataUtilizacao").value("2026-10-14"))
                .andExpect(jsonPath("$.estadoOperacional").value("SEM_PUBLICACAO"))
                .andExpect(jsonPath("$.atualizacaoPendente").value(false))
                .andExpect(jsonPath("$.numeroVersao").value(nullValue()))
                .andExpect(jsonPath("$.atribuicaoAtual").value(nullValue()))
                .andExpect(jsonPath("$.ultimaAtribuicaoPublicada").value(nullValue()))
                .andExpect(jsonPath("$.mensagem").value("Ainda não há distribuição divulgada para hoje."));
        verifyNoInteractions(distribuicoes, itens, historico);
    }

    @Test
    void publicacaoAtualMostraSomenteMotoristaEFaculdadeDoAlunoSemDadosInternos() throws Exception {
        when(publicacoes.buscarUltima(HOJE)).thenReturn(Optional.of(publicacao(3, EstadoOperacionalDistribuicao.ATUALIZADA)));

        mvc.perform(get(ROTA).with(comoAluno(ALUNO)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estadoOperacional").value("ATUALIZADA"))
                .andExpect(jsonPath("$.atualizacaoPendente").value(false))
                .andExpect(jsonPath("$.numeroVersao").value(3))
                .andExpect(jsonPath("$.atribuicaoAtual.faculdadeNome").value("Faculdade A"))
                .andExpect(jsonPath("$.atribuicaoAtual.motoristaNome").value("Motorista Um"))
                .andExpect(jsonPath("$.atribuicaoAtual.motoristaId").doesNotExist())
                .andExpect(jsonPath("$.ultimaAtribuicaoPublicada").value(nullValue()))
                .andExpect(jsonPath("$.publicadaEm").doesNotExist())
                .andExpect(jsonPath("$.autorId").doesNotExist())
                .andExpect(jsonPath("$.autorNome").doesNotExist())
                .andExpect(jsonPath("$.atribuicoes").doesNotExist())
                .andExpect(content().string(not(containsString("Autor Publicador"))))
                .andExpect(content().string(not(containsString("Faculdade B"))))
                .andExpect(content().string(not(containsString("Motorista Dois"))))
                .andExpect(content().string(not(containsString(MOTORISTA_1.toString()))))
                .andExpect(content().string(not(containsString("2026-10-14T"))));
    }

    @Test
    void duranteReaberturaMantemUltimaPublicacaoVisivelSemLerRascunho() throws Exception {
        // Na reabertura a publicação não muda: o rascunho em edição fica fora da consulta do aluno.
        when(publicacoes.buscarUltima(HOJE)).thenReturn(Optional.of(publicacao(1, EstadoOperacionalDistribuicao.ATUALIZADA)));

        mvc.perform(get(ROTA).with(comoAluno(ALUNO)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estadoOperacional").value("ATUALIZADA"))
                .andExpect(jsonPath("$.numeroVersao").value(1))
                .andExpect(jsonPath("$.atribuicaoAtual.motoristaNome").value("Motorista Um"));
        verifyNoInteractions(distribuicoes, itens, historico);
    }

    @Test
    void alteracaoDeReservaIndicaAtualizacaoPendenteSemConfirmarOAntigoMotorista() throws Exception {
        when(publicacoes.buscarUltima(HOJE)).thenReturn(Optional.of(publicacao(1, EstadoOperacionalDistribuicao.DESATUALIZADA)));

        mvc.perform(get(ROTA).with(comoAluno(ALUNO)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estadoOperacional").value("DESATUALIZADA"))
                .andExpect(jsonPath("$.atualizacaoPendente").value(true))
                .andExpect(jsonPath("$.numeroVersao").value(1))
                .andExpect(jsonPath("$.atribuicaoAtual").value(nullValue()))
                .andExpect(jsonPath("$.ultimaAtribuicaoPublicada.motoristaNome").value("Motorista Um"))
                .andExpect(jsonPath("$.mensagem").value(containsString("atualização pendente")))
                .andExpect(content().string(not(containsString("Motorista Dois"))));
    }

    @Test
    void cancelamentoDeReservaNaoRevelaDistribuicaoDoDia() throws Exception {
        when(reservas.findByAlunoIdAndDataUtilizacaoAndStatusReserva(ALUNO, HOJE, StatusReserva.CONFIRMADA))
                .thenReturn(Optional.empty());

        mvc.perform(get(ROTA).with(comoAluno(ALUNO)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.codigo").value("RECURSO_NAO_ENCONTRADO"))
                .andExpect(content().string(not(containsString("Motorista"))));
        verifyNoInteractions(publicacoes);
    }

    @Test
    void trocaDeMotoristaPublicadaSubstituiAIndicacaoAnterior() throws Exception {
        when(publicacoes.buscarUltima(HOJE))
                .thenReturn(Optional.of(publicacao(1, EstadoOperacionalDistribuicao.ATUALIZADA, MOTORISTA_1, "Motorista Um")))
                .thenReturn(Optional.of(publicacao(2, EstadoOperacionalDistribuicao.ATUALIZADA, MOTORISTA_2, "Motorista Dois")));

        mvc.perform(get(ROTA).with(comoAluno(ALUNO)))
                .andExpect(jsonPath("$.numeroVersao").value(1))
                .andExpect(jsonPath("$.atribuicaoAtual.motoristaNome").value("Motorista Um"));
        mvc.perform(get(ROTA).with(comoAluno(ALUNO)))
                .andExpect(jsonPath("$.numeroVersao").value(2))
                .andExpect(jsonPath("$.atualizacaoPendente").value(false))
                .andExpect(jsonPath("$.atribuicaoAtual.motoristaNome").value("Motorista Dois"));
    }

    @Test
    void motoristaDesativadoNaoApareceComoResponsavelAtual() throws Exception {
        var inativo = motorista(MOTORISTA_1, "Motorista Um");
        inativo.setAtivo(false);
        when(usuarios.findById(MOTORISTA_1)).thenReturn(Optional.of(inativo));
        when(publicacoes.buscarUltima(HOJE)).thenReturn(Optional.of(publicacao(1, EstadoOperacionalDistribuicao.ATUALIZADA)));

        mvc.perform(get(ROTA).with(comoAluno(ALUNO)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.atualizacaoPendente").value(true))
                .andExpect(jsonPath("$.atribuicaoAtual").value(nullValue()));
    }

    @Test
    void faculdadeSemAtribuicaoFicaPendenteSemNenhumMotorista() throws Exception {
        reservaConfirmadaDeHoje(UUID.randomUUID());
        when(publicacoes.buscarUltima(HOJE)).thenReturn(Optional.of(publicacao(1, EstadoOperacionalDistribuicao.DESATUALIZADA)));

        mvc.perform(get(ROTA).with(comoAluno(ALUNO)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.atualizacaoPendente").value(true))
                .andExpect(jsonPath("$.atribuicaoAtual").value(nullValue()))
                .andExpect(jsonPath("$.ultimaAtribuicaoPublicada").value(nullValue()))
                .andExpect(content().string(not(containsString("Motorista Um"))))
                .andExpect(content().string(not(containsString("Motorista Dois"))));
    }

    @Test
    void titularidadeVemSomenteDaSessaoEIgnoraParametrosDaRequisicao() throws Exception {
        when(publicacoes.buscarUltima(HOJE)).thenReturn(Optional.of(publicacao(1, EstadoOperacionalDistribuicao.ATUALIZADA)));

        mvc.perform(get(ROTA).param("alunoId", UUID.randomUUID().toString())
                        .param("faculdadeId", FACULDADE_B.toString())
                        .param("data", "2026-10-15")
                        .with(comoAluno(ALUNO)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dataUtilizacao").value("2026-10-14"))
                .andExpect(jsonPath("$.atribuicaoAtual.faculdadeNome").value("Faculdade A"));
        verify(usuarios).findById(ALUNO);
        verify(reservas).findByAlunoIdAndDataUtilizacaoAndStatusReserva(ALUNO, HOJE, StatusReserva.CONFIRMADA);
        verify(publicacoes).buscarUltima(HOJE);
    }

    @Test
    void identidadeQueNaoEAlunoRecebe403SemConsultarDados() throws Exception {
        var motoristaComPapelDeAluno = authentication(UsernamePasswordAuthenticationToken.authenticated(
                new MotoristaAutenticado(MOTORISTA_1), null, List.of(new SimpleGrantedAuthority("ROLE_ALUNO"))));
        var alunoComPapelDeMotorista = authentication(UsernamePasswordAuthenticationToken.authenticated(
                new AlunoAutenticado(ALUNO), null, List.of(new SimpleGrantedAuthority("ROLE_MOTORISTA"))));

        mvc.perform(get(ROTA).with(motoristaComPapelDeAluno)).andExpect(status().isForbidden());
        mvc.perform(get(ROTA).with(alunoComPapelDeMotorista)).andExpect(status().isForbidden());
        verify(publicacoes, never()).buscarUltima(any());
        verify(reservas, never()).findByAlunoIdAndDataUtilizacaoAndStatusReserva(any(), any(), any());
    }

    private void reservaConfirmadaDeHoje(UUID faculdade) {
        when(reservas.findByAlunoIdAndDataUtilizacaoAndStatusReserva(ALUNO, HOJE, StatusReserva.CONFIRMADA))
                .thenReturn(Optional.of(Reserva.builder().aluno(aluno).dataUtilizacao(HOJE)
                        .faculdadeIdSnapshot(faculdade).build()));
    }

    private PublicacaoDistribuicaoResponse publicacao(int versao, EstadoOperacionalDistribuicao estado) {
        return publicacao(versao, estado, MOTORISTA_1, "Motorista Um");
    }

    private PublicacaoDistribuicaoResponse publicacao(int versao, EstadoOperacionalDistribuicao estado,
                                                      UUID motoristaDaFaculdadeA, String nomeDoMotoristaDaFaculdadeA) {
        UUID outro = motoristaDaFaculdadeA.equals(MOTORISTA_1) ? MOTORISTA_2 : MOTORISTA_1;
        String nomeOutro = motoristaDaFaculdadeA.equals(MOTORISTA_1) ? "Motorista Dois" : "Motorista Um";
        return new PublicacaoDistribuicaoResponse(versao, UUID.randomUUID(), "Autor Publicador",
                LocalDateTime.of(2026, 10, 14, 11, 45),
                List.of(new ItemDistribuicaoResponse(FACULDADE_A, "Faculdade A", motoristaDaFaculdadeA,
                                nomeDoMotoristaDaFaculdadeA),
                        new ItemDistribuicaoResponse(FACULDADE_B, "Faculdade B", outro, nomeOutro)),
                estado);
    }

    private static Usuario motorista(UUID id, String nome) {
        return Usuario.builder().id(id).nome(nome).tipoUsuario(TipoUsuario.MOTORISTA).build();
    }

    private static RequestPostProcessor comoAluno(UUID id) {
        return authentication(UsernamePasswordAuthenticationToken.authenticated(
                new AlunoAutenticado(id), null, List.of(new SimpleGrantedAuthority("ROLE_ALUNO"))));
    }
}
