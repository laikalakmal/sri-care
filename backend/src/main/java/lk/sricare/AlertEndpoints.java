package lk.sricare;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@ConditionalOnProperty(name = "sri.role", havingValue = "notifications")
class AlertEndpoints {
    record Alert(UUID eventId, String channel, String status, String message, OffsetDateTime receivedAt) {}

    private final JdbcClient db;

    AlertEndpoints(JdbcClient db) {
        this.db = db;
    }

    @GetMapping("/api/alerts")
    ResponseEntity<List<Alert>> alerts(@AuthenticationPrincipal Jwt customer) {
        var alerts = db.sql("""
                select event_id, channel, status, message, received_at
                from delivery where customer_id = ?
                order by received_at desc nulls last, event_id, channel limit 60
                """).param(customer.getSubject()).query((row, index) -> new Alert(
                row.getObject("event_id", UUID.class), row.getString("channel"), row.getString("status"),
                row.getString("message"), row.getObject("received_at", OffsetDateTime.class))).list();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(alerts);
    }
}
