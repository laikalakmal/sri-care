package lk.sricare.telco;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
class ServiceAlertEndpoints {
    private static final String KEY_HEADER = "X-Sri-Provisioning-Key";
    private static final List<String> ALLOWED_STATUSES = List.of("SERVICE_ISSUE", "DISCONNECTION_SCHEDULED");

    private final JdbcClient db;
    private final byte[] key;

    ServiceAlertEndpoints(JdbcClient db, @Value("${sri.provisioning-key}") String key) {
        if (key.isBlank()) {
            throw new IllegalArgumentException("SRI_PROVISIONING_KEY must be configured");
        }
        this.db = db;
        this.key = key.getBytes(StandardCharsets.UTF_8);
    }

    record AlertRequest(String customerId, String serviceId, String status, UUID eventId) {}
    record AlertAccepted(UUID eventId, String customerId, String serviceId, String status) {}

    @PostMapping("/internal/admin/service-alerts")
    ResponseEntity<AlertAccepted> publish(@RequestHeader(value = KEY_HEADER, required = false) String supplied,
                                          @RequestBody AlertRequest request) {
        if (supplied == null || !MessageDigest.isEqual(key, supplied.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        if (request == null || request.customerId() == null || request.customerId().isBlank()
                || request.serviceId() == null || request.serviceId().isBlank()
                || request.status() == null || !ALLOWED_STATUSES.contains(request.status())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Provide customerId, serviceId, and status (SERVICE_ISSUE or DISCONNECTION_SCHEDULED).");
        }
        UUID eventId = request.eventId() != null ? request.eventId() : UUID.randomUUID();
        String customerId = request.customerId().strip();
        String serviceId = request.serviceId().strip();
        db.sql("""
                insert into service_outbox(event_id, customer_id, service_id, active, event_status)
                values (?, ?, ?, false, ?) on conflict (event_id) do nothing
                """).params(eventId, customerId, serviceId, request.status()).update();
        return ResponseEntity.accepted().body(new AlertAccepted(eventId, customerId, serviceId, request.status()));
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String, String>> rejected(ResponseStatusException error) {
        String message = error.getReason() == null ? "Request could not be completed." : error.getReason();
        return ResponseEntity.status(error.getStatusCode()).body(Map.of("message", message));
    }
}
