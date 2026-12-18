package lk.sricare.telco;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.BuiltinExchangeType;
import com.rabbitmq.client.ConnectionFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
class ServiceEventRelay {
    private static final Logger LOG = LoggerFactory.getLogger(ServiceEventRelay.class);
    private static final String EXCHANGE = "sri-care.events";
    private static final String ROUTING_KEY = "telco.service-status-changed.v1";

    private final JdbcClient db;
    private final JsonMapper json;
    private final ConnectionFactory broker = new ConnectionFactory();

    ServiceEventRelay(JdbcClient db, JsonMapper json,
                      @Value("${sri.amqp-uri:amqp://sricare:local-rabbit@rabbitmq:5672}") String uri) throws Exception {
        this.db = db;
        this.json = json;
        broker.setUri(uri);
        broker.setConnectionTimeout(2000);
        broker.setHandshakeTimeout(3000);
        broker.setAutomaticRecoveryEnabled(false);
    }

    record PendingEvent(UUID id, String customerId, String serviceId, boolean active, String toneId, Integer dataMb,
                        String eventStatus, OffsetDateTime occurredAt) {}

    @Scheduled(fixedDelay = 2000)
    void publishPending() {
        var events = db.sql("""
                select event_id, customer_id, service_id, active, tone_id, data_mb, event_status, occurred_at
                from service_outbox
                where published_at is null order by occurred_at, event_id limit 20
                """).query((row, index) -> new PendingEvent(row.getObject("event_id", UUID.class),
                        row.getString("customer_id"), row.getString("service_id"), row.getBoolean("active"),
                        row.getString("tone_id"), row.getObject("data_mb", Integer.class),
                        row.getString("event_status"),
                        row.getObject("occurred_at", OffsetDateTime.class))).list();
        if (events.isEmpty()) return;

        try (var connection = broker.newConnection(); var channel = connection.createChannel()) {
            channel.exchangeDeclare(EXCHANGE, BuiltinExchangeType.TOPIC, true);
            channel.confirmSelect();
            var returned = new AtomicBoolean();
            channel.addReturnListener(message -> returned.set(true));

            for (var event : events) {
                var data = new HashMap<>(Map.of("serviceId", event.serviceId(),
                        "status", event.active() ? "ACTIVATED" : "DEACTIVATED"));
                if (event.eventStatus() != null) {
                    data.put("status", event.eventStatus());
                } else if (event.dataMb() != null) {
                    data.put("status", "TOPPED_UP");
                    data.put("dataMb", event.dataMb().toString());
                }
                if (event.toneId() != null) {
                    String toneName = RingInTone.CATALOGUE.stream().filter(tone -> tone.id().equals(event.toneId()))
                            .map(RingInTone::name).findFirst().orElse(event.toneId());
                    data.put("toneName", toneName);
                }
                var payload = Map.of(
                        "eventId", event.id().toString(), "type", "ServiceStatusChanged", "version", 1,
                        "occurredAt", event.occurredAt().toInstant().toString(), "customerId", event.customerId(),
                        "data", data);
                var properties = new AMQP.BasicProperties.Builder().deliveryMode(2)
                        .contentType("application/json").messageId(event.id().toString()).build();
                returned.set(false);
                channel.basicPublish(EXCHANGE, ROUTING_KEY, true, properties, json.writeValueAsBytes(payload));
                channel.waitForConfirmsOrDie(2500);
                if (returned.get()) {
                    LOG.warn("Service event {} is waiting for a RabbitMQ queue binding", event.id());
                    return;
                }
                db.sql("update service_outbox set published_at=now() where event_id=?").param(event.id()).update();
            }
        } catch (Exception unavailable) {
            LOG.warn("Service event publication deferred: {}", unavailable.getClass().getSimpleName());
        }
    }
}
