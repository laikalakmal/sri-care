package lk.sricare.gateway;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cloud.gateway.config.HttpClientCustomizer;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import reactor.netty.http.client.HttpClient;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "sri.auth-enabled", havingValue = "true")
class PortalRoutes {
    static final String GATEWAY_KEY = "X-Sri-Gateway-Key";

    @Bean
    HttpClientCustomizer backendDns() {
        return PortalRoutes::withServiceDns;
    }

    static HttpClient withServiceDns(HttpClient client) {
        // Compose can assign a different address when a backend container is recreated.
        return client.resolver(resolver -> resolver.cacheMaxTimeToLive(Duration.ofSeconds(5)));
    }

    @Bean
    RouteLocator customerRoutes(RouteLocatorBuilder builder, CustomerGatewayFilter customer,
                               @Value("${sri.accounts-url}") String accounts,
                               @Value("${sri.billing-url}") String billing,
                               @Value("${sri.telco-url}") String telco,
                               @Value("${sri.checkout-service-url}") String checkout,
                               @Value("${sri.gateway-secret}") String secret) {
        return builder.routes()
                .route("account-reads", r -> r.path("/api/auth/csrf", "/api/auth/me", "/api/demo/sms/{requestId}").and().method(HttpMethod.GET)
                        .filters(f -> f.removeRequestHeader(HttpHeaders.AUTHORIZATION)
                                .setRequestHeader(GATEWAY_KEY, secret)).uri(accounts))
                .route("account-writes", r -> r.path("/api/auth/login", "/api/auth/logout", "/api/auth/register/start",
                                "/api/auth/register/complete", "/api/auth/password/reset/start",
                                "/api/auth/password/reset/complete", "/api/auth/password/change").and().method(HttpMethod.POST)
                        .filters(f -> f.removeRequestHeader(HttpHeaders.AUTHORIZATION)
                                .setRequestHeader(GATEWAY_KEY, secret)).uri(accounts))
                .route("billing", r -> r.path("/api/bills", "/api/bills/**", "/api/payments", "/api/payments/**")
                        .filters(f -> f.filter(customer)).uri(billing))
                .route("telco", r -> r.path("/api/services", "/api/services/**")
                        .filters(f -> f.filter(customer)).uri(telco))
                .route("hosted-checkout", r -> r.path("/checkout/{id}").and().method(HttpMethod.GET, HttpMethod.POST)
                        .filters(f -> f.removeRequestHeader(HttpHeaders.COOKIE)
                                .removeRequestHeader(HttpHeaders.AUTHORIZATION).removeRequestHeader(GATEWAY_KEY))
                        .uri(checkout))
                .build();
    }
}
