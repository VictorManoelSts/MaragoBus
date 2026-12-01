package com.maragogi.maragobus.service;

import com.maragogi.maragobus.dto.usuario.AlteracaoSenhaRequest;
import com.maragogi.maragobus.dto.usuario.AtualizacaoUsuarioRequest;
import com.maragogi.maragobus.dto.usuario.CadastroAlunoRequest;
import com.maragogi.maragobus.dto.usuario.CadastroUsuarioRequest;
import com.maragogi.maragobus.dto.usuario.CadastroUsuarioSemSenhaRequest;
import com.maragogi.maragobus.dto.usuario.UsuarioResponse;
import com.maragogi.maragobus.entity.PerfilAluno;
import com.maragogi.maragobus.entity.Usuario;
import com.maragogi.maragobus.enums.TipoUsuario;
import com.maragogi.maragobus.exception.CpfInvalidoException;
import com.maragogi.maragobus.exception.RecursoNaoEncontradoException;
import com.maragogi.maragobus.exception.RegraNegocioException;
import com.maragogi.maragobus.repository.PerfilAlunoRepository;
import com.maragogi.maragobus.repository.UsuarioRepository;
import com.maragogi.maragobus.validation.ValidadorCpf;
import com.maragogi.maragobus.validation.ValidadorSenha;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
@Validated
public class UsuarioService {

    private final UsuarioRepository usuarioRepository;
    private final PasswordEncoder passwordEncoder;
    private final CatalogoAcademicoCadastro catalogoAcademico;
    private final PerfilAlunoRepository perfilAlunoRepository;

    public UsuarioService(
            UsuarioRepository usuarioRepository,
            PasswordEncoder passwordEncoder,
            CatalogoAcademicoCadastro catalogoAcademico,
            PerfilAlunoRepository perfilAlunoRepository
    ) {
        this.usuarioRepository = usuarioRepository;
        this.passwordEncoder = passwordEncoder;
        this.catalogoAcademico = catalogoAcademico;
        this.perfilAlunoRepository = perfilAlunoRepository;
    }

    @Transactional(readOnly = true)
    public Usuario buscarPorId(UUID id) {
        return usuarioRepository.findById(id)
                .orElseThrow(() ->
                        new RecursoNaoEncontradoException(
                                "Usuário não encontrado."
                        )
                );
    }

    @Transactional
    public UsuarioResponse cadastrarAluno(@Valid @NotNull CadastroAlunoRequest dados) {
        if (dados == null || dados.dadosPessoais() == null
                || dados.cursoOfertadoId() == null || dados.pontoEmbarquePadraoId() == null) {
            throw new RegraNegocioException("Os dados pessoais, o curso ofertado e o ponto de embarque são obrigatórios.");
        }
        if (dados.semestreAtual() == null || dados.semestreAtual() <= 0) {
            throw new RegraNegocioException("O semestre atual deve ser um número positivo.");
        }

        Usuario usuario = criarUsuario(dados.dadosPessoais(), TipoUsuario.ALUNO);
        Usuario usuarioSalvo = salvarAlunoComPerfil(
                usuario, dados.cursoOfertadoId(), dados.semestreAtual(), dados.pontoEmbarquePadraoId());
        return converterParaResponse(usuarioSalvo);
    }

    @Transactional
    public UsuarioResponse cadastrarAlunoPendenteAtivacao(
            @Valid @NotNull CadastroUsuarioSemSenhaRequest dadosPessoais,
            UUID cursoOfertadoId,
            Integer semestreAtual,
            UUID pontoEmbarquePadraoId
    ) {
        if (cursoOfertadoId == null || pontoEmbarquePadraoId == null) {
            throw new RegraNegocioException("Os dados pessoais, o curso ofertado e o ponto de embarque são obrigatórios.");
        }
        if (semestreAtual == null || semestreAtual <= 0) {
            throw new RegraNegocioException("O semestre atual deve ser um número positivo.");
        }

        Usuario usuario = criarUsuarioSemSenha(dadosPessoais, TipoUsuario.ALUNO);
        Usuario usuarioSalvo = salvarAlunoComPerfil(
                usuario, cursoOfertadoId, semestreAtual, pontoEmbarquePadraoId);
        return converterParaResponse(usuarioSalvo);
    }

