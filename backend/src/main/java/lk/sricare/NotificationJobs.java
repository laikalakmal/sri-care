package lk.sricare;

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
            case "billing.bill-issued.v1" -> {
                if (!"BillIssued".equals(event.type()) || !data.keySet().containsAll(Set.of("billId", "billingPeriod", "dueDate"))) {
                    throw new IllegalArgumentException("Invalid billing event");
                }
                yield "Your bill for " + data.get("billingPeriod") + " is due on " + data.get("dueDate");
            }
            case "telco.service-status-changed.v1" -> {
                String status = data.get("status");
                if (!"ServiceStatusChanged".equals(event.type()) || data.get("serviceId") == null || status == null
                        || !List.of("ACTIVATED", "DEACTIVATED", "SERVICE_ISSUE", "DISCONNECTION_SCHEDULED").contains(status)) {
                    throw new IllegalArgumentException("Invalid telco event");
                }
                yield switch (status) {
                    case "ACTIVATED" -> data.get("serviceId") + " is active";
                    case "DEACTIVATED" -> data.get("serviceId") + " is inactive";
                    case "SERVICE_ISSUE" -> "Service issue for " + data.get("serviceId");
                    default -> "Disconnection scheduled for " + data.get("serviceId");
                };
            }
            default -> throw new IllegalArgumentException("Unknown routing key");
        };
    }

    static List<String> channels(String customer) {
        return "CUST-002".equals(customer) ? List.of("EMAIL", "SMS") : List.of("EMAIL", "SMS", "PUSH");
    }
}
