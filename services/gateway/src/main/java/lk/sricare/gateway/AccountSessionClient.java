package lk.sricare.gateway;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

@Component
@ConditionalOnProperty(name = "sri.auth-enabled", havingValue = "true")
class AccountSessionClient {
    static final String GATEWAY_KEY = "X-Sri-Gateway-Key";

    private final WebClient accounts;
    private final String secret;

    AccountSessionClient(@Qualifier("accountsWebClient") WebClient accounts,
                         @Value("${sri.gateway-secret}") String secret) {
        if (secret.isBlank()) {
            throw new IllegalArgumentException("SRI_GATEWAY_SECRET must be configured");
        }
        this.accounts = accounts;
        this.secret = secret;
    }

    record ResolveSession(String sessionId, boolean requireCsrf, String csrfToken) {}
    record AccessToken(String accessToken) {}

    Mono<String> resolve(String sessionId, boolean write, String csrfToken) {
        return accounts.post().uri("/internal/session/resolve").header(GATEWAY_KEY, secret)
                .bodyValue(new ResolveSession(sessionId, write, csrfToken)).exchangeToMono(response -> {
                    if (response.statusCode().is2xxSuccessful()) {
                        return response.bodyToMono(AccessToken.class).flatMap(value -> Mono.justOrEmpty(value.accessToken()))
                                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.BAD_GATEWAY)));
                    }
                    var status = response.statusCode().value();
                    return Mono.error(switch (status) {
                        case 401 -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Please sign in.");
                        case 403 -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Invalid CSRF token.");
                        default -> new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Accounts could not validate the session.");
                    });
                }).timeout(Duration.ofSeconds(4))
                .onErrorMap(WebClientRequestException.class,
                        failure -> new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Accounts is unavailable."));
    }

}
