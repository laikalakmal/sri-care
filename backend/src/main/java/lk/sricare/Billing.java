package lk.sricare;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

@RestController
@ConditionalOnProperty(name = "sri.role", havingValue = "billing")
class Billing implements ApplicationRunner {
    static final String EVENT_KEY = "billing.bill-issued.v1";
    private final JdbcClient db;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final RestClient provider;
    private final String secret;
    private final boolean demo;

    Billing(JdbcClient db, TransactionTemplate tx, ObjectMapper json,
            @Value("${sri.provider-url}") String providerUrl, @Value("${sri.shared-secret}") String secret,
            @Value("${sri.demo:false}") boolean demo) {
        this.db = db;
        this.tx = tx;
        this.json = json;
        this.provider = HttpClients.withTimeouts(providerUrl);
        this.secret = secret;
        this.demo = demo;
    }

    record Bill(UUID id, String customerId, String period, LocalDate issuedOn, LocalDate dueOn,
                BigDecimal amount, String currency, String status) {
        BillView view() { return new BillView(id, period, issuedOn, dueOn, amount.toPlainString(), currency, status); }
    }
    record BillView(UUID billId, String period, LocalDate issuedOn, LocalDate dueOn,
                    String amount, String currency, String status) {}
    record Payment(UUID id, UUID billId, BigDecimal amount, String currency, String status,
                   UUID providerId, String checkoutUrl) {
        PaymentView view() { return new PaymentView(id, billId, status, checkoutUrl); }
    }
    record PaymentView(UUID paymentId, UUID billId, String status, String checkoutUrl) {}
    record Run(String period, int count) {}

    private static final String BILLS = """
            select id, customer_id, period, issued_on, due_on, amount, currency, status from bill
            """;
    private static final String PAYMENTS = """
            select id, bill_id, amount, currency, status, provider_id, checkout_url from payment
            """;

    @GetMapping("/api/bills")
    List<BillView> bills(@AuthenticationPrincipal Jwt customer) {
        return db.sql(BILLS + " where customer_id = ? order by period desc")
                .param(customer.getSubject()).query(Bill.class).list().stream().map(Bill::view).toList();
    }

    @GetMapping("/api/bills/{id}")
    BillView bill(@AuthenticationPrincipal Jwt customer, @PathVariable UUID id) {
        return ownedBill(id, customer.getSubject(), false).view();
    }

