package lk.sricare;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@ConditionalOnProperty(name = "sri.role", havingValue = "chat")
class ChatEndpoints {
    private static final int MAX_BODY_LENGTH = 1000;

    private final JdbcClient db;
    private final TransactionTemplate tx;
    private final String secret;
    private final boolean demo;

    ChatEndpoints(JdbcClient db, TransactionTemplate tx,
                  @Value("${sri.shared-secret}") String secret,
                  @Value("${sri.demo:false}") boolean demo) {
        this.db = db;
        this.tx = tx;
        this.secret = secret;
        this.demo = demo;
    }

    record Message(long seq, String sender, String body, OffsetDateTime sentAt) {}
    record SendRequest(String body) {}
    record AgentReplyRequest(String customerId, String body) {}

    @GetMapping("/api/chat/messages")
    ResponseEntity<List<Message>> list(@AuthenticationPrincipal Jwt customer,
                                       @RequestParam(defaultValue = "0") long afterSeq) {
        var messages = db.sql("""
                select seq, sender, body, sent_at from chat_message
                where customer_id = ? and seq > ?
                order by seq asc limit 100
                """).params(customer.getSubject(), Math.max(0, afterSeq))
                .query((row, index) -> new Message(
                        row.getLong("seq"), row.getString("sender"), row.getString("body"),
                        row.getObject("sent_at", OffsetDateTime.class)))
                .list();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(messages);
    }

    @PostMapping("/api/chat/messages")
    ResponseEntity<List<Message>> send(@AuthenticationPrincipal Jwt customer, @RequestBody SendRequest request) {
        String body = cleanBody(request == null ? null : request.body());
        String customerId = customer.getSubject();
        List<Message> created = tx.execute(ignored -> {
            List<Message> added = new ArrayList<>();
            added.add(insert(customerId, "CUSTOMER", body));
            if (demo) {
                added.add(insert(customerId, "AGENT", autoReply(customerId, body)));
            }
            return added;
        });
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(created);
    }

    @PostMapping("/internal/agent/reply")
    ResponseEntity<Message> agentReply(@RequestHeader(value = "X-Sri-Secret", required = false) String provided,
                                       @RequestBody AgentReplyRequest request) {
        if (!Wire.same(secret, provided)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        if (request == null || request.customerId() == null || request.customerId().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Provide a customer ID.");
        }
        String body = cleanBody(request.body());
        Message reply = insert(request.customerId().strip(), "AGENT", body);
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(reply);
    }

    private Message insert(String customerId, String sender, String body) {
        return db.sql("""
                insert into chat_message(customer_id, sender, body) values (?, ?, ?)
                returning seq, sender, body, sent_at
                """).params(customerId, sender, body)
                .query((row, index) -> new Message(
                        row.getLong("seq"), row.getString("sender"), row.getString("body"),
                        row.getObject("sent_at", OffsetDateTime.class)))
                .single();
    }

    static String cleanBody(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter a message before sending.");
        }
        String trimmed = raw.strip();
        if (trimmed.length() > MAX_BODY_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Messages must be at most " + MAX_BODY_LENGTH + " characters.");
        }
        return trimmed;
    }

    static String autoReply(String customerId, String message) {
        String lower = message.toLowerCase(Locale.ROOT);
        if (lower.contains("bill") || lower.contains("pay") || lower.contains("card")) {
            return "Sri Tel Care: You can view and pay your bills using a credit or debit card in the Billing tab. Let me know if you need help with a specific billing period.";
        }
        if (lower.contains("roam")) {
            return "Sri Tel Care: International roaming can be activated or deactivated anytime under Services. If a request is pending, use Retry request once provisioning is back.";
        }
        if (lower.contains("tone") || lower.contains("ring")) {
            return "Sri Tel Care: You can personalize or remove your Ring-in Tone from the catalogue in the Services tab.";
        }
        if (lower.contains("data") || lower.contains("top-up") || lower.contains("top up") || lower.contains("gb")) {
            return "Sri Tel Care: You can add repeatable 1 GB data top-up packs under Services. Each confirmed top-up also appears in Alerts.";
        }
        if (lower.contains("password") || lower.contains("login") || lower.contains("sign in")) {
            return "Sri Tel Care: You can change your password under Account, or recover it with a verification code from the Sign-in page.";
        }
        if (lower.contains("disconnect") || lower.contains("issue") || lower.contains("alert")) {
            return "Sri Tel Care: Recent billing, service issue, and disconnection notifications are listed in your Alerts tab. An agent has noted your inquiry for " + customerId + ".";
        }
        return "Sri Tel Care: Thanks for contacting Sri-Care support (" + customerId + "). A customer care agent has received your message and can follow up here.";
    }
}
