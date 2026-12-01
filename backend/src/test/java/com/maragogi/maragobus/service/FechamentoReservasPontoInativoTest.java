package com.maragogi.maragobus.service;

import com.maragogi.maragobus.domain.reserva.RegrasTemporaisReserva;
import com.maragogi.maragobus.enums.StatusReserva;
import com.maragogi.maragobus.repository.ReservaRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ExtendWith(MockitoExtension.class)
class FechamentoReservasPontoInativoTest {
    @Mock ReservaRepository reservas;
    @Mock ReservaService reservaService;

    @Test
    void naoDeveConsultarCandidatasAntesDoCorte() {
        fechamento(LocalDateTime.parse("2026-10-14T10:59:59")).executar();
        verifyNoInteractions(reservas, reservaService);
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void deveProcessarCandidatasAPartirDoCorteMesmoSeUmaFalhar(CapturedOutput logs) {
        var agora = LocalDateTime.parse("2026-10-14T11:00:00");
        var primeira = candidata();
        var segunda = candidata();
        UUID primeiroAluno = primeira.getAlunoId();
        UUID primeiraReserva = primeira.getReservaId();
        UUID segundoAluno = segunda.getAlunoId();
        UUID segundaReserva = segunda.getReservaId();
        when(reservas.buscarParaFechamentoPorPontoInativo(agora.toLocalDate(), StatusReserva.CONFIRMADA))
                .thenReturn(List.of(primeira, segunda));
        doThrow(new IllegalStateException("Falha na gravação: pessoa@example.test"))
                .when(reservaService).cancelarPorPontoInativo(primeiroAluno, primeiraReserva);

        fechamento(agora).executar();

        var ordem = inOrder(reservaService);
        ordem.verify(reservaService).cancelarPorPontoInativo(primeiroAluno, primeiraReserva);
        ordem.verify(reservaService).cancelarPorPontoInativo(segundoAluno, segundaReserva);
        assertTrue(logs.getAll().contains("IllegalStateException"));
        assertFalse(logs.getAll().contains(primeiraReserva.toString()));
        assertFalse(logs.getAll().contains(primeiroAluno.toString()));
        assertFalse(logs.getAll().contains("pessoa@example.test"));
    }


    @Test
    void deveReconciliarCandidatasPendentesDeDataAnteriorAposCorte() {
        var agora = LocalDateTime.parse("2026-10-15T11:00:00");
        var pendenteOntem = candidata();
        UUID alunoOntem = pendenteOntem.getAlunoId();
        UUID reservaOntem = pendenteOntem.getReservaId();
        when(reservas.buscarParaFechamentoPorPontoInativo(agora.toLocalDate(), StatusReserva.CONFIRMADA))
                .thenReturn(List.of(pendenteOntem));

        fechamento(agora).executar();

        verify(reservaService).cancelarPorPontoInativo(alunoOntem, reservaOntem);
    }
    private ReservaRepository.CandidataFechamento candidata() {
        var candidata = mock(ReservaRepository.CandidataFechamento.class);
        when(candidata.getAlunoId()).thenReturn(UUID.randomUUID());
        when(candidata.getReservaId()).thenReturn(UUID.randomUUID());
        return candidata;
    }

    private FechamentoReservasPontoInativo fechamento(LocalDateTime agora) {
        var fuso = ZoneId.of("America/Maceio");
        var clock = Clock.fixed(agora.atZone(fuso).toInstant(), fuso);
        return new FechamentoReservasPontoInativo(reservas, reservaService, new RegrasTemporaisReserva(clock), clock);
    }
}
