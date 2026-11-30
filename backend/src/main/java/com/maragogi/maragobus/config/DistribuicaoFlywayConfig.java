package com.maragogi.maragobus.config;

import org.flywaydb.core.Flyway;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

@Configuration(proxyBeanMethods = false)
public class DistribuicaoFlywayConfig {
    @Bean
    ApplicationRunner migrarDistribuicao(DataSource dataSource) {
        // O esquema existente é provisionado pelo Hibernate antes dos ApplicationRunners.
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
