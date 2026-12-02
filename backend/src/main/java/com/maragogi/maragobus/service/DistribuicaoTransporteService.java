package com.maragogi.maragobus.service;

import com.maragogi.maragobus.domain.reserva.RegrasTemporaisReserva;
import com.maragogi.maragobus.dto.distribuicao.*;
import com.maragogi.maragobus.entity.*;
import com.maragogi.maragobus.enums.AcaoAuditoriaDistribuicao;
import com.maragogi.maragobus.enums.EstadoOperacionalDistribuicao;
import com.maragogi.maragobus.enums.StatusDistribuicaoTransporte;
import com.maragogi.maragobus.enums.StatusReserva;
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
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.*;

@Service
@Validated
public class DistribuicaoTransporteService {
    private static final ZoneId FUSO = ZoneId.of("America/Maceio");
    private static final LocalTime INICIO_JANELA_OPERACIONAL = LocalTime.of(11, 0);
    private static final int TAMANHO_PADRAO = 10;
    private static final int TAMANHO_MAXIMO = 50;
    static final String MENSAGEM_SEM_PUBLICACAO = "Ainda não há distribuição divulgada para hoje.";
    static final String MENSAGEM_ATUALIZADA =
            "Motorista indicado para a sua faculdade. A indicação é informativa e não garante o transporte.";
    static final String MENSAGEM_ATUALIZACAO_PENDENTE =
            "A distribuição está com atualização pendente. A última indicação publicada não confirma o motorista "
                    + "responsável hoje; consulte novamente mais tarde.";

    private final DistribuicaoTransporteRepository distribuicoes;
    private final ItemDistribuicaoTransporteRepository itensRepository;
    private final HistoricoDistribuicaoTransporteRepository historicoRepository;
    private final PublicacaoDistribuicaoRepository publicacoes;
    private final UsuarioRepository usuarios;
    private final FaculdadeRepository faculdades;
    private final DataSemFuncionamentoRepository datasSemFuncionamento;
    private final ReservaRepository reservas;
    private final RegrasTemporaisReserva regrasTemporaisReserva;
    private final Clock clock;

