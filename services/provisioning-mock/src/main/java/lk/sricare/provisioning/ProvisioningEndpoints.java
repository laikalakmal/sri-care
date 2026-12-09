package lk.sricare.provisioning;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/internal/subscribers/{customerId}/services/{serviceId}")
@ConditionalOnProperty(name = "sri.provisioning-enabled", havingValue = "true")
class ProvisioningEndpoints {
    private final JdbcClient db;
    private final TransactionTemplate transactions;
    private final byte[] key;
    private final String demoMode;

    ProvisioningEndpoints(JdbcClient db, TransactionTemplate transactions,
                         @Value("${sri.provisioning-key}") String key,
                         @Value("${sri.provisioning-mode:normal}") String demoMode) {
        if (key.isBlank() || !java.util.Set.of("normal", "reject", "timeout-after-apply").contains(demoMode)) {
            throw new IllegalArgumentException("Provisioning key or demo mode is invalid");
        }
        this.db = db;
        this.transactions = transactions;
        this.key = key.getBytes(StandardCharsets.UTF_8);
        this.demoMode = demoMode;
    }

    record Update(UUID operationId, Boolean active) {}
    record State(boolean active) {}
    private record Operation(String customerId, String serviceId, boolean active, boolean accepted) {}
    private record Outcome(boolean accepted, boolean firstAttempt) {}

    @GetMapping
    State read(@PathVariable String customerId, @PathVariable String serviceId,
               @RequestHeader("X-Sri-Provisioning-Key") String provided) {
        authorize(provided);
        boolean active = db.sql("select active from provisioned_service where customer_id = ? and service_id = ?")
                .params(customerId, serviceId).query(Boolean.class).optional().orElse(false);
        return new State(active);
    }

    @PutMapping
    State update(@PathVariable String customerId, @PathVariable String serviceId,
                 @RequestHeader("X-Sri-Provisioning-Key") String provided, @RequestBody Update request) {
        authorize(provided);
        if (request.operationId() == null || request.active() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        var outcome = transactions.execute(status -> apply(customerId, serviceId, request));
        if (!outcome.accepted()) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT);
        }
        if (outcome.firstAttempt() && demoMode.equals("timeout-after-apply")) {
            // Delay the original response after committing the result. Retries return the stored outcome.
            try {
                Thread.sleep(3000);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }
        return new State(request.active());
    }

    private Outcome apply(String customerId, String serviceId, Update request) {
        db.sql("""
                insert into provisioned_service(customer_id, service_id, active) values (?, ?, false)
                on conflict do nothing
                """).params(customerId, serviceId).update();
        db.sql("select active from provisioned_service where customer_id = ? and service_id = ? for update")
                .params(customerId, serviceId).query(Boolean.class).single();

        boolean accepted = !demoMode.equals("reject");
        int inserted = db.sql("""
                insert into provisioning_operation(id, customer_id, service_id, active, accepted) values (?, ?, ?, ?, ?)
                on conflict (id) do nothing
                """).params(request.operationId(), customerId, serviceId, request.active(), accepted).update();
        if (inserted == 0) {
            var existing = db.sql("select customer_id, service_id, active, accepted from provisioning_operation where id = ?")
                    .param(request.operationId()).query(Operation.class).single();
            if (!existing.customerId().equals(customerId) || !existing.serviceId().equals(serviceId)
                    || existing.active() != request.active()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT);
            }
            return new Outcome(existing.accepted(), false);
        }
        if (accepted) {
            db.sql("update provisioned_service set active = ? where customer_id = ? and service_id = ?")
                    .params(request.active(), customerId, serviceId).update();
        }
        return new Outcome(accepted, true);
    }

    private void authorize(String provided) {
        if (!MessageDigest.isEqual(key, provided.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }
}
