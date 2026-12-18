package lk.sricare;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@ConditionalOnProperty(name = "sri.role", havingValue = "billing")
class OverdueBillingMonitor {
    private final JdbcClient db;
    private final TransactionTemplate tx;
    private final ObjectMapper json;

    OverdueBillingMonitor(JdbcClient db, TransactionTemplate tx, ObjectMapper json) {
        this.db = db;
        this.tx = tx;
        this.json = json;
    }

    record OverdueBill(UUID id, String customerId, String period, LocalDate dueOn) {}

    @Scheduled(fixedDelayString = "${sri.overdue-check-ms:30000}")
    void scheduledCheck() {
        try {
            int notified = notifyOverdueBills(LocalDate.now());
            if (notified > 0) {
                LoggerFactory.getLogger(getClass()).info("Queued {} overdue disconnection alert(s)", notified);
            }
        } catch (Exception failure) {
            LoggerFactory.getLogger(getClass()).warn("Overdue bill check deferred: {}", failure.getClass().getSimpleName());
        }
    }

    int notifyOverdueBills(LocalDate asOf) {
        Integer count = tx.execute(ignored -> {
            var overdue = db.sql("""
                    select id, customer_id, period, due_on from bill
                    where status = 'UNPAID' and due_on < ? and disconnection_notified_at is null
                    order by due_on, id limit 50 for update skip locked
                    """).param(asOf).query(OverdueBill.class).list();
            for (OverdueBill bill : overdue) {
                UUID eventId = UUID.randomUUID();
                Wire.Event event = new Wire.Event(eventId, "ServiceStatusChanged", 1, Instant.now(), bill.customerId(),
                        Map.of("serviceId", "mobile-service", "status", "DISCONNECTION_SCHEDULED",
                                "billId", bill.id().toString(), "billingPeriod", bill.period(),
                                "dueDate", bill.dueOn().toString()));
                try {
                    db.sql("insert into billing_outbox(id,routing_key,payload) values (?,?,?)")
                            .params(eventId, Wire.TELCO_STATUS_KEY, json.writeValueAsString(event)).update();
                } catch (IOException invalid) {
                    throw new IllegalStateException(invalid);
                }
                db.sql("update bill set disconnection_notified_at = now() where id = ?").param(bill.id()).update();
            }
            return overdue.size();
        });
        return count == null ? 0 : count;
    }
}
