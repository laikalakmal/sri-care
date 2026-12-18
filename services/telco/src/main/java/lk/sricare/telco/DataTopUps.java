package lk.sricare.telco;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
class DataTopUps {
    private static final int PACK_MB = 1000;
    private final JdbcClient db;
    private final TransactionTemplate tx;
    private final ProvisioningClient provisioning;

    DataTopUps(JdbcClient db, TransactionTemplate tx, ProvisioningClient provisioning) {
        this.db = db;
        this.tx = tx;
        this.provisioning = provisioning;
    }

    record Summary(int packDataMb, long addedDataMb, UUID pendingOperationId) {}
    record Result(UUID operationId, String status, UUID eventId, Summary summary) {}
    private record Operation(int dataMb, boolean applied, UUID eventId) {}

    Summary summary(String customerId) {
        return db.sql("""
                select coalesce(sum(data_mb) filter (where confirmed_at is not null), 0) as added_data_mb,
                       (array_agg(operation_id) filter (where confirmed_at is null))[1] as pending_operation_id
                from data_top_up where customer_id = ?
                """).param(customerId).query((row, index) -> new Summary(PACK_MB, row.getLong("added_data_mb"),
                        row.getObject("pending_operation_id", UUID.class))).single();
    }

    Result apply(String customerId, UUID operationId) {
        Operation operation = tx.execute(ignored -> {
            db.sql("""
                    insert into data_top_up(customer_id, operation_id, data_mb, event_id) values (?, ?, ?, ?)
                    on conflict do nothing
                    """).params(customerId, operationId, PACK_MB, UUID.randomUUID()).update();
            return db.sql("""
                    select data_mb, event_id, confirmed_at is not null as applied
                    from data_top_up where customer_id = ? and operation_id = ?
                    """).params(customerId, operationId)
                    .query((row, index) -> new Operation(row.getInt("data_mb"), row.getBoolean("applied"),
                            row.getObject("event_id", UUID.class)))
                    .optional().orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT,
                            "Resolve the pending top-up first."));
        });

        if (!operation.applied() && provisioning.topUp(customerId, operationId, operation.dataMb())) {
            tx.executeWithoutResult(ignored -> {
                int confirmed = db.sql("""
                        update data_top_up set confirmed_at = now()
                        where customer_id = ? and operation_id = ? and confirmed_at is null
                        """).params(customerId, operationId).update();
                if (confirmed == 1) {
                    db.sql("""
                            insert into service_outbox(event_id, customer_id, service_id, active, data_mb)
                            values (?, ?, 'data-top-up', true, ?)
                            """).params(operation.eventId(), customerId, operation.dataMb()).update();
                }
            });
        }

        Summary current = summary(customerId);
        boolean pending = operationId.equals(current.pendingOperationId());
        return new Result(operationId, pending ? "PENDING" : "APPLIED", pending ? null : operation.eventId(), current);
    }
}
