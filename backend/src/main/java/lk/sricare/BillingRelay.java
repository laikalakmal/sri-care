package lk.sricare;

import java.util.UUID;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "sri.role", havingValue = "billing")
class BillingRelay {
    private final JdbcClient db;
    private final RabbitTransport rabbit;

    BillingRelay(JdbcClient db, RabbitTransport rabbit) {
        this.db = db;
        this.rabbit = rabbit;
    }

    record Row(UUID id, String routingKey, String payload) {}

    @Scheduled(fixedDelay = 2000)
    void relay() {
        var pending = db.sql("""
                select id, routing_key, payload from billing_outbox
                where published_at is null and next_attempt <= now() order by created_at limit 20
                """).query(Row.class).list();
        if (pending.isEmpty()) {
            return;
        }
        try (var connection = rabbit.open(); var channel = connection.createChannel()) {
            rabbit.topology(channel);
            channel.confirmSelect();
            for (Row row : pending) {
                rabbit.publish(channel, row.routingKey(), row.payload());
                db.sql("update billing_outbox set published_at = now() where id = ?").param(row.id()).update();
            }
        } catch (Exception unavailable) {
            LoggerFactory.getLogger(getClass()).warn("Outbox publish deferred: {}", unavailable.getClass().getSimpleName());
            db.sql("""
                    update billing_outbox set next_attempt = now() + interval '4 seconds'
                    where published_at is null and next_attempt <= now()
                    """).update();
        }
    }
}
