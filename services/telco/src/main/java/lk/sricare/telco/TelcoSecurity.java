package lk.sricare.telco;

import java.time.Instant;

import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.client.RestTemplate;

@Configuration(proxyBeanMethods = false)
class TelcoSecurity {
    @Bean
    SecurityFilterChain customerApi(HttpSecurity http,
            @Value("${sri.jwks-url:http://accounts:8080/internal/jwks}") String jwksUrl,
            @Value("${sri.issuer:urn:sri-care:accounts}") String issuer,
            @Value("${sri.audience:sri-care-api}") String audience) throws Exception {
        var requests = new SimpleClientHttpRequestFactory();
        requests.setConnectTimeout(1200);
        requests.setReadTimeout(2500);
        var decoder = NimbusJwtDecoder.withJwkSetUri(jwksUrl).restOperations(new RestTemplate(requests)).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(issuer),
                token -> token.getAudience() != null && token.getAudience().contains(audience)
                        && token.getSubject() != null && !token.getSubject().isBlank()
                        && token.getExpiresAt() != null && token.getExpiresAt().isAfter(Instant.now())
                        ? OAuth2TokenValidatorResult.success()
                        : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"))));

        return http.csrf(csrf -> csrf.disable())
                .sessionManagement(sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(routes -> routes
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        .requestMatchers("/internal/admin/service-alerts").permitAll()
                        .requestMatchers("/api/services", "/api/services/**").authenticated()
                        .anyRequest().denyAll())
                .oauth2ResourceServer(resource -> resource.jwt(jwt -> jwt.decoder(decoder))).build();
    }
}
