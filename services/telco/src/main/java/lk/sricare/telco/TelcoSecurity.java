package lk.sricare.telco;

import jakarta.servlet.DispatcherType;
import java.time.Instant;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods = false)
class TelcoSecurity {
    @Bean
    @ConditionalOnProperty(name = "sri.telco-enabled", havingValue = "true")
    SecurityFilterChain telcoSecurityFilter(HttpSecurity http, @Value("${sri.jwks-url}") String jwks,
                                           @Value("${sri.issuer:urn:sri-care:accounts}") String issuer,
                                           @Value("${sri.audience:sri-care-api}") String audience) throws Exception {
        var decoder = NimbusJwtDecoder.withJwkSetUri(jwks).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(issuer),
                token -> token.getAudience() != null && token.getAudience().contains(audience)
                        && token.getSubject() != null && !token.getSubject().isBlank()
                        && token.getExpiresAt() != null && token.getExpiresAt().isAfter(Instant.now())
                        ? OAuth2TokenValidatorResult.success()
                        : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"))));
        return http.csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers("/actuator/health/**").permitAll()
                        .requestMatchers("/api/services", "/api/services/**").authenticated().anyRequest().denyAll())
                .oauth2ResourceServer(oauth -> oauth.jwt(jwt -> jwt.decoder(decoder))).build();
    }

    @Bean
    @ConditionalOnProperty(name = "sri.telco-enabled", havingValue = "false", matchIfMissing = true)
    SecurityFilterChain scaffoldHealth(HttpSecurity http) throws Exception {
        return http.authorizeHttpRequests(auth -> auth.requestMatchers("/actuator/health/**").permitAll()
                .anyRequest().denyAll()).build();
    }
}
