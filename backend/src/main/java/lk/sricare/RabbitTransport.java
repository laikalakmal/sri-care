package lk.sricare;

import com.rabbitmq.client.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "sri.amqp-uri")
class RabbitTransport {
    static final String EXCHANGE = "sri-care.events";
    static final String QUEUE = "sri-care.notifications";
    static final String DEAD = "sri-care.notifications.dead";
    private final ConnectionFactory factory = new ConnectionFactory();

    RabbitTransport(@Value("${sri.amqp-uri}") String uri) throws Exception {
        factory.setUri(uri);
        factory.setConnectionTimeout(2000);
        factory.setHandshakeTimeout(3000);
        factory.setAutomaticRecoveryEnabled(false);
    }

    Connection open() throws Exception {
        return factory.newConnection();
    }

    void topology(Channel channel) throws IOException {
        channel.exchangeDeclare(EXCHANGE, BuiltinExchangeType.TOPIC, true);
        channel.queueDeclare(DEAD, true, false, false, null);
        channel.queueDeclare(QUEUE, true, false, false,
                Map.of("x-dead-letter-exchange", "", "x-dead-letter-routing-key", DEAD));
        channel.queueBind(QUEUE, EXCHANGE, Billing.EVENT_KEY);
        channel.queueBind(QUEUE, EXCHANGE, "telco.service-status-changed.v1");
    }

    void publish(Channel channel, String key, String body) throws Exception {
        var returned = new AtomicBoolean();
        ReturnListener listener = (code, text, exchange, routingKey, props, bytes) -> returned.set(true);
        channel.addReturnListener(listener);
        try {
            channel.basicPublish(EXCHANGE, key, true, MessageProperties.PERSISTENT_TEXT_PLAIN,
                    body.getBytes(StandardCharsets.UTF_8));
            channel.waitForConfirmsOrDie(2500);
            if (returned.get()) {
                throw new IOException("Event was unroutable");
            }
        } finally {
            channel.removeReturnListener(listener);
        }
    }
}
