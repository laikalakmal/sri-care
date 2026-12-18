package lk.sricare.telco;

import java.time.Duration;
import java.util.Objects;
import java.util.UUID;

import io.netty.channel.ChannelOption;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.ReactorClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import reactor.netty.http.client.HttpClient;

@Component
class ProvisioningClient {
    private final RestClient rest;
    private final String key;

    ProvisioningClient(@Value("${sri.provisioning-url:http://provisioning-mock:8080}") String url,
                       @Value("${sri.provisioning-key}") String key) {
        var transport = HttpClient.create()
                .resolver(resolver -> resolver.cacheMaxTimeToLive(Duration.ofSeconds(5)))
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, 1200)
                .responseTimeout(Duration.ofMillis(2000));
        var factory = new ReactorClientHttpRequestFactory(transport);
        this.rest = RestClient.builder().baseUrl(url).requestFactory(factory).build();
        if (key.isBlank()) throw new IllegalArgumentException("SRI_PROVISIONING_KEY must be configured");
        this.key = key;
    }

    boolean apply(String customerId, String serviceId, UUID operationId, boolean active, String toneId) {
        try {
            var confirmed = rest.put().uri("/internal/subscribers/{customer}/services/{service}", customerId, serviceId)
                    .header("X-Sri-Provisioning-Key", key)
                    .body(new Change(operationId, active, toneId)).retrieve().body(Change.class);
            return confirmed != null && operationId.equals(confirmed.operationId())
                    && Boolean.valueOf(active).equals(confirmed.active()) && Objects.equals(toneId, confirmed.toneId());
        } catch (RestClientException unavailable) {
            return false;
        }
    }

    boolean topUp(String customerId, UUID operationId, int dataMb) {
        try {
            var receipt = rest.put().uri("/internal/subscribers/{customer}/data-top-ups/{operation}",
                            customerId, operationId)
                    .header("X-Sri-Provisioning-Key", key).body(new TopUp(dataMb))
                    .retrieve().body(TopUpReceipt.class);
            return new TopUpReceipt(operationId, dataMb).equals(receipt);
        } catch (RestClientException unavailable) {
            return false;
        }
    }

    private record Change(UUID operationId, Boolean active, String toneId) {}
    private record TopUp(int dataMb) {}
    private record TopUpReceipt(UUID operationId, int dataMb) {}
}
