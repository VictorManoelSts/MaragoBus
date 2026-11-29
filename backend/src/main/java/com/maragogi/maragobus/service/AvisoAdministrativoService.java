package com.maragogi.maragobus.service;

import com.maragogi.maragobus.dto.aviso.*;
import com.maragogi.maragobus.entity.*;
import com.maragogi.maragobus.enums.EscopoAviso;
import com.maragogi.maragobus.enums.TipoUsuario;
import com.maragogi.maragobus.exception.RecursoNaoEncontradoException;
import com.maragogi.maragobus.exception.RegraNegocioException;
import com.maragogi.maragobus.repository.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@Validated
public class AvisoAdministrativoService {
    private static final ZoneId FUSO = ZoneId.of("America/Maceio");
    private static final int TAMANHO_PADRAO = 10;
    private static final int TAMANHO_MAXIMO = 50;

    private final AvisoAdministrativoRepository avisos;
    private final HistoricoVersaoAvisoAdministrativoRepository historicoVersoes;
    private final LeituraAvisoAlunoRepository leituras;
    private final UsuarioRepository usuarios;
    private final PerfilAlunoRepository perfis;
    private final FaculdadeRepository faculdades;
    private final Clock clock;

    public AvisoAdministrativoService(
            AvisoAdministrativoRepository avisos,
            HistoricoVersaoAvisoAdministrativoRepository historicoVersoes,
            LeituraAvisoAlunoRepository leituras,
            UsuarioRepository usuarios,
            PerfilAlunoRepository perfis,
            FaculdadeRepository faculdades,
            Clock clock) {
        this.avisos = avisos;
        this.historicoVersoes = historicoVersoes;
        this.leituras = leituras;
        this.usuarios = usuarios;
        this.perfis = perfis;
        this.faculdades = faculdades;
        this.clock = clock.withZone(FUSO);
    }

    @Transactional
    public AvisoAdministrativoResponse publicar(
            @NotNull(message = "O administrador é obrigatório.") UUID adminId,
            @NotNull(message = "Os dados do aviso são obrigatórios.") @Valid CriacaoAvisoAdministrativoRequest dados) {
        Usuario admin = validarUsuarioAtivo(adminId, TipoUsuario.ADMIN,
                "Somente administradores podem publicar avisos.");

        LocalDateTime agora = LocalDateTime.now(clock);
        validarExpiracao(dados.dataHoraExpiracao(), agora);
        Faculdade faculdadeDestino = resolverFaculdadeDestino(dados.escopo(), dados.faculdadeDestinoId());

        AvisoAdministrativo aviso = avisos.saveAndFlush(AvisoAdministrativo.builder()
                .titulo(dados.titulo().trim())
                .conteudo(dados.conteudo().trim())
                .escopo(dados.escopo())
                .faculdadeDestino(faculdadeDestino)
                .administradorResponsavel(admin)
                .dataHoraPublicacao(agora)
                .dataHoraExpiracao(dados.dataHoraExpiracao())
                .arquivado(false)
                .build());

        registrarVersaoHistorico(aviso, admin, agora);

        return mapearParaAdmin(aviso);
    }

    @Transactional
    public AvisoAdministrativoResponse editar(
            @NotNull(message = "O administrador é obrigatório.") UUID adminId,
            @NotNull(message = "O aviso é obrigatório.") UUID avisoId,
            @NotNull(message = "Os dados da edição são obrigatórios.") @Valid EdicaoAvisoAdministrativoRequest dados) {
        Usuario admin = validarUsuarioAtivo(adminId, TipoUsuario.ADMIN,
                "Somente administradores podem editar avisos.");

        AvisoAdministrativo aviso = avisos.findByIdComDetalhes(avisoId)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Aviso não encontrado."));

        if (aviso.isArquivado()) {
            throw new RegraNegocioException("Não é possível editar um aviso arquivado.");
        }

        LocalDateTime agora = LocalDateTime.now(clock);
        validarExpiracao(dados.dataHoraExpiracao(), agora);
        Faculdade faculdadeDestino = resolverFaculdadeDestino(dados.escopo(), dados.faculdadeDestinoId());

        // Preserva todas as leituras já registradas anteriormente sem apagar ou alterar.
        aviso.setTitulo(dados.titulo().trim());
        aviso.setConteudo(dados.conteudo().trim());
        aviso.setEscopo(dados.escopo());
        aviso.setFaculdadeDestino(faculdadeDestino);
        aviso.setDataHoraExpiracao(dados.dataHoraExpiracao());

        AvisoAdministrativo atualizado = avisos.saveAndFlush(aviso);
        registrarVersaoHistorico(atualizado, admin, agora);

        return mapearParaAdmin(atualizado);
    }

    @Transactional(readOnly = true)
    public List<HistoricoVersaoAvisoResponse> consultarHistorico(
            @NotNull(message = "O administrador é obrigatório.") UUID adminId,
            @NotNull(message = "O aviso é obrigatório.") UUID avisoId) {
        validarUsuarioAtivo(adminId, TipoUsuario.ADMIN,
                "Somente administradores podem consultar o histórico de versões.");

        if (!avisos.existsById(avisoId)) {
            throw new RecursoNaoEncontradoException("Aviso não encontrado.");
        }

        return historicoVersoes.findByAvisoIdOrderByNumeroVersaoAsc(avisoId).stream()
                .map(this::mapearHistorico)
                .toList();
    }

