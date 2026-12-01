package com.maragogi.maragobus.service;

import com.maragogi.maragobus.dto.perfilaluno.AutoedicaoPerfilAlunoRequest;
import com.maragogi.maragobus.dto.usuario.*;
import com.maragogi.maragobus.entity.Usuario;
import com.maragogi.maragobus.enums.StatusReserva;
import com.maragogi.maragobus.enums.TipoUsuario;
import com.maragogi.maragobus.exception.RecursoNaoEncontradoException;
import com.maragogi.maragobus.exception.RegraNegocioException;
import com.maragogi.maragobus.repository.ReservaRepository;
import com.maragogi.maragobus.repository.UsuarioRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service
public class GestaoUsuariosService {
    private final UsuarioService usuarios;
    private final PerfilAlunoService perfis;
    private final UsuarioRepository repositorio;
    private final ReservaRepository reservas;
    private final EventoReservaService eventos;
    private final Clock clock;

    public GestaoUsuariosService(UsuarioService usuarios, PerfilAlunoService perfis,
                                 UsuarioRepository repositorio, ReservaRepository reservas,
                                 EventoReservaService eventos, Clock clock) {
        this.usuarios = usuarios;
        this.perfis = perfis;
        this.repositorio = repositorio;
        this.reservas = reservas;
        this.eventos = eventos;
        this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public UsuarioDetalheResponse cadastrar(UUID adminId, CadastroUsuarioAdminRequest dados) {
        bloquearAdministradores(adminId);
        var resposta = dados.tipoUsuario() == TipoUsuario.ALUNO
                ? usuarios.cadastrarAluno(new CadastroAlunoRequest(dados.dadosPessoais(), dados.cursoOfertadoId(),
                        dados.semestreAtual(), dados.pontoEmbarquePadraoId()))
                : usuarios.cadastrarAdministrativo(dados.dadosPessoais(), dados.tipoUsuario());
        return detalhar(usuarios.buscarPorId(resposta.id()));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public UsuarioDetalheResponse cadastrarComAtivacao(UUID adminId, CadastroUsuarioComAtivacaoRequest dados) {
        bloquearAdministradores(adminId);
        var resposta = dados.tipoUsuario() == TipoUsuario.ALUNO
                ? usuarios.cadastrarAlunoPendenteAtivacao(dados.dadosPessoais(), dados.cursoOfertadoId(),
                dados.semestreAtual(), dados.pontoEmbarquePadraoId())
                : usuarios.cadastrarAdministrativoPendenteAtivacao(dados.dadosPessoais(), dados.tipoUsuario());
        return detalhar(usuarios.buscarPorId(resposta.id()));
    }

    @Transactional(readOnly = true)
    public Page<UsuarioResponse> listar(UUID adminId, Pageable pagina) {
        exigirAtivo(repositorio.findById(adminId).orElse(null), TipoUsuario.ADMIN);
        return repositorio.findAll(pagina).map(usuarios::converterParaResponse);
    }

    @Transactional(readOnly = true)
    public UsuarioDetalheResponse consultar(UUID adminId, UUID id) {
        exigirAtivo(repositorio.findById(adminId).orElse(null), TipoUsuario.ADMIN);
        return detalhar(usuarios.buscarPorId(id));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public UsuarioDetalheResponse atualizar(UUID adminId, UUID id, AtualizacaoUsuarioAdminRequest dados) {
        bloquearAdministradores(adminId);
        var usuario = bloquearUsuario(id);
        if (dados.email() != null && !usuario.getEmail().equalsIgnoreCase(dados.email().strip())) {
            throw new RegraNegocioException("A alteração de e-mail exige verificação do novo endereço.");
        }
        if (dados.perfilAluno() != null) {
            if (usuario.getTipoUsuario() != TipoUsuario.ALUNO) {
                throw new RegraNegocioException("Somente alunos possuem perfil acadêmico.");
            }
            perfis.atualizarDados(id, dados.perfilAluno());
        }
        usuarios.atualizarCpf(usuario, dados.cpf());
        usuarios.atualizarDados(id, new AtualizacaoUsuarioRequest(dados.nome(), dados.telefone(),
                dados.endereco(), dados.foto(), usuario.getEmail()));
        return detalhar(usuario);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void desativar(UUID adminId, UUID id) {
        var administradores = bloquearAdministradores(adminId);
        if (id.equals(adminId)) {
            throw new RegraNegocioException("O administrador não pode desativar a própria conta.");
        }
        var usuario = bloquearUsuario(id);
        if (!usuario.isAtivo()) {
            return;
        }
        if (usuario.getTipoUsuario() == TipoUsuario.ADMIN
                && administradores.stream().filter(Usuario::isAtivo).count() <= 1) {
            throw new RegraNegocioException("O último administrador ativo não pode ser desativado.");
        }

        usuarios.desativar(id);
        if (usuario.getTipoUsuario() == TipoUsuario.ALUNO) {
            var autor = administradores.stream().filter(admin -> admin.getId().equals(adminId)).findFirst().orElseThrow();
            var agora = LocalDateTime.now(clock);
            for (var reserva : reservas.findByAlunoIdAndStatusReservaAndDataUtilizacaoAfterOrderById(
                    id, StatusReserva.CONFIRMADA, agora.toLocalDate())) {
                reserva.setStatusReserva(StatusReserva.CANCELADA_POR_DESATIVACAO);
                reserva.setDataHoraCancelamento(agora);
                eventos.registrarCancelamentoPorDesativacao(reserva, autor, agora);
            }
        }
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void reativar(UUID adminId, UUID id) {
        bloquearAdministradores(adminId);
        bloquearUsuario(id);
        usuarios.reativar(id);
    }

    @Transactional(readOnly = true)
    public UsuarioDetalheResponse consultarPerfil(UUID alunoId) {
        var aluno = repositorio.findById(alunoId).orElse(null);
        exigirAtivo(aluno, TipoUsuario.ALUNO);
        return detalhar(aluno);
    }

    @Transactional
    public UsuarioDetalheResponse atualizarPerfil(UUID alunoId, AutoedicaoPerfilAlunoRequest dados) {
        var aluno = repositorio.findByIdParaCriarReserva(alunoId).orElse(null);
        exigirAtivo(aluno, TipoUsuario.ALUNO);
        perfis.atualizarPontoPadrao(alunoId, dados.pontoEmbarquePadraoId());
        usuarios.atualizarContato(aluno, dados.telefone(), dados.endereco());
        return detalhar(aluno);
    }

    private List<Usuario> bloquearAdministradores(UUID adminId) {
        // Ordem única de bloqueio nas mutações administrativas, inclusive para administradores inativos.
        var administradores = repositorio.bloquearPorTipoOrdenado(TipoUsuario.ADMIN);
        var autor = administradores.stream().filter(admin -> admin.getId().equals(adminId)).findFirst().orElse(null);
        exigirAtivo(autor, TipoUsuario.ADMIN);
        return administradores;
    }

    private Usuario bloquearUsuario(UUID id) {
        return repositorio.findByIdParaCriarReserva(id)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Usuário não encontrado."));
    }

    private void exigirAtivo(Usuario usuario, TipoUsuario tipo) {
        if (usuario == null || !usuario.podeAutenticar() || usuario.getTipoUsuario() != tipo) {
            throw new AccessDeniedException("Usuário ativo com o papel exigido não encontrado.");
        }
    }

    private UsuarioDetalheResponse detalhar(Usuario usuario) {
        var perfil = usuario.getTipoUsuario() == TipoUsuario.ALUNO
                ? perfis.buscarPorUsuarioId(usuario.getId()) : null;
        return new UsuarioDetalheResponse(usuario.getId(), usuario.getNome(), usuario.getCpf(),
                usuario.getEmail(), usuario.getTelefone(), usuario.getEndereco(), usuario.getFoto(),
                usuario.getTipoUsuario(), usuario.isAtivo(), perfil);
    }
}
