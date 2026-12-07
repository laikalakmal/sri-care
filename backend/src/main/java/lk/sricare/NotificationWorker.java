package lk.sricare;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@ConditionalOnProperty(name = "sri.role", havingValue = "notifications")
class NotificationWorker {
    record Job(UUID eventId, String channel, int attempts) {}
    private final JdbcClient db;
    private final RabbitTransport rabbit;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final String failingChannel;

    NotificationWorker(JdbcClient db, RabbitTransport rabbit, TransactionTemplate tx, ObjectMapper json,
                       @Value("${sri.failed-channel:}") String failingChannel) {
        this.db = db;
        this.rabbit = rabbit;
        this.tx = tx;
        this.json = json;
        this.failingChannel = failingChannel;
    }

    @Scheduled(fixedDelay = 1500)
    void receive() {
        try (var conn = rabbit.open(); var channel = conn.createChannel()) {
            rabbit.topology(channel);
            for (int i = 0; i < 25; i++) {
                var delivery = channel.basicGet(RabbitTransport.QUEUE, false);
                if (delivery == null) {
                    break;
                }
                long tag = delivery.getEnvelope().getDeliveryTag();
                Wire.Event event;
                String message;
                try {
                    event = json.readValue(delivery.getBody(), Wire.Event.class);
                    message = NotificationJobs.message(delivery.getEnvelope().getRoutingKey(), event);
                } catch (IOException | IllegalArgumentException invalid) {
                    channel.basicReject(tag, false);
                    continue;
                }
                tx.executeWithoutResult(ignored -> {
                    for (String recipient : NotificationJobs.channels(event.customerId())) {
                        db.sql("""
                                insert into delivery(event_id,channel,customer_id,event_type,message)
                                values (?,?,?,?,?) on conflict(event_id,channel) do nothing
                                """).params(event.eventId(), recipient, event.customerId(), event.type(), message).update();
                    }
                });
                channel.basicAck(tag, false);
            }
        } catch (Exception unavailable) {
            LoggerFactory.getLogger(getClass()).warn("Notification intake deferred: {}", unavailable.getClass().getSimpleName());
        }
        deliver();
    }

    private void deliver() {
        tx.executeWithoutResult(ignored -> {
            var jobs = db.sql("""
                    select event_id, channel, attempts from delivery where status = 'PENDING'
                      and next_attempt <= now() order by next_attempt limit 30 for update skip locked
                    """).query(Job.class).list();
            for (Job job : jobs) {
                boolean fail = job.channel().equals(failingChannel);
                String status = !fail ? "SENT" : job.attempts() >= 2 ? "FAILED" : "PENDING";
                // The persisted result is the simulated provider receipt. No network side effect occurs here.
                db.sql("""
                        update delivery set attempts = attempts + 1, status = ?,
                          next_attempt = now() + interval '3 seconds',
                          error_category = case when ? then 'MOCK_PROVIDER_UNAVAILABLE' else null end
                        where event_id = ? and channel = ?
                        """).params(status, fail, job.eventId(), job.channel()).update();
            }
        });
    }
}
