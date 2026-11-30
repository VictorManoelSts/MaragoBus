package com.maragogi.maragobus.config;

import com.maragogi.maragobus.dto.usuario.CadastroUsuarioRequest;
import com.maragogi.maragobus.service.BootstrapAdminService;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = BootstrapAdminRunner.PREFIXO + "ENABLED", havingValue = "true")
public class BootstrapAdminRunner implements ApplicationRunner {
    static final String PREFIXO = "MARAGOBUS_BOOTSTRAP_ADMIN_";

    private final Environment ambiente;
    private final BootstrapAdminService bootstrap;

    public BootstrapAdminRunner(Environment ambiente, BootstrapAdminService bootstrap) {
        this.ambiente = ambiente;
        this.bootstrap = bootstrap;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            String cpf = texto("CPF");
            if (cpf != null && cpf.matches("[0-9]{3}\\.[0-9]{3}\\.[0-9]{3}-[0-9]{2}")) {
                cpf = cpf.replace(".", "").replace("-", "");
            }
            bootstrap.criarPrimeiroAdmin(new CadastroUsuarioRequest(
                    texto("NAME"), cpf, texto("PHONE"), texto("ADDRESS"), null,
                    texto("EMAIL"), ambiente.getProperty(PREFIXO + "PASSWORD")));
        } catch (RuntimeException e) {
            // Erros de configuração, validação e persistência podem carregar valores fornecidos.
            throw new IllegalStateException(
                    "Bootstrap do administrador falhou. Verifique a configuração, conflitos de cadastro e o banco.");
        }
    }

    private String texto(String campo) {
        String valor = ambiente.getProperty(PREFIXO + campo);
        return valor == null ? null : valor.strip();
    }
}
