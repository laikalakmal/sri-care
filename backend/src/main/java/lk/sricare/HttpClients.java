package lk.sricare;

import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

final class HttpClients {
    private HttpClients() {}

    static RestClient withTimeouts(String baseUrl) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(1500);
        factory.setReadTimeout(2500);
        return RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
    }
}
