package lk.sricare.telco;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ProvisioningClientTest {
    @Test
    void repeatsTheSameOperationAfterVendorFailure() throws IOException {
        UUID id = UUID.randomUUID();
        Queue<String> requests = new ConcurrentLinkedQueue<>();
        var calls = new AtomicInteger();
        var provider = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        provider.createContext("/internal/subscribers/CUST-001/services/international-roaming", exchange -> {
            try (exchange) {
                requests.add(exchange.getRequestMethod() + " " + exchange.getRequestHeaders().getFirst("X-Sri-Provisioning-Key")
                        + " " + new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                if (calls.incrementAndGet() == 1) {
                    exchange.sendResponseHeaders(503, -1);
                    return;
                }
                var confirmation = "{\"operationId\":\"" + id + "\",\"active\":true}";
                byte[] payload = confirmation.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, payload.length);
                exchange.getResponseBody().write(payload);
            }
        });
        provider.start();
        try {
            var client = new ProvisioningClient("http://127.0.0.1:" + provider.getAddress().getPort(), "test-key");
            assertFalse(client.apply("CUST-001", ServiceEndpoints.ROAMING_ID, id, true, null));
            assertTrue(client.apply("CUST-001", ServiceEndpoints.ROAMING_ID, id, true, null));
            var received = new ArrayList<>(requests);
            assertEquals(2, received.size());
            assertEquals(received.get(0), received.get(1));
            assertTrue(received.get(0).startsWith("PUT test-key "));
            assertTrue(received.get(0).contains(id.toString()));
        } finally {
            provider.stop(0);
        }
    }

    @Test
    void rejectsAnUnrelatedConfirmation() throws IOException {
        var provider = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        provider.createContext("/", exchange -> {
            try (exchange) {
                byte[] payload = ("{\"operationId\":\"" + UUID.randomUUID() + "\",\"active\":true}")
                        .getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, payload.length);
                exchange.getResponseBody().write(payload);
            }
        });
        provider.start();
        try {
            var client = new ProvisioningClient("http://127.0.0.1:" + provider.getAddress().getPort(), "test-key");
            assertFalse(client.apply("CUST-001", ServiceEndpoints.ROAMING_ID, UUID.randomUUID(), true, null));
        } finally {
            provider.stop(0);
        }
    }

    @Test
    void requiresTheProviderToConfirmTheRequestedTone() throws IOException {
        UUID operationId = UUID.randomUUID();
        var provider = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        provider.createContext("/internal/subscribers/CUST-001/services/ring-in-tone", exchange -> {
            try (exchange) {
                byte[] response = ("{\"operationId\":\"" + operationId
                        + "\",\"active\":true,\"toneId\":\"morning-bells\"}").getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, response.length);
                exchange.getResponseBody().write(response);
            }
        });
        provider.start();
        try {
            var client = new ProvisioningClient("http://127.0.0.1:" + provider.getAddress().getPort(), "test-key");
            assertFalse(client.apply("CUST-001", RingInTone.SERVICE_ID, operationId, true, "ocean-breeze"));
            assertTrue(client.apply("CUST-001", RingInTone.SERVICE_ID, operationId, true, "morning-bells"));
        } finally {
            provider.stop(0);
        }
    }
}
