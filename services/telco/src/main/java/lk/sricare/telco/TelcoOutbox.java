package lk.sricare.telco;

import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import com.rabbitmq.client.BuiltinExchangeType;
import com.rabbitmq.client.ConnectionFactory;
import com.rabbitmq.client.MessageProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
@ConditionalOnProperty(name = "sri.telco-enabled", havingValue = "true")
class TelcoOutbox {
    private static final Logger LOG = LoggerFactory.getLogger(TelcoOutbox.class);
    private static final String EXCHANGE = "sri-care.events";
    private static final String KEY = "telco.service-status-changed.v1";
    private final JdbcClient db;
    private final ObjectMapper json;
    private final ConnectionFactory rabbit = new ConnectionFactory();

    TelcoOutbox(JdbcClient db, ObjectMapper json, @Value("${sri.amqp-uri}") String uri) throws Exception {
        this.db = db;
        this.json = json;
        rabbit.setUri(uri);
        rabbit.setConnectionTimeout(2000);
        rabbit.setHandshakeTimeout(3000);
        rabbit.setAutomaticRecoveryEnabled(false);
    }

    record Row(UUID eventId, String customerId, String serviceId, boolean active, OffsetDateTime occurredAt) {
        Map<String, Object> message() {
            return Map.of("eventId", eventId, "type", "ServiceStatusChanged", "version", 1,
                    "occurredAt", occurredAt.toInstant().toString(), "customerId", customerId,
                    "data", Map.of("serviceId", serviceId, "status", active ? "ACTIVATED" : "DEACTIVATED"));
        }
    }

    @Scheduled(fixedDelay = 2000)
    void publish() {
        var rows = db.sql("""
                select event_id, customer_id, service_id, active, occurred_at from telco_outbox
                where published_at is null order by occurred_at, event_id limit 20
                """).query(Row.class).list();
        if (rows.isEmpty()) return;

        try (var connection = rabbit.newConnection(); var channel = connection.createChannel()) {
            channel.exchangeDeclare(EXCHANGE, BuiltinExchangeType.TOPIC, true);
            channel.confirmSelect();
            var returned = new AtomicBoolean();
            channel.addReturnListener((code, text, exchange, key, properties, body) -> returned.set(true));
            for (Row row : rows) {
                returned.set(false);
                channel.basicPublish(EXCHANGE, KEY, true, MessageProperties.PERSISTENT_TEXT_PLAIN,
                        json.writeValueAsBytes(row.message()));
                channel.waitForConfirmsOrDie(2500);
                if (returned.get()) throw new IOException("Service event had no matching queue");
                db.sql("update telco_outbox set published_at = now() where event_id = ?").param(row.eventId()).update();
            }
        } catch (Exception failure) {
            LOG.warn("Service event delivery deferred: {}", failure.getClass().getSimpleName());
        }
    }
}
