package ru.itmo.highload_ml.registry.security;

import java.time.Duration;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.http.*;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.server.resource.authentication.*;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;
import org.springframework.security.web.server.savedrequest.NoOpServerRequestCache;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

@Configuration(proxyBeanMethods = false)
@org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity
public class SecurityConfig {
    @Bean ReactiveJwtDecoder jwtDecoder(@Value("${security.jwt.public-key}") Resource key,
            @Value("${security.jwt.issuer:highload-ml}") String issuer) throws Exception {
        NimbusReactiveJwtDecoder decoder;
        try (var input = key.getInputStream()) {
            decoder = NimbusReactiveJwtDecoder.withPublicKey(RsaKeyConverters.x509().convert(input)).build();
        }
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(new JwtTimestampValidator(Duration.ZERO),
                new JwtIssuerValidator(issuer), jwt -> {
                    try {
                        UUID.fromString(jwt.getSubject());
                        var roles = jwt.getClaimAsStringList("roles");
                        if (jwt.getExpiresAt() != null && jwt.getIssuedAt() != null
                                && jwt.getAudience().contains("highload-ml-api") && roles != null && roles.size() == 1
                                && java.util.Set.of("SUPERVISOR", "ML_ENGINEER", "REVIEWER").contains(roles.getFirst()))
                            return OAuth2TokenValidatorResult.success();
                    } catch (RuntimeException ignored) { }
                    return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"));
                }));
        return decoder;
    }

    @Bean SecurityWebFilterChain securityWebFilterChain(ServerHttpSecurity http) {
        var roles = new JwtGrantedAuthoritiesConverter();
        roles.setAuthoritiesClaimName("roles");
        roles.setAuthorityPrefix("ROLE_");
        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(roles);
        return http.csrf(c -> c.disable()).formLogin(c -> c.disable()).httpBasic(c -> c.disable())
                .securityContextRepository(NoOpServerSecurityContextRepository.getInstance())
                .requestCache(c -> c.requestCache(NoOpServerRequestCache.getInstance()))
                .authorizeExchange(c -> c.pathMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html",
                        "/webjars/**", "/actuator/health", "/actuator/health/readiness", "/actuator/health/liveness").permitAll()
                        .pathMatchers("/actuator/**").denyAll().anyExchange().authenticated())
                .oauth2ResourceServer(c -> c.jwt(j -> j.jwtAuthenticationConverter(new ReactiveJwtAuthenticationConverterAdapter(converter)))
                        .authenticationEntryPoint((e, x) -> problem(e, 401)).accessDeniedHandler((e, x) -> problem(e, 403)))
                .exceptionHandling(c -> c.authenticationEntryPoint((e, x) -> problem(e, 401))
                        .accessDeniedHandler((e, x) -> problem(e, 403))).build();
    }

    private static Mono<Void> problem(ServerWebExchange exchange, int status) {
        var response = exchange.getResponse();
        response.setStatusCode(HttpStatusCode.valueOf(status));
        response.getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        if (status == 401) response.getHeaders().set(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        String title = status == 401 ? "Unauthorized" : "Forbidden";
        byte[] body = ("{\"type\":\"about:blank\",\"status\":" + status + ",\"title\":\"" + title
                + "\",\"detail\":\"" + title + "\"}").getBytes(java.nio.charset.StandardCharsets.UTF_8);
        return response.writeWith(Mono.just(response.bufferFactory().wrap(body)));
    }
}
