package ru.itmo.highload_ml.shared.security;

import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods = false)
@org.springframework.context.annotation.Profile("!bootstrap & !recover-supervisor")
@EnableMethodSecurity
@org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
public class SecurityConfig {


    @Bean JwtDecoder jwtDecoder(@Value("${security.jwt.public-key}") Resource key,
            @Value("${security.jwt.issuer:highload-ml}") String issuer) throws Exception {
        RSAPublicKey publicKey;
        try (var input = key.getInputStream()) { publicKey = RsaKeyConverters.x509().convert(input); }
        var decoder = NimbusJwtDecoder.withPublicKey(publicKey).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                new JwtTimestampValidator(Duration.ZERO), new JwtIssuerValidator(issuer), jwt -> {
                    try {
                        UUID.fromString(jwt.getSubject());
                        if (jwt.getExpiresAt() != null && jwt.getIssuedAt() != null && jwt.getAudience().contains("highload-ml-api"))
                            return OAuth2TokenValidatorResult.success();
                    } catch (RuntimeException ignored) { }
                    return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"));
                }));
        return decoder;
    }

    @Bean SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        var roles = new JwtGrantedAuthoritiesConverter();
        roles.setAuthoritiesClaimName("roles");
        roles.setAuthorityPrefix("ROLE_");
        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(roles);
        return http.csrf(c -> c.disable()).formLogin(c -> c.disable()).httpBasic(c -> c.disable())
                .sessionManagement(c -> c.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(c -> c
                    .requestMatchers(org.springframework.http.HttpMethod.POST, "/api/v1/auth/login").permitAll()
                    .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html",
                            "/actuator/health", "/actuator/health/readiness", "/actuator/health/liveness").permitAll()
                    .requestMatchers("/actuator/**").denyAll().anyRequest().authenticated())
                .oauth2ResourceServer(c -> c.jwt(j -> j.jwtAuthenticationConverter(converter))
                    .authenticationEntryPoint((req, res, e) -> SecurityProblems.write(res, 401))
                    .accessDeniedHandler((req, res, e) -> SecurityProblems.write(res, 403)))
                .exceptionHandling(c -> c.authenticationEntryPoint((req, res, e) -> SecurityProblems.write(res, 401))
                    .accessDeniedHandler((req, res, e) -> SecurityProblems.write(res, 403))).build();
    }
}
