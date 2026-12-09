package lk.sricare.telco;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
class RoamingService {
    static final String ID = "international-roaming";

    private final JdbcClient db;
    private final TransactionTemplate tx;
    private final ProvisioningClient provisioning;

    RoamingService(JdbcClient db, TransactionTemplate tx, ProvisioningClient provisioning) {
        this.db = db;
        this.tx = tx;
        this.provisioning = provisioning;
    }

    record State(boolean active, UUID operationId, Boolean requestedActive) {}
    record Result(State state, UUID eventId) {}

    State read(String customerId) {
        return state(customerId, false);
    }

    Result change(String customerId, boolean desired) {
        State operation = tx.execute(status -> {
            db.sql("""
                    insert into service_state(customer_id, service_id, active) values (?, ?, false)
                    on conflict (customer_id, service_id) do nothing
                    """).params(customerId, ID).update();
            State current = state(customerId, true);
            if (current.operationId() != null) {
                if (current.requestedActive() != desired) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Resolve the pending request first.");
                }
                return current;
            }
            if (current.active() == desired) return current;

            UUID id = UUID.randomUUID();
            db.sql("update service_state set operation_id=?, requested_active=? where customer_id=? and service_id=?")
                    .params(id, desired, customerId, ID).update();
            return new State(current.active(), id, desired);
        });

        if (operation.operationId() == null) return new Result(operation, null);
        if (!provisioning.apply(customerId, ID, operation.operationId(), desired)) {
            return new Result(read(customerId), null);
        }

        return tx.execute(status -> {
            State current = state(customerId, true);
            UUID id = operation.operationId();
            if (!id.equals(current.operationId())) {
                // Another request may have completed this same operation while the vendor was responding.
                return new Result(current, null);
            }
            db.sql("""
                    update service_state set active=?, operation_id=null, requested_active=null
                    where customer_id=? and service_id=?
                    """).params(desired, customerId, ID).update();
            db.sql("insert into service_outbox(event_id, customer_id, service_id, active) values (?,?,?,?)")
                    .params(id, customerId, ID, desired).update();
            return new Result(new State(desired, null, null), id);
        });
    }

    private State state(String customerId, boolean forUpdate) {
        String query = """
                select active, operation_id, requested_active from service_state where customer_id=? and service_id=?
                """;
        return db.sql(forUpdate ? query + " for update" : query).params(customerId, ID)
                .query((row, index) -> new State(row.getBoolean("active"), row.getObject("operation_id", UUID.class),
                        row.getObject("requested_active", Boolean.class)))
                .optional().orElse(new State(false, null, null));
    }
}
