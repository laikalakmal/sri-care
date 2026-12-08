package lk.sricare;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
@ConditionalOnProperty(name = "sri.role", havingValue = "billing")
class CheckoutClient {
    private final RestClient provider;
    private final String secret;

    CheckoutClient(@Value("${sri.provider-url}") String providerUrl, @Value("${sri.shared-secret}") String secret) {
        this.provider = HttpClients.withTimeouts(providerUrl);
        this.secret = secret;
    }

    Optional<Wire.Checkout> open(UUID paymentId, BigDecimal amount, String currency) {
        try {
            return Optional.ofNullable(provider.post().uri("/internal/checkout-sessions").header("X-Sri-Secret", secret)
                            .body(new Wire.CheckoutRequest(paymentId, amount, currency))
                            .retrieve().body(Wire.Checkout.class))
                    .filter(session -> session.providerPaymentId() != null && session.checkoutUrl() != null);
        } catch (RestClientException unavailable) {
            return Optional.empty();
        }
    }
}
