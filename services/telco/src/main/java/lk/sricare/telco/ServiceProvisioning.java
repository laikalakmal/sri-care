package lk.sricare.telco;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
class ServiceProvisioning {
    private static final Configuration INACTIVE = new Configuration(false, null);
    private final JdbcClient db;
    private final TransactionTemplate tx;
    private final ProvisioningClient provisioning;

    ServiceProvisioning(JdbcClient db, TransactionTemplate tx, ProvisioningClient provisioning) {
        this.db = db;
        this.tx = tx;
        this.provisioning = provisioning;
    }

    record Configuration(boolean active, String toneId) {}
    record State(Configuration confirmed, UUID operationId, Configuration requested) {}
    record Result(State state, UUID eventId) {}

    State read(String customerId, String serviceId) {
        return state(customerId, serviceId, false);
    }

    Result change(String customerId, String serviceId, Configuration desired) {
        State operation = tx.execute(status -> {
            db.sql("""
                    insert into service_state(customer_id, service_id, active) values (?, ?, false)
                    on conflict (customer_id, service_id) do nothing
                    """).params(customerId, serviceId).update();
            State current = state(customerId, serviceId, true);
            if (current.operationId() != null) {
                if (!current.requested().equals(desired)) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Resolve the pending request first.");
                }
                return current;
            }
            if (current.confirmed().equals(desired)) return current;

            UUID id = UUID.randomUUID();
            db.sql("""
                    update service_state set operation_id=?, requested_active=?, requested_tone_id=?
                    where customer_id=? and service_id=?
                    """).params(id, desired.active(), desired.toneId(), customerId, serviceId).update();
            return new State(current.confirmed(), id, desired);
        });

        if (operation.operationId() == null) return new Result(operation, null);
        if (!provisioning.apply(customerId, serviceId, operation.operationId(), desired.active(), desired.toneId())) {
            return new Result(read(customerId, serviceId), null);
        }

        return tx.execute(status -> {
            State current = state(customerId, serviceId, true);
            UUID id = operation.operationId();
            if (!id.equals(current.operationId())) {
                // Another request may have completed this same operation while the vendor was responding.
                return new Result(current, null);
            }
            db.sql("""
                    update service_state set active=?, tone_id=?, operation_id=null,
                        requested_active=null, requested_tone_id=null
                    where customer_id=? and service_id=?
                    """).params(desired.active(), desired.toneId(), customerId, serviceId).update();
            db.sql("insert into service_outbox(event_id, customer_id, service_id, active, tone_id) values (?,?,?,?,?)")
                    .params(id, customerId, serviceId, desired.active(), desired.toneId()).update();
            return new Result(new State(desired, null, null), id);
        });
    }

    private State state(String customerId, String serviceId, boolean forUpdate) {
        String query = """
                select active, tone_id, operation_id, requested_active, requested_tone_id
                from service_state where customer_id=? and service_id=?
                """;
        return db.sql(forUpdate ? query + " for update" : query).params(customerId, serviceId)
                .query((row, index) -> {
                    var confirmed = new Configuration(row.getBoolean("active"), row.getString("tone_id"));
                    var operationId = row.getObject("operation_id", UUID.class);
                    var requested = operationId == null ? null :
                            new Configuration(row.getBoolean("requested_active"), row.getString("requested_tone_id"));
                    return new State(confirmed, operationId, requested);
                }).optional().orElse(new State(INACTIVE, null, null));
    }
}