    public DistribuicaoTransporteService(
            DistribuicaoTransporteRepository distribuicoes,
            ItemDistribuicaoTransporteRepository itensRepository,
            HistoricoDistribuicaoTransporteRepository historicoRepository,
            PublicacaoDistribuicaoRepository publicacoes,
            UsuarioRepository usuarios,
            FaculdadeRepository faculdades,
            DataSemFuncionamentoRepository datasSemFuncionamento,
            ReservaRepository reservas,
            RegrasTemporaisReserva regrasTemporaisReserva,
            Clock clock) {
        this.distribuicoes = distribuicoes;
        this.itensRepository = itensRepository;
        this.historicoRepository = historicoRepository;
        this.publicacoes = publicacoes;
        this.usuarios = usuarios;
        this.faculdades = faculdades;
        this.datasSemFuncionamento = datasSemFuncionamento;
        this.reservas = reservas;
        this.regrasTemporaisReserva = regrasTemporaisReserva;
        this.clock = clock.withZone(FUSO);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public DistribuicaoTransporteResponse salvarRascunho(
            @NotNull(message = "O motorista editor é obrigatório.") UUID motoristaEditorId,
            @NotNull(message = "Os dados da distribuição são obrigatórios.") @Valid SalvarDistribuicaoRequest dados) {
        Usuario editor = validarMotoristaAtivo(motoristaEditorId, "Somente motoristas podem gerenciar a distribuição.");
        LocalDateTime agora = LocalDateTime.now(clock);
        LocalDate data = dados.dataUtilizacao();

        validarDataEJanelaOperacional(data, agora);
        List<ParFaculdadeMotorista> paresValidados = validarItens(dados.itens());

        Optional<DistribuicaoTransporte> existenteOpt = distribuicoes.findByDataUtilizacaoComLock(data);
        DistribuicaoTransporte distribuicao;
        AcaoAuditoriaDistribuicao acao;
        var anteriores = new HashMap<UUID, UUID>();
        boolean reaberta = false;

        if (existenteOpt.isEmpty()) {
            if (dados.versaoEsperada() != null) {
                throw new RegraNegocioException("A distribuição ainda não existe para a data informada.");
            }
            bloquearMotoristas(editor, paresValidados.stream().map(ParFaculdadeMotorista::motorista).toList());
            agora = LocalDateTime.now(clock);
            validarJanelaOperacional(data, agora);
            try {
                distribuicao = distribuicoes.saveAndFlush(DistribuicaoTransporte.builder()
                        .dataUtilizacao(data)
                        .status(StatusDistribuicaoTransporte.RASCUNHO)
                        .numeroRevisao(1)
                        .ultimoEditor(editor)
                        .dataHoraUltimaEdicao(agora)
                        .build());
            } catch (DataIntegrityViolationException e) {
                throw new RegraNegocioException("Conflito ao criar a distribuição. Recarregue os dados antes de salvar.");
            }
            acao = AcaoAuditoriaDistribuicao.CRIACAO;
        } else {
            distribuicao = existenteOpt.get();
            if (dados.versaoEsperada() == null || !dados.versaoEsperada().equals(distribuicao.getVersao())) {
                throw new RegraNegocioException(
                        "Conflito de versão: a distribuição foi alterada por outro motorista. Recarregue os dados antes de salvar.");
            }
            bloquearMotoristas(editor, paresValidados.stream().map(ParFaculdadeMotorista::motorista).toList());
            agora = LocalDateTime.now(clock);
            validarJanelaOperacional(data, agora);
            reaberta = distribuicao.getStatus() == StatusDistribuicaoTransporte.PUBLICADA;
            for (var item : itensRepository.findByDistribuicaoIdOrdenado(distribuicao.getId())) {
                anteriores.put(item.getFaculdade().getId(), item.getMotorista().getId());
            }
            atualizarRascunho(distribuicao, editor, agora);
            itensRepository.deleteByDistribuicaoId(distribuicao.getId());
            distribuicao = distribuicoes.saveAndFlush(distribuicao);
            acao = AcaoAuditoriaDistribuicao.EDICAO;
        }

        List<ItemDistribuicaoTransporte> novosItens = new ArrayList<>();
        for (ParFaculdadeMotorista par : paresValidados) {
            novosItens.add(ItemDistribuicaoTransporte.builder()
                    .distribuicao(distribuicao)
                    .faculdade(par.faculdade())
                    .motorista(par.motorista())
                    .build());
        }
        itensRepository.saveAllAndFlush(novosItens);

        String resumo = acao == AcaoAuditoriaDistribuicao.CRIACAO
                ? "Criação do rascunho com " + novosItens.size() + " atribuição(ões)."
                : "Edição do rascunho com " + novosItens.size() + " atribuição(ões).";

        if (reaberta) {
            auditar(distribuicao, AcaoAuditoriaDistribuicao.REABERTURA, editor, agora, "Reabertura para edição.");
        }
        auditar(distribuicao, acao, editor, agora, resumo);
        for (var item : novosItens) {
            UUID anterior = anteriores.get(item.getFaculdade().getId());
            if (anterior != null && !anterior.equals(item.getMotorista().getId())) {
                auditar(distribuicao, AcaoAuditoriaDistribuicao.TRANSFERENCIA, editor, agora,
                        "Faculdade " + item.getFaculdade().getId() + ": motorista " + anterior
                                + " → " + item.getMotorista().getId() + ".");
            }
        }

        List<ItemDistribuicaoTransporte> itensOrdenados = itensRepository.findByDistribuicaoIdOrdenado(distribuicao.getId());
        return mapearDistribuicao(distribuicao, itensOrdenados);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public DistribuicaoTransporteResponse publicar(
            @NotNull(message = "O motorista publicador é obrigatório.") UUID motoristaPublicadorId,
            @NotNull(message = "Os dados de publicação são obrigatórios.") @Valid PublicarDistribuicaoRequest dados) {
        Usuario publicador = validarMotoristaAtivo(motoristaPublicadorId, "Somente motoristas podem publicar a distribuição.");
        LocalDateTime agora = LocalDateTime.now(clock);
        LocalDate data = dados.dataUtilizacao();

        validarDataEJanelaOperacional(data, agora);

        DistribuicaoTransporte distribuicao = distribuicoes.findByDataUtilizacaoComLock(data)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Distribuição não encontrada para a data informada."));

        if (!dados.versaoEsperada().equals(distribuicao.getVersao())) {
            throw new RegraNegocioException(
                    "Conflito de versão: a distribuição foi alterada por outro motorista. Recarregue os dados antes de publicar.");
        }

        List<ItemDistribuicaoTransporte> itens = itensRepository.findByDistribuicaoIdOrdenado(distribuicao.getId());
        bloquearMotoristas(publicador, itens.stream().map(ItemDistribuicaoTransporte::getMotorista).toList());
        var cobertura = publicacoes.consultarCobertura(data);

        Set<UUID> faculdadesCobertas = new HashSet<>();
        for (ItemDistribuicaoTransporte item : itens) {
            faculdadesCobertas.add(item.getFaculdade().getId());
        }

        if (cobertura.reservaSemFaculdade()) {
            throw new RegraNegocioException("Inconsistência: reserva confirmada sem vínculo acadêmico com faculdade.");
        }
        if (!faculdadesCobertas.containsAll(cobertura.faculdades())) {
            throw new RegraNegocioException(
                    "Todas as faculdades com reservas confirmadas devem estar cobertas antes da publicação.");
        }

        agora = LocalDateTime.now(clock);
        validarJanelaOperacional(data, agora);
        distribuicao.setStatus(StatusDistribuicaoTransporte.PUBLICADA);
        distribuicao.setNumeroRevisao(distribuicao.getNumeroRevisao() + 1);
        distribuicao.setUltimoEditor(publicador);
        distribuicao.setDataHoraUltimaEdicao(agora);
        distribuicao.setPublicadoPor(publicador);
        distribuicao.setDataHoraPublicacao(agora);
        distribuicao = distribuicoes.saveAndFlush(distribuicao);

        publicacoes.registrar(distribuicao.getId(), publicador.getId(), publicador.getNome(), agora,
                cobertura.revisaoOperacional());
        auditar(distribuicao, AcaoAuditoriaDistribuicao.PUBLICACAO, publicador, agora,
                "Publicação da distribuição com " + itens.size() + " atribuição(ões).");

        return mapearDistribuicao(distribuicao, itens);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public DistribuicaoTransporteResponse reabrir(@NotNull UUID motoristaId,
                                                  @NotNull @Valid PublicarDistribuicaoRequest dados) {
        Usuario editor = validarMotoristaAtivo(motoristaId, "Somente motoristas podem reabrir a distribuição.");
        LocalDateTime agora = LocalDateTime.now(clock);
        validarDataEJanelaOperacional(dados.dataUtilizacao(), agora);
        var distribuicao = distribuicoes.findByDataUtilizacaoComLock(dados.dataUtilizacao())
                .orElseThrow(() -> new RecursoNaoEncontradoException("Distribuição não encontrada para a data informada."));
        if (!dados.versaoEsperada().equals(distribuicao.getVersao())) {
            throw new RegraNegocioException("Conflito de versão: recarregue os dados antes de reabrir.");
        }
        if (distribuicao.getStatus() != StatusDistribuicaoTransporte.PUBLICADA) {
            throw new RegraNegocioException("A distribuição já está em rascunho.");
        }
        bloquearMotoristas(editor, List.of());
        agora = LocalDateTime.now(clock);
        validarJanelaOperacional(dados.dataUtilizacao(), agora);
        atualizarRascunho(distribuicao, editor, agora);
        distribuicoes.saveAndFlush(distribuicao);
        auditar(distribuicao, AcaoAuditoriaDistribuicao.REABERTURA, editor, agora, "Reabertura da distribuição.");
        return mapearDistribuicao(distribuicao, itensRepository.findByDistribuicaoIdOrdenado(distribuicao.getId()));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public DistribuicaoTransporteResponse consultarPorData(
            @NotNull(message = "O motorista é obrigatório.") UUID motoristaId,
            @NotNull(message = "A data de utilização é obrigatória.") LocalDate dataUtilizacao) {
        validarConsultaOperacional(motoristaId);
        DistribuicaoTransporte distribuicao = distribuicoes.findByDataUtilizacao(dataUtilizacao)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Distribuição não encontrada para a data informada."));
        List<ItemDistribuicaoTransporte> itens = itensRepository.findByDistribuicaoIdOrdenado(distribuicao.getId());
        return mapearDistribuicao(distribuicao, itens);
    }

    /**
     * Consulta do ALUNO titular à última publicação do dia. A data vem do relógio do servidor e a faculdade
     * do snapshot da reserva confirmada de hoje; nada disso é aceito do chamador. Não cria nem altera dados.
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public DistribuicaoAlunoResponse consultarParaAluno(
            @NotNull(message = "O aluno é obrigatório.") UUID alunoId) {
        Usuario aluno = usuarios.findById(alunoId)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Usuário não encontrado."));
        if (aluno.getTipoUsuario() != TipoUsuario.ALUNO) {
            throw new RegraNegocioException("Somente alunos podem consultar a distribuição publicada.");
        }
        if (!aluno.podeAutenticar()) {
            throw new RegraNegocioException("O aluno está inativo.");
        }
        LocalDate hoje = LocalDate.now(clock);
        Reserva reserva = reservas
                .findByAlunoIdAndDataUtilizacaoAndStatusReserva(alunoId, hoje, StatusReserva.CONFIRMADA)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Não há reserva confirmada para hoje."));
        return montarRespostaAluno(hoje, reserva.getFaculdadeIdSnapshot());
    }

    @Transactional(readOnly = true)
    public Page<HistoricoDistribuicaoResponse> consultarHistorico(
            @NotNull(message = "O motorista é obrigatório.") UUID motoristaId,
            @NotNull(message = "A data de utilização é obrigatória.") LocalDate dataUtilizacao,
            int pagina,
            Integer tamanho) {
        int limite = tamanho == null ? TAMANHO_PADRAO : tamanho;
        if (pagina < 0 || limite < 1 || limite > TAMANHO_MAXIMO) {
            throw new RegraNegocioException("Parâmetros de paginação inválidos.");
        }
        validarConsultaOperacional(motoristaId);
        DistribuicaoTransporte distribuicao = distribuicoes.findByDataUtilizacao(dataUtilizacao)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Distribuição não encontrada para a data informada."));

        return historicoRepository.findByDistribuicaoId(distribuicao.getId(), PageRequest.of(pagina, limite))
                .map(h -> new HistoricoDistribuicaoResponse(
                        h.getId(),
                        h.getNumeroRevisao(),
                        h.getAcao(),
                        h.getMotoristaResponsavel().getId(),
                        h.getMotoristaResponsavel().getNome(),
                        h.getDataHora(),
                        h.getResumoAlteracao()
                ));
    }

    private DistribuicaoAlunoResponse montarRespostaAluno(LocalDate data, UUID faculdadeId) {
        var ultima = publicacoes.buscarUltima(data);
        if (ultima.isEmpty()) {
            return new DistribuicaoAlunoResponse(data, EstadoOperacionalDistribuicao.SEM_PUBLICACAO, false,
                    null, null, null, MENSAGEM_SEM_PUBLICACAO);
        }
        var publicacao = ultima.get();
        Optional<ItemDistribuicaoResponse> item = faculdadeId == null ? Optional.empty()
                : publicacao.atribuicoes().stream().filter(i -> faculdadeId.equals(i.faculdadeId())).findFirst();
        var atribuicao = item.map(i -> new AtribuicaoAlunoResponse(i.faculdadeNome(), i.motoristaNome()));

        // A publicação só vale como indicação atual se a revisão operacional não mudou, a faculdade
        // da reserva consta do snapshot e o motorista segue elegível agora (cobre perdas de elegibilidade
        // que o gatilho de revisão não observa, como bloqueio ou habilitação).
        boolean atual = publicacao.estadoOperacional() == EstadoOperacionalDistribuicao.ATUALIZADA
                && item.isPresent() && motoristaElegivel(item.get().motoristaId());
        if (atual) {
            return new DistribuicaoAlunoResponse(data, EstadoOperacionalDistribuicao.ATUALIZADA, false,
                    publicacao.numeroVersao(), atribuicao.orElseThrow(), null, MENSAGEM_ATUALIZADA);
        }
        return new DistribuicaoAlunoResponse(data, EstadoOperacionalDistribuicao.DESATUALIZADA, true,
                publicacao.numeroVersao(), null, atribuicao.orElse(null), MENSAGEM_ATUALIZACAO_PENDENTE);
    }

    private boolean motoristaElegivel(UUID motoristaId) {
        return motoristaId != null && usuarios.findById(motoristaId)
                .filter(m -> m.getTipoUsuario() == TipoUsuario.MOTORISTA && m.podeAutenticar())
                .isPresent();
    }

    private void auditar(DistribuicaoTransporte distribuicao, AcaoAuditoriaDistribuicao acao,
                         Usuario editor, LocalDateTime agora, String resumo) {
        historicoRepository.save(HistoricoDistribuicaoTransporte.builder()
                .distribuicao(distribuicao)
                .numeroRevisao(distribuicao.getNumeroRevisao())
                .acao(acao)
                .motoristaResponsavel(editor)
                .dataHora(agora)
                .resumoAlteracao(resumo)
                .build());
    }

    private void atualizarRascunho(DistribuicaoTransporte distribuicao, Usuario editor, LocalDateTime agora) {
        distribuicao.setStatus(StatusDistribuicaoTransporte.RASCUNHO);
        distribuicao.setNumeroRevisao(distribuicao.getNumeroRevisao() + 1);
        distribuicao.setUltimoEditor(editor);
        distribuicao.setDataHoraUltimaEdicao(agora);
    }

    private void bloquearMotoristas(Usuario editor, List<Usuario> atribuidos) {
        Set<UUID> ids = new HashSet<>();
        ids.add(editor.getId());
        atribuidos.forEach(motorista -> ids.add(motorista.getId()));
        if (!publicacoes.bloquearMotoristasAtivos(ids)) {
            throw new RegraNegocioException("O editor e todos os motoristas atribuídos devem estar ativos.");
        }
    }

    private void validarConsultaOperacional(UUID usuarioId) {
        Usuario usuario = usuarios.findById(usuarioId)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Usuário não encontrado."));
        if (!usuario.podeAutenticar()
                || (usuario.getTipoUsuario() != TipoUsuario.ADMIN && usuario.getTipoUsuario() != TipoUsuario.MOTORISTA)) {
            throw new RegraNegocioException("Somente usuários ativos com perfil de administrador ou motorista podem consultar a distribuição.");
        }
    }

    private Usuario validarMotoristaAtivo(UUID motoristaId, String mensagemTipo) {
        Usuario motorista = usuarios.findById(motoristaId)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Usuário não encontrado."));
        if (motorista.getTipoUsuario() != TipoUsuario.MOTORISTA) {
            throw new RegraNegocioException(mensagemTipo);
        }
        if (!motorista.podeAutenticar()) {
            throw new RegraNegocioException("O motorista está inativo.");
        }
        return motorista;
    }

    private void validarDataEJanelaOperacional(LocalDate data, LocalDateTime agora) {
        validarJanelaOperacional(data, agora);
        datasSemFuncionamento.bloquearCalendarioParaLeitura();
        if (!regrasTemporaisReserva.ehDiaTransporte(data) || datasSemFuncionamento.existsByDataAndEstado(data, com.maragogi.maragobus.enums.EstadoDataSemFuncionamento.ATIVA)) {
            throw new RegraNegocioException("Não há funcionamento do transporte na data informada.");
        }
    }

    private void validarJanelaOperacional(LocalDate data, LocalDateTime agora) {
        if (!data.equals(agora.toLocalDate()) || agora.toLocalTime().isBefore(INICIO_JANELA_OPERACIONAL)) {
            throw new RegraNegocioException("A distribuição pode ser alterada das 11h até a meia-noite do dia de transporte.");
        }
    }

    private List<ParFaculdadeMotorista> validarItens(List<ItemDistribuicaoRequest> itens) {
        Set<UUID> faculdadesVistas = new HashSet<>();
        List<ParFaculdadeMotorista> resultado = new ArrayList<>();

        for (ItemDistribuicaoRequest item : itens) {
            if (!faculdadesVistas.add(item.faculdadeId())) {
                throw new RegraNegocioException("Não é permitido atribuir a mesma faculdade mais de uma vez na distribuição.");
            }
            Faculdade faculdade = faculdades.findById(item.faculdadeId())
                    .orElseThrow(() -> new RecursoNaoEncontradoException("Faculdade não encontrada."));
            Usuario motorista = validarMotoristaAtivo(
                    item.motoristaId(), "Apenas motoristas podem ser atribuídos na distribuição.");
            resultado.add(new ParFaculdadeMotorista(faculdade, motorista));
        }
        return resultado;
    }

    private DistribuicaoTransporteResponse mapearDistribuicao(
            DistribuicaoTransporte d, List<ItemDistribuicaoTransporte> itens) {
        List<ItemDistribuicaoResponse> itensResp = itens.stream()
                .map(i -> new ItemDistribuicaoResponse(
                        i.getFaculdade().getId(),
                        i.getFaculdade().getNome(),
                        i.getMotorista().getId(),
                        i.getMotorista().getNome()))
                .toList();

        var ultima = publicacoes.buscarUltima(d.getDataUtilizacao()).orElse(null);
        var status = d.getStatus() == StatusDistribuicaoTransporte.PUBLICADA && ultima != null
                && ultima.estadoOperacional() == EstadoOperacionalDistribuicao.DESATUALIZADA
                ? StatusDistribuicaoTransporte.DESATUALIZADA : d.getStatus();
        return new DistribuicaoTransporteResponse(
                d.getId(),
                d.getDataUtilizacao(),
                status,
                d.getVersao(),
                d.getNumeroRevisao(),
                d.getUltimoEditor().getId(),
                d.getUltimoEditor().getNome(),
                d.getDataHoraUltimaEdicao(),
                d.getPublicadoPor() == null ? null : d.getPublicadoPor().getId(),
                d.getPublicadoPor() == null ? null : d.getPublicadoPor().getNome(),
                d.getDataHoraPublicacao(),
                itensResp,
                ultima
        );
    }

    private record ParFaculdadeMotorista(Faculdade faculdade, Usuario motorista) {}
}