    Usuario salvarAlunoComPerfil(Usuario usuario, UUID cursoOfertadoId, int semestreAtual, UUID pontoEmbarquePadraoId) {
        var cursoOfertado = catalogoAcademico.buscarOfertaAtiva(cursoOfertadoId);
        var pontoEmbarque = catalogoAcademico.buscarPontoAtivo(pontoEmbarquePadraoId);

        Usuario usuarioSalvo = usuarioRepository.save(usuario);
        if (perfilAlunoRepository.existsByUsuarioId(usuarioSalvo.getId())) {
            throw new RegraNegocioException("Já existe um perfil de aluno para este usuário.");
        }
        PerfilAluno perfil = new PerfilAluno();
        perfil.setUsuario(usuarioSalvo);
        perfil.setCursoOfertado(cursoOfertado);
        perfil.setSemestreAtual(semestreAtual);
        perfil.setPontoEmbarquePadrao(pontoEmbarque);
        perfilAlunoRepository.save(perfil);

        return usuarioSalvo;
    }

    // A autorização de quem pode chamar este fluxo será aplicada na futura camada de segurança.
    @Transactional
    public UsuarioResponse cadastrarAdministrativo(
            @Valid CadastroUsuarioRequest dados,
            TipoUsuario tipoUsuario
    ) {
        if (tipoUsuario != TipoUsuario.MOTORISTA && tipoUsuario != TipoUsuario.ADMIN) {
            throw new RegraNegocioException(
                    "O cadastro administrativo permite apenas MOTORISTA ou ADMIN."
            );
        }
        return converterParaResponse(usuarioRepository.save(criarUsuario(dados, tipoUsuario)));
    }

    @Transactional
    public UsuarioResponse cadastrarAdministrativoPendenteAtivacao(
            @Valid @NotNull CadastroUsuarioSemSenhaRequest dados,
            TipoUsuario tipoUsuario
    ) {
        if (tipoUsuario != TipoUsuario.MOTORISTA && tipoUsuario != TipoUsuario.ADMIN) {
            throw new RegraNegocioException(
                    "O cadastro administrativo permite apenas MOTORISTA ou ADMIN."
            );
        }
        return converterParaResponse(usuarioRepository.save(criarUsuarioSemSenha(dados, tipoUsuario)));
    }

    private Usuario criarUsuario(CadastroUsuarioRequest dados, TipoUsuario tipoUsuario) {
        String email = dados.email()
                .trim()
                .toLowerCase(Locale.ROOT);

        String cpf = dados.cpf();

        validarCpf(cpf);

        if (usuarioRepository.existsByEmail(email)) {
            throw new RegraNegocioException(
                    "Já existe um usuário com este e-mail."
            );
        }

        if (usuarioRepository.existsByCpf(cpf)) {
            throw new RegraNegocioException(
                    "Já existe um usuário com este CPF."
            );
        }

        ValidadorSenha.validar(dados.senha());

        Usuario usuario = new Usuario();

        usuario.setNome(dados.nome().trim());
        usuario.setCpf(cpf);
        atualizarContato(usuario, dados.telefone(), dados.endereco());
        usuario.setFoto(dados.foto());
        usuario.setEmail(email);

        usuario.setSenha(
                passwordEncoder.encode(dados.senha())
        );

        usuario.setTipoUsuario(tipoUsuario);
        usuario.setAtivo(true);

        return usuario;
    }