    @Transactional
    public AvisoAdministrativoResponse arquivar(
            @NotNull(message = "O administrador é obrigatório.") UUID adminId,
            @NotNull(message = "O aviso é obrigatório.") UUID avisoId) {
        Usuario admin = validarUsuarioAtivo(adminId, TipoUsuario.ADMIN,
                "Somente administradores podem arquivar avisos.");

        AvisoAdministrativo aviso = avisos.findByIdComDetalhes(avisoId)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Aviso não encontrado."));

        if (aviso.isArquivado()) {
            throw new RegraNegocioException("O aviso já está arquivado.");
        }

        aviso.setArquivado(true);
        aviso.setDataHoraArquivamento(LocalDateTime.now(clock));
        aviso.setArquivadoPor(admin);

        return mapearParaAdmin(avisos.saveAndFlush(aviso));
    }

    @Transactional(readOnly = true)
    public Page<AvisoAdministrativoResponse> consultarParaAdministracao(
            @NotNull(message = "O administrador é obrigatório.") UUID adminId,
            boolean incluirArquivados,
            int pagina,
            Integer tamanho) {
        int limite = validarPaginacao(pagina, tamanho);
        validarUsuarioAtivo(adminId, TipoUsuario.ADMIN,
                "Somente administradores podem consultar a gestão de avisos.");

        return avisos.findParaAdministracao(incluirArquivados, PageRequest.of(pagina, limite))
                .map(this::mapearParaAdmin);
    }

    @Transactional(readOnly = true)
    public Page<AvisoAlunoResponse> consultarParaAluno(
            @NotNull(message = "O aluno é obrigatório.") UUID alunoId,
            int pagina,
            Integer tamanho) {
        int limite = validarPaginacao(pagina, tamanho);
        validarUsuarioAtivo(alunoId, TipoUsuario.ALUNO,
                "Somente alunos podem consultar avisos segmentados.");
        UUID faculdadeAlunoId = obterFaculdadeDoAluno(alunoId);
        LocalDateTime agora = LocalDateTime.now(clock);

        Page<AvisoAdministrativo> paginaAvisos = avisos.findVisiveisParaFaculdade(
                faculdadeAlunoId, agora, PageRequest.of(pagina, limite));

        List<UUID> ids = paginaAvisos.getContent().stream().map(AvisoAdministrativo::getId).toList();
        Map<UUID, LocalDateTime> leiturasPorAviso = ids.isEmpty()
                ? Map.of()
                : leituras.findByAlunoIdAndAvisoIdIn(alunoId, ids).stream()
                .collect(Collectors.toMap(l -> l.getAviso().getId(), LeituraAvisoAluno::getDataHoraLeitura));

        return paginaAvisos.map(a -> mapearParaAluno(a, leiturasPorAviso.get(a.getId())));
    }

    @Transactional
    public AvisoAlunoResponse marcarComoLido(
            @NotNull(message = "O aluno é obrigatório.") UUID alunoId,
            @NotNull(message = "O aviso é obrigatório.") UUID avisoId) {
        Usuario aluno = validarUsuarioAtivo(alunoId, TipoUsuario.ALUNO,
                "Somente alunos podem marcar avisos como lidos.");
        UUID faculdadeAlunoId = obterFaculdadeDoAluno(alunoId);

        AvisoAdministrativo aviso = avisos.findByIdComDetalhes(avisoId)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Aviso não encontrado."));

        LocalDateTime agora = LocalDateTime.now(clock);
        if (aviso.isArquivado()) {
            throw new RegraNegocioException("Não é possível marcar como lido um aviso arquivado.");
        }
        if (aviso.getDataHoraExpiracao() != null && !aviso.getDataHoraExpiracao().isAfter(agora)) {
            throw new RegraNegocioException("Não é possível marcar como lido um aviso expirado.");
        }
        if (aviso.getEscopo() == EscopoAviso.POR_FACULDADE
                && (aviso.getFaculdadeDestino() == null || !faculdadeAlunoId.equals(aviso.getFaculdadeDestino().getId()))) {
            throw new RegraNegocioException("O aviso não está disponível para a faculdade do aluno.");
        }

        LeituraAvisoAluno leitura = leituras.findByAvisoIdAndAlunoId(avisoId, alunoId)
                .orElseGet(() -> {
                    try {
                        return leituras.saveAndFlush(LeituraAvisoAluno.builder()
                                .aviso(aviso)
                                .aluno(aluno)
                                .dataHoraLeitura(agora)
                                .build());
                    } catch (DataIntegrityViolationException concorrencia) {
                        return leituras.findByAvisoIdAndAlunoId(avisoId, alunoId)
                                .orElseThrow(() -> concorrencia);
                    }
                });

        return mapearParaAluno(aviso, leitura.getDataHoraLeitura());
    }

