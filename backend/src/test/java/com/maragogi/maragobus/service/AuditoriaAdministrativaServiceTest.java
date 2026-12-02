package com.maragogi.maragobus.service;

import com.maragogi.maragobus.entity.EventoAuditoriaAdministrativa;
import com.maragogi.maragobus.enums.OrigemAuditoriaAdministrativa;
import com.maragogi.maragobus.enums.TipoAcaoAuditoriaAdministrativa;
import com.maragogi.maragobus.exception.RegraNegocioException;
import com.maragogi.maragobus.repository.EventoAuditoriaAdministrativaRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuditoriaAdministrativaServiceTest {

    @Mock
    private EventoAuditoriaAdministrativaRepository repository;

    @InjectMocks
    private AuditoriaAdministrativaService service;

    @Test
    void deveRegistrarAcaoAdminComAutorEDiffMinimo() {
        UUID entidadeId = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        var evento = service.registrarAcaoAdmin(
                TipoAcaoAuditoriaAdministrativa.DESATIVACAO_USUARIO,
                "Usuario",
                entidadeId,
                adminId,
                "Solicitação administrativa de desativação",
                "ativo: true -> false",
                "corr-123"
        );

        var captor = ArgumentCaptor.forClass(EventoAuditoriaAdministrativa.class);
        verify(repository).save(captor.capture());

        assertEquals(TipoAcaoAuditoriaAdministrativa.DESATIVACAO_USUARIO, evento.getTipoAcao());
        assertEquals(OrigemAuditoriaAdministrativa.ADMIN, evento.getOrigem());
        assertEquals(adminId, evento.getAutorId());
        assertEquals("corr-123", evento.getCorrelationId());
        assertNotNull(evento.getInstante());
        assertEquals("ativo: true -> false", captor.getValue().getDiffMinimo());
    }

    @Test
    void deveRegistrarAcaoSistemaSemAutorId() {
        UUID entidadeId = UUID.randomUUID();
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        var evento = service.registrarAcaoSistema(
                TipoAcaoAuditoriaAdministrativa.ENCERRAMENTO_SUSPENSAO,
                "Suspensao",
                entidadeId,
                "Encerramento automático por término de vigência",
                "status: ATIVA -> ENCERRADA",
                null
        );

        assertEquals(OrigemAuditoriaAdministrativa.SISTEMA, evento.getOrigem());
        assertNull(evento.getAutorId());
        assertNotNull(evento.getCorrelationId());
    }

    @Test
    void deveRejeitarAcaoAdminSemAutorId() {
        assertThrows(RegraNegocioException.class, () -> service.registrarAcaoAdmin(
                TipoAcaoAuditoriaAdministrativa.PUBLICACAO_AVISO,
                "AvisoAdministrativo",
                UUID.randomUUID(),
                null,
                "Publicação de aviso",
                null,
                "corr-1"
        ));
        verifyNoInteractions(repository);
    }

    @Test
    void deveBloquearCpfCompletoNoMotivoOuDiff() {
        UUID id = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();

        assertThrows(RegraNegocioException.class, () -> service.registrarAcaoAdmin(
                TipoAcaoAuditoriaAdministrativa.DESATIVACAO_USUARIO,
                "Usuario", id, adminId,
                "Desativado usuário CPF 123.456.789-01",
                null, "corr-cpf-1"
        ));

        assertThrows(RegraNegocioException.class, () -> service.registrarAcaoAdmin(
                TipoAcaoAuditoriaAdministrativa.DESATIVACAO_USUARIO,
                "Usuario", id, adminId,
                "Desativação administrativa",
                "cpf: 12345678901", "corr-cpf-2"
        ));

        assertThrows(RegraNegocioException.class, () -> service.registrarAcaoAdmin(
                TipoAcaoAuditoriaAdministrativa.APROVACAO_SOLICITACAO_CADASTRO,
                "SolicitacaoCadastro", id, adminId,
                "Dados conferidos",
                "usuarioId=deadbeef-abcd-4abc-8abc-a12345678901; cpf: 12345678901", "corr-cpf-3"
        ));

        verifyNoInteractions(repository);
    }

    @Test
    void deveBloquearHashDeSenhaOuTokenNosCamposDeAuditoria() {
        UUID id = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();

        assertThrows(RegraNegocioException.class, () -> service.registrarAcaoAdmin(
                TipoAcaoAuditoriaAdministrativa.ATIVACAO_USUARIO,
                "Usuario", id, adminId,
                "Reativação",
                "hash=$2a$10$abcdefghijklmnopqrstuv1234567890", "corr-hash"
        ));

        assertThrows(RegraNegocioException.class, () -> service.registrarAcaoAdmin(
                TipoAcaoAuditoriaAdministrativa.ATIVACAO_USUARIO,
                "Usuario", id, adminId,
                "Bearer eyJhbGciOiJIUzI1NiJ9.payload.sig",
                null, "corr-token"
        ));

        verifyNoInteractions(repository);
    }
}
