package lk.sricare;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.HtmlUtils;

@RestController
@ConditionalOnProperty(name = "sri.role", havingValue = "mock")
class PaymentMock {
    record Session(UUID id, UUID orderId, BigDecimal amount, String currency, String outcome, UUID eventId,
                   String cardType) {}

    private static final String SESSIONS = """
            select id,order_id,amount,currency,outcome,event_id,card_type from checkout_session
            """;
    private final JdbcClient db;
    private final ObjectMapper json;
    private final RestClient billing;
    private final String secret;
    private final String publicUrl;
    private final String portalUrl;

    PaymentMock(JdbcClient db, ObjectMapper json, @Value("${sri.billing-url}") String billingUrl,
            @Value("${sri.shared-secret}") String secret, @Value("${sri.checkout-url}") String publicUrl,
            @Value("${sri.portal-url}") String portalUrl) {
        this.db = db;
        this.json = json;
        this.billing = HttpClients.withTimeouts(billingUrl);
        this.secret = secret;
        this.publicUrl = publicUrl;
        this.portalUrl = portalUrl;
    }

    @PostMapping("/internal/checkout-sessions")
    Wire.Checkout create(@RequestHeader("X-Sri-Secret") String provided, @RequestBody Wire.CheckoutRequest order) {
        if (!Wire.same(secret, provided)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        if (order.orderId() == null || order.amount() == null || order.amount().signum() <= 0
                || order.amount().scale() > 2 || !"LKR".equals(order.currency())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        db.sql("""
                insert into checkout_session(id,order_id,amount,currency) values (?,?,?,?)
                on conflict (order_id) do nothing
                """).params(UUID.randomUUID(), order.orderId(), order.amount(), order.currency()).update();
        Session session = db.sql(SESSIONS + " where order_id = ?")
                .param(order.orderId()).query(Session.class).single();
        if (session.amount().compareTo(order.amount()) != 0 || !session.currency().equals(order.currency())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        return new Wire.Checkout(session.id(), publicUrl + "/checkout/" + session.id());
    }

    @GetMapping(path = "/checkout/{id}", produces = MediaType.TEXT_HTML_VALUE)
    ResponseEntity<String> page(@PathVariable UUID id) {
        Session session = find(id);
        String actions = session.outcome() == null ? """
                <p>Use a preset test card to simulate a payment.</p>
                <form method="post">
                <fieldset>
                <legend>Payment method</legend>
                <label><input type="radio" name="cardType" value="CREDIT" required> Test credit card</label>
                <label><input type="radio" name="cardType" value="DEBIT"> Test debit card</label>
                </fieldset>
                <div class="actions">
                <button type="submit" name="outcome" value="SUCCEEDED">Approve payment</button>
                <button type="submit" name="outcome" value="FAILED">Decline</button>
                <button type="submit" name="outcome" value="CANCELLED" formnovalidate>Cancel</button>
                </div>
                </form>
                """ : "<p>Outcome recorded. <a href=\"" + HtmlUtils.htmlEscape(returnUrl(session)) + "\">Return to Sri-Care</a></p>";
        // A same-origin form submission needs its Origin for the checkout check below.
        return ResponseEntity.ok().header("Referrer-Policy", "same-origin")
                .header("Content-Security-Policy", "default-src 'none'; form-action 'self'; frame-ancestors 'none'; style-src 'unsafe-inline'")
                .cacheControl(CacheControl.noStore()).body("""
                <!doctype html><html lang="en"><meta charset="UTF-8"><meta name="viewport" content="width=device-width">
                <title>Sri-Care demo checkout</title>
                <style>
                body{font:17px system-ui;max-width:40rem;margin:8vh auto;padding:1rem;color:#162c27}
                fieldset{border:1px solid #aac6bc;border-radius:.4rem;padding:1rem;margin:1.25rem 0}
                label{display:block;padding:.4rem 0;cursor:pointer}
                .actions{display:flex;flex-wrap:wrap;gap:.5rem}
                button{font:inherit;padding:.7rem;border:1px solid #236851;background:#e9f5ef;border-radius:.4rem}
                button[value=SUCCEEDED]{background:#103d34;color:white}
                </style>
                <main><h1>Demo checkout</h1><p>Total <strong>%s %s</strong></p>%s</main></html>
                """.formatted(session.currency(), session.amount().toPlainString(), actions));
    }

    @PostMapping("/checkout/{id}")
    ResponseEntity<Void> finish(@PathVariable UUID id, @RequestParam String outcome,
                                @RequestParam(required = false) String cardType,
                                @RequestHeader(value = "Origin", required = false) String origin) {
        if (origin != null && !publicUrl.equals(origin)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        if (!List.of("SUCCEEDED", "FAILED", "CANCELLED").contains(outcome)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        if (cardType != null && !Wire.validCardType(cardType)) {
            return ResponseEntity.badRequest().build();
        }
        Session session = find(id);
        // Older checkout forms can submit without a card type. A cancellation has no card payment.
        String usedCard = "CANCELLED".equals(outcome) ? null : cardType;
        db.sql("""
                update checkout_session set outcome = ?, event_id = ?, card_type = ?
                where id = ? and outcome is null
                """).params(outcome, UUID.randomUUID(), usedCard, id).update();
        return ResponseEntity.status(HttpStatus.SEE_OTHER).location(URI.create(returnUrl(session))).build();
    }

    @Scheduled(fixedDelay = 1500)
    void deliverCallbacks() {
        List<Session> sessions = db.sql(SESSIONS + """
                where outcome is not null and not delivered and next_attempt <= now()
                order by next_attempt, id limit 10
                """).query(Session.class).list();
        for (Session session : sessions) {
            try {
                byte[] data = json.writeValueAsBytes(new Wire.Callback(session.eventId(), session.orderId(),
                        session.id(), session.outcome(), session.amount(), session.currency(), session.cardType()));
                long time = Instant.now().getEpochSecond();
                billing.post().uri("/internal/payment-callbacks/mock").contentType(MediaType.APPLICATION_JSON)
                        .header("X-Sri-Timestamp", Long.toString(time))
                        .header("X-Sri-Signature", Wire.signature(secret, time, data))
                        .body(data).retrieve().toBodilessEntity();
                db.sql("update checkout_session set delivered = true where id = ?").param(session.id()).update();
            } catch (RestClientException unavailable) {
                // Retain the event ID and let other callbacks proceed during the retry delay.
                db.sql("update checkout_session set next_attempt = now() + interval '4 seconds' where id = ?")
                        .param(session.id()).update();
            } catch (com.fasterxml.jackson.core.JsonProcessingException invalid) {
                throw new IllegalStateException(invalid);
            }
        }
    }

    private String returnUrl(Session session) {
        return portalUrl + "/bills/return?paymentId=" + session.orderId();
    }

    private Session find(UUID id) {
        return db.sql(SESSIONS + " where id = ?")
                .param(id).query(Session.class).optional().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
}
