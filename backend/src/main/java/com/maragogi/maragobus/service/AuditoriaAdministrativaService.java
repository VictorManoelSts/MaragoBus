package com.maragogi.maragobus.service;

import com.maragogi.maragobus.entity.EventoAuditoriaAdministrativa;
import com.maragogi.maragobus.enums.OrigemAuditoriaAdministrativa;
import com.maragogi.maragobus.enums.TipoAcaoAuditoriaAdministrativa;
import com.maragogi.maragobus.exception.RegraNegocioException;
import com.maragogi.maragobus.repository.EventoAuditoriaAdministrativaRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class AuditoriaAdministrativaService {

    private static final Pattern PADRAO_CPF_FORMATADO = Pattern.compile("\\b\\d{3}\\.\\d{3}\\.\\d{3}-\\d{2}\\b");
    private static final Pattern PADRAO_CPF_NUMERICO = Pattern.compile("(?<!\\d)\\d{11}(?!\\d)");
    private static final Pattern PADRAO_UUID = Pattern.compile(
            "(?i)\\b[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}\\b");
    private static final Pattern PADRAO_HASH_BCRYPT = Pattern.compile("\\$2[aby]\\$\\d{2}\\$[./A-Za-z0-9]{20,}");
    private static final Pattern PADRAO_SEGREDO = Pattern.compile(
            "(?i)(bearer\\s+[a-z0-9._-]+|\"?(senha|password|token|secret)\"?\\s*[:=])");

    private final EventoAuditoriaAdministrativaRepository repository;

    @Transactional(propagation = Propagation.MANDATORY)
    public EventoAuditoriaAdministrativa registrarAcaoAdmin(
            TipoAcaoAuditoriaAdministrativa tipoAcao,
            String entidadeTipo,
            UUID entidadeId,
            UUID autorId,
            String motivo,
            String diffMinimo,
            String correlationId) {
        return registrar(tipoAcao, entidadeTipo, entidadeId, autorId,
                OrigemAuditoriaAdministrativa.ADMIN, motivo, diffMinimo, correlationId);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public EventoAuditoriaAdministrativa registrarAcaoSistema(
            TipoAcaoAuditoriaAdministrativa tipoAcao,
            String entidadeTipo,
            UUID entidadeId,
            String motivo,
            String diffMinimo,
            String correlationId) {
        return registrar(tipoAcao, entidadeTipo, entidadeId, null,
                OrigemAuditoriaAdministrativa.SISTEMA, motivo, diffMinimo, correlationId);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public EventoAuditoriaAdministrativa registrar(
            TipoAcaoAuditoriaAdministrativa tipoAcao,
            String entidadeTipo,
            UUID entidadeId,
            UUID autorId,
            OrigemAuditoriaAdministrativa origem,
            String motivo,
            String diffMinimo,
            String correlationId) {
        if (tipoAcao == null) {
            throw new RegraNegocioException("Tipo de ação de auditoria é obrigatório.");
        }
        if (entidadeTipo == null || entidadeTipo.isBlank()) {
            throw new RegraNegocioException("Tipo de entidade auditada é obrigatório.");
        }
        if (entidadeId == null) {
            throw new RegraNegocioException("Identificador da entidade auditada é obrigatório.");
        }
        if (origem == null) {
            throw new RegraNegocioException("Origem da auditoria é obrigatória.");
        }
        if (origem == OrigemAuditoriaAdministrativa.ADMIN && autorId == null) {
            throw new RegraNegocioException("Ação administrativa exige autorId.");
        }
        if (origem == OrigemAuditoriaAdministrativa.SISTEMA && autorId != null) {
            throw new RegraNegocioException("Ação de origem SISTEMA não deve informar autorId.");
        }
        if (motivo == null || motivo.isBlank()) {
            throw new RegraNegocioException("Motivo da ação administrativa é obrigatório.");
        }

        validarAusenciaDadosSensiveis(motivo, "motivo");
        validarAusenciaDadosSensiveis(diffMinimo, "diffMinimo");

        String corrId = (correlationId != null && !correlationId.isBlank())
                ? correlationId.trim()
                : UUID.randomUUID().toString();
        if (corrId.length() > 64) {
            corrId = corrId.substring(0, 64);
        }

        var evento = EventoAuditoriaAdministrativa.builder()
                .tipoAcao(tipoAcao)
                .entidadeTipo(entidadeTipo.trim())
                .entidadeId(entidadeId)
                .autorId(autorId)
                .origem(origem)
                .instante(Instant.now())
                .motivo(motivo.trim())
                .diffMinimo(diffMinimo != null && !diffMinimo.isBlank() ? diffMinimo.trim() : null)
                .correlationId(corrId)
                .build();

        return repository.save(evento);
    }

    private void validarAusenciaDadosSensiveis(String texto, String campo) {
        if (texto == null || texto.isBlank()) {
            return;
        }
        // Um UUID pode conter uma sequência de 11 dígitos no último bloco.
        String textoSemUuids = PADRAO_UUID.matcher(texto).replaceAll(" ");
        if (PADRAO_CPF_FORMATADO.matcher(texto).find() || PADRAO_CPF_NUMERICO.matcher(textoSemUuids).find()) {
            throw new RegraNegocioException("Auditoria não pode conter CPF completo no campo " + campo + ".");
        }
        if (PADRAO_HASH_BCRYPT.matcher(texto).find() || PADRAO_SEGREDO.matcher(texto).find()) {
            throw new RegraNegocioException("Auditoria não pode conter senhas, hashes ou tokens no campo " + campo + ".");
        }
    }
}
