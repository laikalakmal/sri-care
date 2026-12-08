package lk.sricare;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@ConditionalOnProperty(name = "sri.role", havingValue = "billing")
class BillIssuance implements ApplicationRunner {
    private final JdbcClient db;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final boolean demo;

    BillIssuance(JdbcClient db, TransactionTemplate tx, ObjectMapper json,
                 @Value("${sri.demo:false}") boolean demo) {
        this.db = db;
        this.tx = tx;
        this.json = json;
        this.demo = demo;
    }

    int issue(YearMonth period, int count) {
        int inserted = 0;
        for (int customer = 1; customer <= count; customer++) {
            if (insertBill("CUST-%03d".formatted(customer), period, "UNPAID", true)) {
                inserted++;
            }
        }
        return inserted;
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
                            .params(issued.eventId(), Wire.BILL_ISSUED_KEY, json.writeValueAsString(issued)).update();
                } catch (IOException invalid) {
                    throw new IllegalStateException(invalid);
                }
            }
            return count == 1;
        }));
    }
}
