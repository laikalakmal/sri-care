package lk.sricare.gateway;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cloud.gateway.config.HttpClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.netty.http.client.HttpClient;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "sri.auth-enabled", havingValue = "true")
class GatewayHttpClients {
    @Bean
    HttpClientCustomizer backendDns() {
        return GatewayHttpClients::withServiceDns;
    }

    @Bean
    WebClient accountsWebClient(@Value("${sri.accounts-url}") String accountsUrl) {
        var client = withServiceDns(HttpClient.create()).responseTimeout(Duration.ofSeconds(3));
        return WebClient.builder().baseUrl(accountsUrl)
                .clientConnector(new ReactorClientHttpConnector(client)).build();
    }

    private static HttpClient withServiceDns(HttpClient client) {
        // Compose can assign a different address when a backend container is recreated.
        return client.resolver(resolver -> resolver.cacheMaxTimeToLive(Duration.ofSeconds(5)));
    }
}
