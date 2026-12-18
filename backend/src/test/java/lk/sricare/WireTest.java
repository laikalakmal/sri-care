package lk.sricare;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WireTest {
    @Test
    void callbackAuthenticatesBodyAndFreshTimestamp() {
        Instant now = Instant.parse("2026-12-07T04:00:00Z");
        long time = now.getEpochSecond();
        byte[] payload = "{\"outcome\":\"SUCCEEDED\"}".getBytes(StandardCharsets.UTF_8);
        String signature = Wire.signature("test-secret", time, payload);
        assertTrue(Wire.valid("test-secret", time, payload, signature, now));
        assertFalse(Wire.valid("test-secret", time, payload, signature, now.plusSeconds(301)));
        assertFalse(Wire.valid("wrong-secret", time, payload, signature, now));
        assertFalse(Wire.valid("test-secret", time + 1, payload, signature, now));
        assertFalse(Wire.valid("test-secret", time, "{}".getBytes(StandardCharsets.UTF_8), signature, now));
    }

    @Test
    void buildsBillAndTelcoMessagesUsingSharedContract() {
        var bill = new Wire.Event(UUID.randomUUID(), "BillIssued", 1, Instant.now(), "CUST-001",
                Map.of("billId", UUID.randomUUID().toString(), "billingPeriod", "2027-01", "dueDate", "2027-01-20"));
        assertEquals("Your bill for 2027-01 is due on 2027-01-20",
                NotificationJobs.message(Wire.BILL_ISSUED_KEY, bill));
        var service = new Wire.Event(UUID.randomUUID(), "ServiceStatusChanged", 1, Instant.now(), "CUST-002",
                Map.of("serviceId", "international-roaming", "status", "DISCONNECTION_SCHEDULED"));
        assertEquals("Disconnection scheduled for international-roaming",
                NotificationJobs.message(Wire.TELCO_STATUS_KEY, service));
        assertEquals(3, NotificationJobs.channels(bill.customerId()).size());
        assertEquals(2, NotificationJobs.channels(service.customerId()).size());
    }

    @Test
    void rejectsMissingFieldsAndRoutingTypeMismatch() {
        var invalid = new Wire.Event(UUID.randomUUID(), "BillIssued", 1, Instant.now(), "CUST-001", Map.of());
        assertThrows(IllegalArgumentException.class, () -> NotificationJobs.message(Wire.BILL_ISSUED_KEY, invalid));
        var mismatch = new Wire.Event(UUID.randomUUID(), "ServiceStatusChanged", 1, Instant.now(), "CUST-001",
                Map.of("billId", "id", "billingPeriod", "2027-01", "dueDate", "2027-01-20"));
        assertThrows(IllegalArgumentException.class, () -> NotificationJobs.message(Wire.BILL_ISSUED_KEY, mismatch));
    }

    @Test
    void describesRingInToneUpdatesAndRemoval() {
        var updated = new Wire.Event(UUID.randomUUID(), "ServiceStatusChanged", 1, Instant.now(), "CUST-001",
                Map.of("serviceId", "ring-in-tone", "status", "ACTIVATED", "toneName", "Ocean Breeze"));
        var removed = new Wire.Event(UUID.randomUUID(), "ServiceStatusChanged", 1, Instant.now(), "CUST-001",
                Map.of("serviceId", "ring-in-tone", "status", "DEACTIVATED"));

        assertEquals("Ring-in tone set to Ocean Breeze", NotificationJobs.message(Wire.TELCO_STATUS_KEY, updated));
        assertEquals("Ring-in tone removed", NotificationJobs.message(Wire.TELCO_STATUS_KEY, removed));
    }

    @Test
    void describesConfirmedDataTopUps() {
        var topUp = new Wire.Event(UUID.randomUUID(), "ServiceStatusChanged", 1, Instant.now(), "CUST-001",
                Map.of("serviceId", "data-top-up", "status", "TOPPED_UP", "dataMb", "1000"));
        assertEquals("1 GB data top-up applied", NotificationJobs.message(Wire.TELCO_STATUS_KEY, topUp));
    }

    @Test
    void describesOverdueBillDisconnectionAlerts() {
        var overdue = new Wire.Event(UUID.randomUUID(), "ServiceStatusChanged", 1, Instant.now(), "CUST-001",
                Map.of("serviceId", "mobile-service", "status", "DISCONNECTION_SCHEDULED",
                        "billId", UUID.randomUUID().toString(), "billingPeriod", "2026-12", "dueDate", "2026-12-20"));
        assertEquals("Disconnection scheduled due to overdue bill for 2026-12 (due 2026-12-20)",
                NotificationJobs.message(Wire.TELCO_STATUS_KEY, overdue));
    }
}
