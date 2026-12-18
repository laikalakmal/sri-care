package lk.sricare;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
@ConditionalOnProperty(name = "sri.role", havingValue = "billing")
class Billing {
    private final JdbcClient db;
    private final TransactionTemplate tx;
    private final CheckoutClient checkout;

    Billing(JdbcClient db, TransactionTemplate tx, CheckoutClient checkout) {
        this.db = db;
        this.tx = tx;
        this.checkout = checkout;
    }

    record Bill(UUID id, String customerId, String period, LocalDate issuedOn, LocalDate dueOn,
                BigDecimal amount, String currency, String status) {
        BillView view() { return new BillView(id, period, issuedOn, dueOn, amount.toPlainString(), currency, status); }
    }
    record BillView(UUID billId, String period, LocalDate issuedOn, LocalDate dueOn,
                    String amount, String currency, String status) {}
    record Payment(UUID id, UUID billId, BigDecimal amount, String currency, String status,
                   UUID providerId, String checkoutUrl, String cardType) {
        PaymentView view() { return new PaymentView(id, billId, status, checkoutUrl, cardType); }
    }
    record PaymentView(UUID paymentId, UUID billId, String status, String checkoutUrl, String cardType) {}

    private static final String BILLS = """
            select id, customer_id, period, issued_on, due_on, amount, currency, status from bill
            """;
    private static final String PAYMENTS = """
            select id, bill_id, amount, currency, status, provider_id, checkout_url, card_type from payment
            """;

    List<BillView> bills(String customerId) {
        return db.sql(BILLS + " where customer_id = ? order by period desc")
                .param(customerId).query(Bill.class).list().stream().map(Bill::view).toList();
    }

    BillView bill(String customerId, UUID id) {
        return ownedBill(id, customerId, false).view();
    }

    PaymentView pay(String customerId, UUID id) {
        Payment payment = tx.execute(ignored -> {
            Bill bill = ownedBill(id, customerId, true);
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
            checkout.open(payment.id(), payment.amount(), payment.currency()).ifPresent(session -> db.sql("""
                    update payment set provider_id = ?, checkout_url = ?, updated_at = now()
                    where id = ? and (provider_id is null or provider_id = ?)
                    """).params(session.providerPaymentId(), session.checkoutUrl(), payment.id(),
                    session.providerPaymentId()).update());
        }
        return findPayment(payment.id()).view();
    }

    PaymentView payment(String customerId, UUID id) {
        Payment payment = findPayment(id);
        ownedBill(payment.billId(), customerId, false);
        return payment.view();
    }

    void applyCallback(Wire.Callback event) {
        tx.executeWithoutResult(ignored -> {
            Payment initial = findPayment(event.orderId());
            db.sql("select id from bill where id = ? for update").param(initial.billId()).query(UUID.class).single();
            Payment payment = findPayment(event.orderId());
            if (!payment.currency().equals(event.currency()) || payment.amount().compareTo(event.amount()) != 0
                    || payment.providerId() != null && !payment.providerId().equals(event.providerPaymentId())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Callback does not match the order");
            }
            int recorded = db.sql("""
                    insert into callback_receipt(id,payment_id,outcome,card_type)
                    values (?,?,?,?) on conflict(id) do nothing
                    """).params(event.eventId(), payment.id(), event.outcome(), event.cardType()).update();
            if (recorded == 0 || !payment.status().equals("PENDING")) {
                return;
            }
            db.sql("update payment set status = ?, provider_id = ?, card_type = ?, updated_at = now() where id = ?")
                    .params(event.outcome(), event.providerPaymentId(), event.cardType(), payment.id()).update();
            if (event.outcome().equals("SUCCEEDED")) {
                db.sql("update bill set status = 'PAID' where id = ?").param(payment.billId()).update();
            }
        });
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