    private void registrarVersaoHistorico(AvisoAdministrativo aviso, Usuario autor, LocalDateTime instante) {
        int proximaVersao = (int) historicoVersoes.countByAvisoId(aviso.getId()) + 1;
        historicoVersoes.saveAndFlush(HistoricoVersaoAvisoAdministrativo.builder()
                .aviso(aviso)
                .numeroVersao(proximaVersao)
                .titulo(aviso.getTitulo())
                .conteudo(aviso.getConteudo())
                .escopo(aviso.getEscopo())
                .faculdadeDestino(aviso.getFaculdadeDestino())
                .dataHoraExpiracao(aviso.getDataHoraExpiracao())
                .alteradoPor(autor)
                .dataHoraAlteracao(instante)
                .build());
    }

    private Faculdade resolverFaculdadeDestino(EscopoAviso escopo, UUID faculdadeDestinoId) {
        if (escopo == EscopoAviso.GERAL) {
            if (faculdadeDestinoId != null) {
                throw new RegraNegocioException("Avisos gerais não devem informar faculdade de destino.");
            }
            return null;
        }
        if (faculdadeDestinoId == null) {
            throw new RegraNegocioException("A faculdade de destino é obrigatória para avisos por faculdade.");
        }
        return faculdades.findById(faculdadeDestinoId)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Faculdade não encontrada."));
    }

    private void validarExpiracao(LocalDateTime dataHoraExpiracao, LocalDateTime agora) {
        if (dataHoraExpiracao != null && !dataHoraExpiracao.isAfter(agora)) {
            throw new RegraNegocioException("A data/hora de expiração deve ser futura.");
        }
    }

    private Usuario validarUsuarioAtivo(UUID usuarioId, TipoUsuario tipoEsperado, String mensagemTipo) {
        Usuario usuario = usuarios.findById(usuarioId)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Usuário não encontrado."));
        if (usuario.getTipoUsuario() != tipoEsperado) {
            throw new RegraNegocioException(mensagemTipo);
        }
        if (!usuario.isAtivo()) {
            throw new RegraNegocioException("O usuário está inativo.");
        }
        return usuario;
    }

    private UUID obterFaculdadeDoAluno(UUID alunoId) {
        PerfilAluno perfil = perfis.findByUsuarioId(alunoId)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Perfil acadêmico do aluno não encontrado."));
        if (perfil.getCursoOfertado() == null || perfil.getCursoOfertado().getFaculdade() == null) {
            throw new RegraNegocioException("O aluno não possui vínculo acadêmico com faculdade.");
        }
        return perfil.getCursoOfertado().getFaculdade().getId();
    }

    private int validarPaginacao(int pagina, Integer tamanho) {
        int limite = tamanho == null ? TAMANHO_PADRAO : tamanho;
        if (pagina < 0 || limite < 1 || limite > TAMANHO_MAXIMO) {
            throw new RegraNegocioException("Parâmetros de paginação inválidos.");
        }
        return limite;
    }

    private AvisoAdministrativoResponse mapearParaAdmin(AvisoAdministrativo a) {
        return new AvisoAdministrativoResponse(
                a.getId(),
                a.getTitulo(),
                a.getConteudo(),
                a.getEscopo(),
                a.getFaculdadeDestino() == null ? null : a.getFaculdadeDestino().getId(),
                a.getFaculdadeDestino() == null ? null : a.getFaculdadeDestino().getNome(),
                a.getAdministradorResponsavel().getId(),
                a.getAdministradorResponsavel().getNome(),
                a.getDataHoraPublicacao(),
                a.getDataHoraExpiracao(),
                a.isArquivado(),
                a.getDataHoraArquivamento(),
                a.getArquivadoPor() == null ? null : a.getArquivadoPor().getId(),
                a.getArquivadoPor() == null ? null : a.getArquivadoPor().getNome()
        );
    }

    private AvisoAlunoResponse mapearParaAluno(AvisoAdministrativo a, LocalDateTime dataHoraLeitura) {
        return new AvisoAlunoResponse(
                a.getId(),
                a.getTitulo(),
                a.getConteudo(),
                a.getEscopo(),
                a.getFaculdadeDestino() == null ? null : a.getFaculdadeDestino().getId(),
                a.getFaculdadeDestino() == null ? null : a.getFaculdadeDestino().getNome(),
                a.getDataHoraPublicacao(),
                a.getDataHoraExpiracao(),
                dataHoraLeitura != null,
                dataHoraLeitura
        );
    }

    private HistoricoVersaoAvisoResponse mapearHistorico(HistoricoVersaoAvisoAdministrativo h) {
        return new HistoricoVersaoAvisoResponse(
                h.getId(),
                h.getAviso().getId(),
                h.getNumeroVersao(),
                h.getTitulo(),
                h.getConteudo(),
                h.getEscopo(),
                h.getFaculdadeDestino() == null ? null : h.getFaculdadeDestino().getId(),
                h.getFaculdadeDestino() == null ? null : h.getFaculdadeDestino().getNome(),
                h.getDataHoraExpiracao(),
                h.getAlteradoPor().getId(),
                h.getAlteradoPor().getNome(),
                h.getDataHoraAlteracao()
        );
    }
}