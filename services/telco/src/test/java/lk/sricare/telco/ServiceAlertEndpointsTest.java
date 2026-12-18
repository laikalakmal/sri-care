package lk.sricare.telco;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;

class ServiceAlertEndpointsTest {
    @Test
    void rejectsMissingOrWrongProvisioningKey() {
        var endpoints = new ServiceAlertEndpoints(null, "test-key");
        var request = new ServiceAlertEndpoints.AlertRequest("CUST-001", "international-roaming", "SERVICE_ISSUE", null);

        var missing = assertThrows(ResponseStatusException.class, () -> endpoints.publish(null, request));
        assertEquals(HttpStatus.UNAUTHORIZED, missing.getStatusCode());

        var wrong = assertThrows(ResponseStatusException.class, () -> endpoints.publish("wrong-key", request));
        assertEquals(HttpStatus.UNAUTHORIZED, wrong.getStatusCode());
    }

    @Test
    void rejectsUnsupportedStatusOrBlankFields() {
        var endpoints = new ServiceAlertEndpoints(null, "test-key");

        var badStatus = assertThrows(ResponseStatusException.class, () -> endpoints.publish("test-key",
                new ServiceAlertEndpoints.AlertRequest("CUST-001", "international-roaming", "ACTIVATED", null)));
        assertEquals(HttpStatus.BAD_REQUEST, badStatus.getStatusCode());

        var blankCustomer = assertThrows(ResponseStatusException.class, () -> endpoints.publish("test-key",
                new ServiceAlertEndpoints.AlertRequest("   ", "international-roaming", "SERVICE_ISSUE", null)));
        assertEquals(HttpStatus.BAD_REQUEST, blankCustomer.getStatusCode());
    }
}
