package com.maragogi.maragobus.config;

import com.maragogi.maragobus.security.AutenticacaoService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.authorization.AuthorizationManagers;
import org.springframework.security.authorization.AuthenticatedAuthorizationManager;
import org.springframework.security.authorization.AuthorityAuthorizationManager;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.servlet.HandlerExceptionResolver;

@Configuration
@EnableConfigurationProperties(CorsProperties.class)
public class CorsConfig {

    static final String[] POSTS_PUBLICOS = {
            "/api/auth/login", "/api/auth/refresh", "/api/solicitacoes-cadastro",
            "/api/solicitacoes-cadastro/verificar-email", "/api/solicitacoes-cadastro/reemitir-verificacao",
            "/api/auth/recuperacao-senha", "/api/auth/recuperacao-senha/confirmacao",
            "/api/auth/verificacao-email/confirmacao", "/api/auth/alteracao-email/confirmacao",
            "/api/auth/ativacao/confirmacao"
    };
    static final String CURSOS_PUBLICOS = "/api/catalogo/cursos-ofertados";

    private final CorsProperties corsProperties;

    public CorsConfig(CorsProperties corsProperties) {
        this.corsProperties = corsProperties;
    }

    @Bean
    @Order(1)
    public SecurityFilterChain apiSecurity(HttpSecurity http,
            @Qualifier("corsConfigurationSource") CorsConfigurationSource corsConfigurationSource,
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver erros,
            ObjectProvider<JwtDecoder> decoder, ObjectProvider<AutenticacaoService> autenticacao) throws Exception {
        AuthenticationEntryPoint naoAutenticado = (request, response, ex) -> {
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
            erros.resolveException(request, response, null, ex);
        };
        AccessDeniedHandler acessoNegado = (request, response, ex) ->
                erros.resolveException(request, response, null, ex);
        var refresh = PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/auth/refresh");
        var bearer = new DefaultBearerTokenResolver();

        return http.securityMatcher("/api/**")
                .cors(cors -> cors.configurationSource(corsConfigurationSource))
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .exceptionHandling(errors -> errors.authenticationEntryPoint(naoAutenticado)
                        .accessDeniedHandler(acessoNegado))
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(HttpMethod.POST, POSTS_PUBLICOS).permitAll()
                        .requestMatchers(HttpMethod.GET, CURSOS_PUBLICOS)
                        .access(AuthorizationManagers.anyOf(AuthenticatedAuthorizationManager.anonymous(),
                                AuthorityAuthorizationManager.hasRole("ALUNO")))
                        .requestMatchers(HttpMethod.GET, "/api/catalogo/pontos-embarque").hasRole("ALUNO")
                        .requestMatchers(HttpMethod.POST, "/api/auth/verificacao-email", "/api/auth/alteracao-email")
                        .hasAnyRole("ADMIN", "ALUNO", "MOTORISTA")
                        .requestMatchers(HttpMethod.POST, "/api/auth/alterar-senha")
                        .hasAuthority(AutenticacaoService.TROCA_SENHA_OBRIGATORIA)
                        .requestMatchers(HttpMethod.GET, "/api/auth/session")
                        .hasAnyAuthority("ROLE_ADMIN", "ROLE_ALUNO", "ROLE_MOTORISTA",
                                AutenticacaoService.TROCA_SENHA_OBRIGATORIA)
                        .requestMatchers(HttpMethod.POST, "/api/auth/logout").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/auth/logout-all")
                        .hasAnyRole("ADMIN", "ALUNO", "MOTORISTA")
                        .requestMatchers("/api/alunos/me/perfil", "/api/alunos/distribuicao", "/api/reservas", "/api/reservas/**",
                                "/api/avisos/aluno", "/api/avisos/*/leitura").hasRole("ALUNO")
                        .requestMatchers("/api/motorista/**").hasRole("MOTORISTA")
                        .requestMatchers(HttpMethod.GET, "/api/admin/distribuicoes/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/solicitacoes-advertencia").hasRole("MOTORISTA")
                        .requestMatchers("/api/usuarios/**", "/api/cursos/**", "/api/cursos-ofertados/**",
                                "/api/faculdades/**", "/api/pontos-embarque/**", "/api/datas-sem-funcionamento/**",
                                "/api/avisos/**", "/api/suspensoes/**", "/api/solicitacoes-cadastro/**",
                                "/api/solicitacoes-advertencia/**").hasRole("ADMIN")
                        .anyRequest().denyAll())
                .oauth2ResourceServer(oauth -> oauth.authenticationEntryPoint(naoAutenticado)
                        .accessDeniedHandler(acessoNegado)
                        .bearerTokenResolver(request -> refresh.matches(request) ? null : bearer.resolve(request))
                        .jwt(jwt -> jwt.decoder(token -> decoder.getObject().decode(token))
                                .jwtAuthenticationConverter(token -> autenticacao.getObject().autenticar(token))))
                .build();
    }

    @Bean
    public SecurityFilterChain demaisRotas(HttpSecurity http,
            @Qualifier("corsConfigurationSource") CorsConfigurationSource corsConfigurationSource) throws Exception {
        return http.cors(cors -> cors.configurationSource(corsConfigurationSource))
                .logout(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
                        .anyRequest().denyAll())
                .build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(corsProperties.getAllowedOrigins());
        config.setAllowedMethods(corsProperties.getAllowedMethods());
        config.setAllowedHeaders(corsProperties.getAllowedHeaders());
        config.setExposedHeaders(corsProperties.getExposedHeaders());
        config.setAllowCredentials(corsProperties.isAllowCredentials());
        config.setMaxAge(corsProperties.getMaxAgeSeconds());

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}