    private Usuario criarUsuarioSemSenha(CadastroUsuarioSemSenhaRequest dados, TipoUsuario tipoUsuario) {
        String email = dados.email()
                .trim()
                .toLowerCase(Locale.ROOT);

        String cpf = dados.cpf();

        validarCpf(cpf);

        if (usuarioRepository.existsByEmail(email)) {
            throw new RegraNegocioException(
                    "Já existe um usuário com este e-mail."
            );
        }

        if (usuarioRepository.existsByCpf(cpf)) {
            throw new RegraNegocioException(
                    "Já existe um usuário com este CPF."
            );
        }

        Usuario usuario = new Usuario();

        usuario.setNome(dados.nome().trim());
        usuario.setCpf(cpf);
        atualizarContato(usuario, dados.telefone(), dados.endereco());
        usuario.setFoto(dados.foto());
        usuario.setEmail(email);
        usuario.setSenha(null);
        usuario.setTipoUsuario(tipoUsuario);
        usuario.setAtivo(true);
        usuario.setAtivacaoPendente(true);

        return usuario;
    }

    private void validarCpf(String cpf) {
        if (!ValidadorCpf.ehValido(cpf)) {
            throw new CpfInvalidoException();
        }
    }

    void atualizarCpf(Usuario usuario, String cpf) {
        validarCpf(cpf);
        if (!usuario.getCpf().equals(cpf) && usuarioRepository.existsByCpf(cpf)) {
            throw new RegraNegocioException("Já existe um usuário com este CPF.");
        }
        usuario.setCpf(cpf);
    }

    void atualizarContato(Usuario usuario, String telefone, String endereco) {
        usuario.setTelefone(telefone);
        usuario.setEndereco(endereco.trim());
    }

    UsuarioResponse converterParaResponse(Usuario usuario) {
        return new UsuarioResponse(
                usuario.getId(),
                usuario.getNome(),
                usuario.getEmail(),
                usuario.getTelefone(),
                usuario.getTipoUsuario(),
                usuario.isAtivo()
        );
    }

    @Transactional(readOnly = true)
    public Usuario buscarPorEmail(String email) {
        return usuarioRepository.findByEmail(email)
                .orElseThrow(() ->
                        new RecursoNaoEncontradoException(
                                "Usuário não encontrado."
                        )
                );
    }

    @Transactional
    public UsuarioResponse atualizarDados(
            UUID id,
            @Valid @NotNull AtualizacaoUsuarioRequest dados
    ) {
        Usuario usuario = buscarPorId(id);

        String email = dados.email()
                .trim()
                .toLowerCase(Locale.ROOT);

        if (!usuario.getEmail().equalsIgnoreCase(email)
                && usuarioRepository.existsByEmail(email)) {

            throw new RegraNegocioException(
                    "Já existe um usuário com este e-mail."
            );
        }

        usuario.setNome(dados.nome().trim());
        atualizarContato(usuario, dados.telefone(), dados.endereco());
        usuario.setFoto(dados.foto());
        usuario.setEmail(email);

        return converterParaResponse(usuario);
    }

    @Transactional(readOnly = true)
    public List<Usuario> listarTodos() {
        return usuarioRepository.findAll();
    }

    @Transactional
    public void desativar(UUID id) {
        Usuario usuario = buscarPorId(id);
        usuario.setAtivo(false);
    }

    @Transactional
    public void reativar(UUID id) {
        Usuario usuario = buscarPorId(id);
        usuario.setAtivo(true);
    }

    @Transactional
    public void alterarSenha(
            UUID id,
            @Valid @NotNull AlteracaoSenhaRequest dados
    ) {
        Usuario usuario = buscarPorId(id);

        if (usuario.getSenha() == null || !passwordEncoder.matches(
                dados.senhaAtual(),
                usuario.getSenha()
        )) {
            throw new RegraNegocioException(
                    "A senha atual está incorreta."
            );
        }

        substituirSenha(usuario, dados.novaSenha());
    }

    void definirSenhaInicial(Usuario usuario, String novaSenha) {
        ValidadorSenha.validar(novaSenha);
        usuario.setSenha(passwordEncoder.encode(novaSenha));
    }

    void substituirSenha(Usuario usuario, String novaSenha) {
        ValidadorSenha.validar(novaSenha);

        if (usuario.getSenha() != null && passwordEncoder.matches(
                novaSenha,
                usuario.getSenha()
        )) {
            throw new RegraNegocioException(
                    "A nova senha deve ser diferente da senha atual."
            );
        }

        usuario.setSenha(
                passwordEncoder.encode(novaSenha)
        );
    }
}