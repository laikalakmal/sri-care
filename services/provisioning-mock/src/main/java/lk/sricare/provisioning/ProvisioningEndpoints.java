package lk.sricare.provisioning;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/internal/subscribers/{customerId}")
class ProvisioningEndpoints {
    private static final String KEY_HEADER = "X-Sri-Provisioning-Key";
    private final JdbcClient db;
    private final TransactionTemplate tx;
    private final byte[] key;

    ProvisioningEndpoints(JdbcClient db, TransactionTemplate tx, @Value("${sri.provisioning-key}") String key) {
        if (key.isBlank()) throw new IllegalArgumentException("SRI_PROVISIONING_KEY must be configured");
        this.db = db;
        this.tx = tx;
        this.key = key.getBytes(StandardCharsets.UTF_8);
    }

    record Change(UUID operationId, Boolean active, String toneId) {}
    record State(boolean active, String toneId) {}
    record TopUp(int dataMb) {}
    record TopUpReceipt(UUID operationId, int dataMb) {}

    @GetMapping("/services/{serviceId}")
    State read(@PathVariable String customerId, @PathVariable String serviceId,
               @RequestHeader(value = KEY_HEADER, required = false) String supplied) {
        authenticate(supplied);
        return db.sql("select active, tone_id from provisioned_service where customer_id=? and service_id=?")
                .params(customerId, serviceId)
                .query((row, index) -> new State(row.getBoolean("active"), row.getString("tone_id")))
                .optional().orElse(new State(false, null));
    }

    @PutMapping("/services/{serviceId}")
    Change update(@PathVariable String customerId, @PathVariable String serviceId, @RequestBody Change change,
                  @RequestHeader(value = KEY_HEADER, required = false) String supplied) {
        authenticate(supplied);
        if (change.operationId() == null || change.active() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Provide an operation ID and the desired state.");
        }
        boolean requiresTone = "ring-in-tone".equals(serviceId) && change.active();
        if (requiresTone != (change.toneId() != null) || (requiresTone && change.toneId().isBlank())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid tone for the desired state.");
        }

        return tx.execute(status -> {
            db.sql("""
                    insert into provisioned_service(customer_id, service_id, active) values (?, ?, false)
                    on conflict (customer_id, service_id) do nothing
                    """).params(customerId, serviceId).update();
            db.sql("select active from provisioned_service where customer_id=? and service_id=? for update")
                    .params(customerId, serviceId).query(Boolean.class).single();
            var receipt = db.sql("""
                    select active, tone_id from provisioning_receipt
                    where customer_id=? and service_id=? and operation_id=?
                    """).params(customerId, serviceId, change.operationId())
                    .query((row, index) -> new Change(change.operationId(), row.getBoolean("active"),
                            row.getString("tone_id"))).optional();
            if (receipt.isPresent()) {
                if (!receipt.get().equals(change)) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Operation ID is already in use.");
                }
                return receipt.get();
            }

            db.sql("update provisioned_service set active=?, tone_id=? where customer_id=? and service_id=?")
                    .params(change.active(), change.toneId(), customerId, serviceId).update();
            db.sql("""
                    insert into provisioning_receipt(customer_id,service_id,operation_id,active,tone_id)
                    values (?,?,?,?,?)
                    """).params(customerId, serviceId, change.operationId(), change.active(), change.toneId()).update();
            return change;
        });
    }

    @PutMapping("/data-top-ups/{operationId}")
    TopUpReceipt topUp(@PathVariable String customerId, @PathVariable UUID operationId, @RequestBody TopUp request,
                       @RequestHeader(value = KEY_HEADER, required = false) String supplied) {
        authenticate(supplied);
        if (request.dataMb() != 1000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose the 1 GB pack.");
        }

        db.sql("""
                insert into provisioned_data_top_up(customer_id, operation_id, data_mb) values (?, ?, ?)
                on conflict (customer_id, operation_id) do nothing
                """).params(customerId, operationId, request.dataMb()).update();
        int allocated = db.sql("select data_mb from provisioned_data_top_up where customer_id = ? and operation_id = ?")
                .params(customerId, operationId).query(Integer.class).single();
        return new TopUpReceipt(operationId, allocated);
    }

    private void authenticate(String supplied) {
        if (supplied == null || !MessageDigest.isEqual(key, supplied.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
    }
}
