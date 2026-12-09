package lk.sricare.telco;

import java.time.Duration;
import java.util.UUID;

import io.netty.channel.ChannelOption;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.client.ReactorClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import reactor.netty.http.client.HttpClient;

@Component
@ConditionalOnProperty(name = "sri.telco-enabled", havingValue = "true")
class ProvisioningClient {
    enum Result { CONFIRMED, REJECTED, UNCERTAIN }

    private final RestClient client;

    ProvisioningClient(@Value("${sri.provisioning-url}") String url,
                       @Value("${sri.provisioning-key}") String key) {
        var transport = HttpClient.create()
                .resolver(resolver -> resolver.cacheMaxTimeToLive(Duration.ofSeconds(5)))
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, 1000)
                .responseTimeout(Duration.ofMillis(1200));
        var requests = new ReactorClientHttpRequestFactory(transport);
        client = RestClient.builder().baseUrl(url).requestFactory(requests)
                .defaultHeader("X-Sri-Provisioning-Key", key).build();
    }

    record Update(UUID operationId, boolean active) {}
    record State(Boolean active) {}

    Result update(String customerId, String serviceId, UUID operationId, boolean active) {
        try {
            var state = client.put().uri("/internal/subscribers/{customerId}/services/{serviceId}", customerId, serviceId)
                    .body(new Update(operationId, active)).retrieve().body(State.class);
            return state != null && Boolean.valueOf(active).equals(state.active()) ? Result.CONFIRMED : Result.UNCERTAIN;
        } catch (RestClientResponseException failure) {
            return failure.getStatusCode().value() == 422 ? Result.REJECTED : Result.UNCERTAIN;
        } catch (RestClientException unavailable) {
            return Result.UNCERTAIN;
        }
    }
}