    @PostMapping("/api/bills/{id}/payments")
    PaymentView pay(@AuthenticationPrincipal Jwt customer, @PathVariable UUID id) {
        Payment payment = tx.execute(ignored -> {
            Bill bill = ownedBill(id, customer.getSubject(), true);
            if (bill.status().equals("PAID")) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "This bill is already paid");
            }
            return db.sql(PAYMENTS + " where bill_id = ? and status = 'PENDING'")
                    .param(id).query(Payment.class).optional().orElseGet(() -> {
                        UUID paymentId = UUID.randomUUID();
                        db.sql("""
                                insert into payment(id,bill_id,amount,currency,status) values (?,?,?,?,'PENDING')
                                """).params(paymentId, id, bill.amount(), bill.currency()).update();
                        return findPayment(paymentId);
                    });
        });
        if (payment.checkoutUrl() == null && payment.status().equals("PENDING")) {
            Wire.Checkout checkout;
            try {
                checkout = provider.post().uri("/internal/checkout-sessions").header("X-Sri-Secret", secret)
                        .body(new Wire.CheckoutRequest(payment.id(), payment.amount(), payment.currency()))
                        .retrieve().body(Wire.Checkout.class);
            } catch (RestClientException unavailable) {
                return findPayment(payment.id()).view();
            }
            if (checkout != null && checkout.providerPaymentId() != null && checkout.checkoutUrl() != null) {
                db.sql("""
                        update payment set provider_id = ?, checkout_url = ?, updated_at = now()
                        where id = ? and (provider_id is null or provider_id = ?)
                        """).params(checkout.providerPaymentId(), checkout.checkoutUrl(), payment.id(),
                        checkout.providerPaymentId()).update();
            }
        }
        return findPayment(payment.id()).view();
    }

    @GetMapping("/api/payments/{id}")
    PaymentView payment(@AuthenticationPrincipal Jwt customer, @PathVariable UUID id) {
        Payment payment = findPayment(id);
        ownedBill(payment.billId(), customer.getSubject(), false);
        return payment.view();
    }

    @PostMapping("/internal/payment-callbacks/mock")
    void callback(@RequestHeader("X-Sri-Timestamp") long time, @RequestHeader("X-Sri-Signature") String signature,
                  @RequestBody byte[] payload) throws IOException {
        if (!Wire.valid(secret, time, payload, signature, Instant.now())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        Wire.Callback event;
        try {
            event = json.readValue(payload, Wire.Callback.class);
        } catch (IOException malformed) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        if (event.eventId() == null || event.orderId() == null || event.providerPaymentId() == null
                || event.amount() == null || event.outcome() == null
                || !List.of("SUCCEEDED", "FAILED", "CANCELLED").contains(event.outcome())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        tx.executeWithoutResult(ignored -> {
            Payment initial = findPayment(event.orderId());
            db.sql("select id from bill where id = ? for update").param(initial.billId()).query(UUID.class).single();
            Payment payment = findPayment(event.orderId());
            if (!payment.currency().equals(event.currency()) || payment.amount().compareTo(event.amount()) != 0
                    || payment.providerId() != null && !payment.providerId().equals(event.providerPaymentId())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Callback does not match the order");
            }
            int recorded = db.sql("""
                    insert into callback_receipt(id,payment_id,outcome) values (?,?,?) on conflict(id) do nothing
                    """).params(event.eventId(), payment.id(), event.outcome()).update();
            if (recorded == 0 || !payment.status().equals("PENDING")) {
                return;
            }
            db.sql("update payment set status = ?, provider_id = ?, updated_at = now() where id = ?")
                    .params(event.outcome(), event.providerPaymentId(), payment.id()).update();
            if (event.outcome().equals("SUCCEEDED")) {
                db.sql("update bill set status = 'PAID' where id = ?").param(payment.billId()).update();
            }
        });
    }

    @PostMapping("/internal/demo/bill-runs")
    Map<String, Integer> runBills(@RequestHeader("X-Sri-Secret") String provided, @RequestBody Run request) {
        if (!demo || !Wire.same(secret, provided)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        YearMonth period;
        try {
            period = YearMonth.parse(request.period());
        } catch (RuntimeException badPeriod) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use a period such as 2027-01");
        }
        if (request.count() < 1 || request.count() > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Count must be between 1 and 100");
        }
        int inserted = 0;
        for (int customer = 1; customer <= request.count(); customer++) {
            if (insertBill("CUST-%03d".formatted(customer), period, "UNPAID", true)) {
                inserted++;
            }
        }
        return Map.of("created", inserted);
    }

    @Override
    public void run(ApplicationArguments args) {
        if (demo) {
            insertBill("CUST-001", YearMonth.of(2026, 11), "PAID", false);
            insertBill("CUST-001", YearMonth.of(2026, 12), "UNPAID", false);
            insertBill("CUST-002", YearMonth.of(2026, 12), "UNPAID", false);
        }
    }

    private boolean insertBill(String customer, YearMonth period, String status, boolean event) {
        UUID id = UUID.nameUUIDFromBytes((customer + ":" + period).getBytes(StandardCharsets.UTF_8));
        return Boolean.TRUE.equals(tx.execute(ignored -> {
            LocalDate due = period.atDay(20);
            int count = db.sql("""
                    insert into bill(id,customer_id,period,issued_on,due_on,amount,currency,status)
                    values (?,?,?,?,?,1750.00,'LKR',?) on conflict(customer_id,period) do nothing
                    """).params(id, customer, period.toString(), period.atDay(1), due, status).update();
            if (count == 1 && event) {
                Wire.Event issued = new Wire.Event(UUID.randomUUID(), "BillIssued", 1, Instant.now(), customer,
                        Map.of("billId", id.toString(), "billingPeriod", period.toString(), "dueDate", due.toString()));
                try {
                    db.sql("insert into billing_outbox(id,routing_key,payload) values (?,?,?)")
                            .params(issued.eventId(), EVENT_KEY, json.writeValueAsString(issued)).update();
                } catch (IOException invalid) {
                    throw new IllegalStateException(invalid);
                }
            }
            return count == 1;
        }));
    }

    private Bill ownedBill(UUID id, String customer, boolean lock) {
        return db.sql(BILLS + " where id = ? and customer_id = ?" + (lock ? " for update" : ""))
                .params(id, customer).query(Bill.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private Payment findPayment(UUID id) {
        return db.sql(PAYMENTS + " where id = ?").param(id).query(Payment.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
}
