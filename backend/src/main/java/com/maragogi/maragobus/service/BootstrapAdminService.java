package com.maragogi.maragobus.service;

import com.maragogi.maragobus.dto.usuario.CadastroUsuarioRequest;
import com.maragogi.maragobus.enums.TipoAcaoAuditoriaAdministrativa;
import com.maragogi.maragobus.enums.TipoUsuario;
import com.maragogi.maragobus.exception.RegraNegocioException;
import com.maragogi.maragobus.repository.UsuarioRepository;
import com.maragogi.maragobus.validation.ValidadorCpf;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class BootstrapAdminService {
    private final JdbcTemplate jdbc;
    private final UsuarioRepository usuarios;
    private final UsuarioService cadastro;
    private final AuditoriaAdministrativaService auditoria;
    private final Validator validador;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void criarPrimeiroAdmin(CadastroUsuarioRequest dados) {
        if (!validador.validate(dados).isEmpty() || !ValidadorCpf.ehValido(dados.cpf())
                || dados.nome().indexOf(0) >= 0 || dados.endereco().indexOf(0) >= 0
                || dados.email().indexOf(0) >= 0) {
            throw new RegraNegocioException("Configuracao invalida para o bootstrap do administrador.");
        }

        // Bloqueia outros bootstraps e escritas na tabela mesmo quando ainda não há usuários.
        jdbc.execute("LOCK TABLE usuarios IN SHARE ROW EXCLUSIVE MODE");
        if (usuarios.existsByTipoUsuario(TipoUsuario.ADMIN)) {
            return;
        }
        if (usuarios.existsByEmailIgnoreCase(dados.email())) {
            throw new RegraNegocioException("Ja existe uma conta com o e-mail informado no bootstrap.");
        }

        var admin = cadastro.cadastrarAdministrativo(dados, TipoUsuario.ADMIN);
        usuarios.findById(admin.id()).orElseThrow().setAlteracaoSenhaObrigatoria(true);
        auditoria.registrarAcaoSistema(TipoAcaoAuditoriaAdministrativa.BOOTSTRAP_ADMIN,
                "USUARIO", admin.id(), "Criacao inicial do administrador", null, null);
    }
}
