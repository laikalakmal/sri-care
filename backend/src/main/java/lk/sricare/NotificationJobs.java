package lk.sricare;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class NotificationJobs {
    private NotificationJobs() {}

    static String message(String routingKey, Wire.Event event) {
        if (event == null || event.version() != 1 || event.eventId() == null || event.occurredAt() == null
                || event.customerId() == null || event.customerId().isBlank() || event.data() == null) {
            throw new IllegalArgumentException("Invalid event envelope");
        }
        Map<String, String> data = event.data();
        return switch (routingKey) {
            case Wire.BILL_ISSUED_KEY -> {
                if (!"BillIssued".equals(event.type()) || !data.keySet().containsAll(Set.of("billId", "billingPeriod", "dueDate"))) {
                    throw new IllegalArgumentException("Invalid billing event");
                }
                yield "Your bill for " + data.get("billingPeriod") + " is due on " + data.get("dueDate");
            }
            case Wire.TELCO_STATUS_KEY -> {
                String status = data.get("status");
                String service = data.get("serviceId");
                if (!"ServiceStatusChanged".equals(event.type()) || service == null || status == null
                        || !List.of("ACTIVATED", "DEACTIVATED", "SERVICE_ISSUE", "DISCONNECTION_SCHEDULED", "TOPPED_UP")
                                .contains(status)) {
                    throw new IllegalArgumentException("Invalid telco event");
                }
                if ("TOPPED_UP".equals(status)) {
                    if (!"data-top-up".equals(service)) throw new IllegalArgumentException("Invalid top-up service");
                    int dataMb = Integer.parseInt(data.get("dataMb"));
                    if (dataMb <= 0) throw new IllegalArgumentException("Invalid top-up amount");
                    yield BigDecimal.valueOf(dataMb, 3).stripTrailingZeros().toPlainString() + " GB data top-up applied";
                }
                if ("ring-in-tone".equals(service)) {
                    if ("ACTIVATED".equals(status) && data.get("toneName") != null) {
                        yield "Ring-in tone set to " + data.get("toneName");
                    }
                    if ("DEACTIVATED".equals(status)) yield "Ring-in tone removed";
                }
                yield switch (status) {
                    case "ACTIVATED" -> service + " is active";
                    case "DEACTIVATED" -> service + " is inactive";
                    case "SERVICE_ISSUE" -> "Service issue for " + service;
                    default -> data.get("billingPeriod") != null && data.get("dueDate") != null
                            ? "Disconnection scheduled due to overdue bill for " + data.get("billingPeriod")
                                    + " (due " + data.get("dueDate") + ")"
                            : "Disconnection scheduled for " + service;
                };
            }
            default -> throw new IllegalArgumentException("Unknown routing key");
        };
    }

    static List<String> channels(String customer) {
        return "CUST-002".equals(customer) ? List.of("EMAIL", "SMS") : List.of("EMAIL", "SMS", "PUSH");
    }
}
