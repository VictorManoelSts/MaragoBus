package com.maragogi.maragobus.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

import java.util.List;

@Configuration(proxyBeanMethods = false)
@Profile("swagger-local & (dev | curso-local) & !prod & !production")
class OpenApiConfig {
    private static final String BEARER_AUTH = "bearerAuth";

    @Bean
    OpenAPI maragobusOpenApi(@Value("${maragobus.openapi.version}") String versao) {
        return new OpenAPI()
                .info(new Info().title("MaragoBus API").version(versao)
                        .description("API de gestão do transporte estudantil de Maragogi. "
                                + "Inclui cadastros, reservas e distribuição de passageiros. "
                                + "As operações protegidas exigem JWT e a permissão correspondente."))
                .schemaRequirement(BEARER_AUTH, new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT"));
    }

    @Bean
    OpenApiCustomizer documentarAutenticacao() {
        return api -> {
            api.getPaths().values().forEach(path -> path.readOperations().forEach(operation ->
                    operation.setSecurity(List.of(new SecurityRequirement().addList(BEARER_AUTH)))));
            for (String rota : CorsConfig.POSTS_PUBLICOS) {
                var path = api.getPaths().get(rota);
                if (path != null && path.getPost() != null) {
                    path.getPost().setSecurity(List.of());
                }
            }
            var catalogo = api.getPaths().get(CorsConfig.CURSOS_PUBLICOS);
            if (catalogo != null && catalogo.getGet() != null) {
                catalogo.getGet().setSecurity(List.of(new SecurityRequirement(),
                        new SecurityRequirement().addList(BEARER_AUTH)));
            }
        };
    }

    @Bean
    @Order(2)
    SecurityFilterChain documentacaoLocal(HttpSecurity http) throws Exception {
        var matcher = PathPatternRequestMatcher.withDefaults();
        return http.securityMatchers(routes -> routes.requestMatchers(
                        matcher.matcher(HttpMethod.GET, "/swagger-ui.html"),
                        matcher.matcher(HttpMethod.GET, "/swagger-ui/**"),
                        matcher.matcher(HttpMethod.GET, "/v3/api-docs"),
                        matcher.matcher(HttpMethod.GET, "/v3/api-docs/swagger-config")))
                .logout(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(routes -> routes.anyRequest().permitAll())
                .build();
    }
}
