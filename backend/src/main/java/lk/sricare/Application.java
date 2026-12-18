package lk.sricare;

import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpMethod;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.jdbc.core.JdbcTemplate;

@RestController
@SpringBootApplication
@EnableScheduling
public class Application {
    private final JdbcTemplate database;

    Application(JdbcTemplate database) {
        this.database = database;
    }

    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }

    @GetMapping("/health")
    Map<String, String> health() {
        database.queryForObject("select 1", Integer.class);
        return Map.of("status", "UP");
    }

    @Bean
    @ConditionalOnProperty(name = "sri.role", havingValue = "billing")
    SecurityFilterChain billingSecurity(HttpSecurity http,
            @Value("${sri.jwks-url}") String jwks,
            @Value("${sri.issuer:urn:sri-care:accounts}") String issuer,
            @Value("${sri.audience:sri-care-api}") String audience) throws Exception {
        return customerSecurity(http, jwks, issuer, audience)
                .authorizeHttpRequests(auth -> auth.requestMatchers("/health", "/internal/payment-callbacks/mock",
                        "/internal/demo/bill-runs", "/internal/admin/overdue-check").permitAll().anyRequest().authenticated())
                .build();
    }

    private HttpSecurity customerSecurity(HttpSecurity http, String jwks, String issuer, String audience) throws Exception {
        var decoder = NimbusJwtDecoder.withJwkSetUri(jwks).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(issuer),
                token -> token.getAudience() != null && token.getAudience().contains(audience)
                        && token.getSubject() != null && !token.getSubject().isBlank() && token.getExpiresAt() != null
                        ? OAuth2TokenValidatorResult.success()
                        : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"))));
        return http.csrf(csrf -> csrf.disable())
                .sessionManagement(config -> config.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .oauth2ResourceServer(resource -> resource.jwt(jwt -> jwt.decoder(decoder)));
    }

    @Bean
    @ConditionalOnProperty(name = "sri.role", havingValue = "mock")
    SecurityFilterChain mockSecurity(HttpSecurity http) throws Exception {
        return internalSecurity(http, "/health", "/checkout/**", "/internal/checkout-sessions");
    }

    @Bean
    @ConditionalOnProperty(name = "sri.role", havingValue = "notifications")
    SecurityFilterChain workerSecurity(HttpSecurity http,
            @Value("${sri.jwks-url}") String jwks,
            @Value("${sri.issuer:urn:sri-care:accounts}") String issuer,
            @Value("${sri.audience:sri-care-api}") String audience) throws Exception {
        return customerSecurity(http, jwks, issuer, audience)
                .authorizeHttpRequests(auth -> auth.requestMatchers("/health").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/alerts").authenticated()
                        .anyRequest().denyAll())
                .build();
    }

    @Bean
    @ConditionalOnProperty(name = "sri.role", havingValue = "chat")
    SecurityFilterChain chatSecurity(HttpSecurity http,
            @Value("${sri.jwks-url}") String jwks,
            @Value("${sri.issuer:urn:sri-care:accounts}") String issuer,
            @Value("${sri.audience:sri-care-api}") String audience) throws Exception {
        return customerSecurity(http, jwks, issuer, audience)
                .authorizeHttpRequests(auth -> auth.requestMatchers("/health", "/internal/agent/reply").permitAll()
                        .requestMatchers("/api/chat", "/api/chat/**").authenticated()
                        .anyRequest().denyAll())
                .build();
    }

    private SecurityFilterChain internalSecurity(HttpSecurity http, String... paths) throws Exception {
        return http.csrf(csrf -> csrf.disable())
                .sessionManagement(config -> config.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.requestMatchers(paths).permitAll().anyRequest().denyAll())
                .build();
    }
}
