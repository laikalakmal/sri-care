package lk.sricare.telco;

import java.util.UUID;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
@ConditionalOnProperty(name = "sri.telco-enabled", havingValue = "true")
class RoamingService {
    static final String ID = "international-roaming";
    private static final String SELECT = """
            select active, operation_id, desired_active from service_state where customer_id = ? and service_id = ?
            """;
    private final JdbcClient db;
    private final TransactionTemplate transactions;
    private final ProvisioningClient provider;

    RoamingService(JdbcClient db, TransactionTemplate transactions, ProvisioningClient provider) {
        this.db = db;
        this.transactions = transactions;
        this.provider = provider;
    }

    record View(String serviceId, String name, boolean active, Boolean pendingActive) {}
    record Change(View service, boolean rejected) {}

    private record State(boolean active, UUID operationId, Boolean desiredActive) {
        View view() {
            return new View(ID, "International roaming", active, desiredActive);
        }
    }

    View read(String customer) {
        return db.sql(SELECT).params(customer, ID).query(State.class).optional()
                .orElse(new State(false, null, null)).view();
    }

    Change change(String customer, boolean active) {
        State reserved = transactions.execute(status -> reserve(customer, active));
        if (reserved.operationId() == null) return new Change(reserved.view(), false);

        // Keep the stored operation ID if the response is lost or the provider is unavailable.
        var result = provider.update(customer, ID, reserved.operationId(), active);
        if (result == ProvisioningClient.Result.UNCERTAIN) return new Change(read(customer), false);
        return transactions.execute(status -> finish(customer, reserved.operationId(), active, result));
    }

    private State reserve(String customer, boolean active) {
        db.sql("""
                insert into service_state(customer_id, service_id, active) values (?, ?, false)
                on conflict do nothing
                """).params(customer, ID).update();
        State state = lock(customer);
        if (state.operationId() != null) {
            if (state.desiredActive() != active) throw new ResponseStatusException(HttpStatus.CONFLICT);
            return state;
        }
        if (state.active() == active) return state;

        UUID operation = UUID.randomUUID();
        db.sql("update service_state set operation_id = ?, desired_active = ? where customer_id = ? and service_id = ?")
                .params(operation, active, customer, ID).update();
        return new State(state.active(), operation, active);
    }

    private Change finish(String customer, UUID operation, boolean active, ProvisioningClient.Result result) {
        State state = lock(customer);
        if (!operation.equals(state.operationId())) return new Change(state.view(), false);

        boolean rejected = result == ProvisioningClient.Result.REJECTED;
        boolean confirmed = rejected ? state.active() : active;
        db.sql("""
                update service_state set active = ?, operation_id = null, desired_active = null
                where customer_id = ? and service_id = ?
                """).params(confirmed, customer, ID).update();
        if (!rejected) {
            db.sql("insert into telco_outbox(event_id, customer_id, service_id, active) values (?, ?, ?, ?)")
                    .params(operation, customer, ID, confirmed).update();
        }
        return new Change(new State(confirmed, null, null).view(), rejected);
    }

    private State lock(String customer) {
        return db.sql(SELECT + " for update").params(customer, ID).query(State.class).single();
    }
}
