package lk.sricare.gateway;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.TimeoutException;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cloud.gateway.filter.GatewayFilter;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpCookie;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

@Component
@ConditionalOnProperty(name = "sri.auth-enabled", havingValue = "true")
class CustomerGatewayFilter implements GatewayFilter {
    private static final String SESSION_COOKIE = "sri_session";
    private static final String CSRF = "X-CSRF-Token";
    private final AccountSessionClient sessions;
    private final NimbusReactiveJwtDecoder decoder;

    CustomerGatewayFilter(AccountSessionClient sessions,
                          @Qualifier("accountsWebClient") WebClient accounts,
                          @Value("${sri.accounts-url}") String accountsUrl,
                          @Value("${sri.issuer:urn:sri-care:accounts}") String issuer,
                          @Value("${sri.audience:sri-care-api}") String audience) {
        this.sessions = sessions;
        decoder = NimbusReactiveJwtDecoder.withJwkSetUri(accountsUrl + "/internal/jwks").webClient(accounts).build();
        decoder.setJwtValidator(claims(issuer, audience));
    }

    static OAuth2TokenValidator<Jwt> claims(String issuer, String audience) {
        return new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(issuer),
                token -> token.getAudience() != null && token.getAudience().contains(audience)
                        && token.getSubject() != null && !token.getSubject().isBlank()
                        && token.getExpiresAt() != null && token.getExpiresAt().isAfter(Instant.now())
                        ? OAuth2TokenValidatorResult.success()
                        : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token")));
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        var request = exchange.getRequest();
        var session = request.getCookies().getFirst(SESSION_COOKIE);
        var method = request.getMethod();
        boolean write = !HttpMethod.GET.equals(method) && !HttpMethod.HEAD.equals(method);
        var token = Optional.ofNullable(session).map(HttpCookie::getValue)
                .map(id -> sessions.resolve(id, write, request.getHeaders().getFirst(CSRF)))
                .orElseGet(() -> bearer(request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION)));
        return token.flatMap(value -> decoder.decode(value).timeout(Duration.ofSeconds(4)))
                .onErrorMap(JwtException.class,
                        invalid -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid access token."))
                .onErrorMap(TimeoutException.class,
                        timeout -> new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Accounts is unavailable."))
                .flatMap(jwt -> chain.filter(exchange.mutate().request(request.mutate().headers(headers -> {
                    headers.remove(HttpHeaders.COOKIE);
                    headers.remove(CSRF);
                    headers.remove(AccountSessionClient.GATEWAY_KEY);
                    headers.setBearerAuth(jwt.getTokenValue());
                }).build()).build()));
    }

    private Mono<String> bearer(String header) {
        if (header == null || !header.regionMatches(true, 0, "Bearer ", 0, 7) || header.length() <= 7) {
            return Mono.error(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Please sign in."));
        }
        return Mono.just(header.substring(7));
    }
}
