package com.maragogi.maragobus.integration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"server.address=127.0.0.1", "spring.flyway.enabled=true", "spring.jpa.hibernate.ddl-auto=validate"})
@Import(PostgresTestConfiguration.class)
@AutoConfigureMockMvc
@ActiveProfiles({"curso-local", "swagger-local"})
class SwaggerLocalIntegrationTest {
    @Autowired MockMvc mvc;
    @LocalServerPort int porta;

    @Test
    void geraOpenApiDosControllersComJwtEContratosPublicos() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value("MaragoBus API"))
                .andExpect(jsonPath("$.info.version").value("0.0.1-SNAPSHOT"))
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme").value("bearer"))
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.bearerFormat").value("JWT"))
                .andExpect(jsonPath("$.paths['/api/auth/login'].post.security").isEmpty())
                .andExpect(jsonPath("$.paths['/api/auth/login'].post.requestBody.content['application/json']").exists())
                .andExpect(jsonPath("$.paths['/api/auth/logout'].post.responses['204']").exists())
                .andExpect(jsonPath("$.paths['/api/cursos'].post.responses['201']").exists())
                .andExpect(jsonPath("$.paths['/api/cursos'].post.responses['201'].headers.Location").exists())
                .andExpect(jsonPath("$.paths['/api/cursos'].post.responses['201'].content['application/json'].schema").exists())
                .andExpect(jsonPath("$.paths['/api/cursos'].get.security[0].bearerAuth").isArray())
                .andExpect(jsonPath("$.paths['/api/catalogo/cursos-ofertados'].get.security[1].bearerAuth").isArray())
                .andExpect(jsonPath("$.paths['/api/reservas/historico'].get.tags", hasItem("Reservas")))
                .andExpect(jsonPath("$.paths['/api/reservas/historico'].get.parameters[*].name", hasItem("page")))
                .andExpect(jsonPath("$.paths['/api/reservas/historico'].get.parameters[*].name", hasItem("size")))
                .andExpect(jsonPath("$.paths['/actuator/health']").doesNotExist());
    }

    @Test
    void carregaInterfaceConfiguracaoERecursosSemJwt() throws Exception {
        mvc.perform(get("/swagger-ui.html"))
                .andExpect(redirectedUrl("/swagger-ui/index.html"));
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
        mvc.perform(get("/swagger-ui/swagger-ui-bundle.js")).andExpect(status().isOk());
        mvc.perform(get("/v3/api-docs/swagger-config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.url").value("/v3/api-docs"));
    }

    @Test
    void serveOpenApiEInterfacePelaPortaHttpLocal() throws Exception {
        try (var cliente = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build()) {
            var documento = obter(cliente, "/v3/api-docs");
            assertThat(documento.statusCode()).isEqualTo(200);
            assertThat(documento.body()).contains("MaragoBus API");

            var interfaceSwagger = obter(cliente, "/swagger-ui.html");
            assertThat(interfaceSwagger.statusCode()).isEqualTo(200);
            assertThat(interfaceSwagger.uri().getPath()).isEqualTo("/swagger-ui/index.html");
            assertThat(interfaceSwagger.body()).contains("swagger-ui-bundle.js");

            assertThat(obter(cliente, "/actuator/health").statusCode()).isEqualTo(200);
            assertThat(obter(cliente, "/actuator/env").statusCode()).isEqualTo(403);
            assertThat(obter(cliente, "/api/cursos").statusCode()).isEqualTo(401);
        }
    }

    @Test
    void preservaProtecaoDaApiEDoActuator() throws Exception {
        mvc.perform(get("/api/cursos"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"));
        mvc.perform(get("/api/cursos").header("Authorization", "Bearer invalido"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mvc.perform(get("/actuator")).andExpect(status().isForbidden());
        mvc.perform(get("/actuator/env")).andExpect(status().isForbidden());
        mvc.perform(get("/v3/api-docs/rota-extra")).andExpect(status().isForbidden());
    }

    private HttpResponse<String> obter(HttpClient cliente, String rota) throws Exception {
        var pedido = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + porta + rota))
                .timeout(Duration.ofSeconds(10)).build();
        return cliente.send(pedido, HttpResponse.BodyHandlers.ofString());
    }
}
