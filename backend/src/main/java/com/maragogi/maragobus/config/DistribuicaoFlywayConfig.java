package com.maragogi.maragobus.config;

import org.flywaydb.core.Flyway;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "spring.flyway.enabled", havingValue = "false")
public class DistribuicaoFlywayConfig {
    @Bean
    ApplicationRunner migrarDistribuicao(DataSource dataSource) {
        // Usado apenas nos testes legados com ddl-auto=create-drop e Flyway principal desabilitado.
        return args -> Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration/distribuicao")
                .table("flyway_distribuicao_history")
                .baselineOnMigrate(true)
                .baselineVersion("0")
                .load()
                .migrate();
    }
}