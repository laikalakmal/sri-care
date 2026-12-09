package lk.sricare.telco;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
class ServiceEndpoints {
    private final RoamingService roaming;

    ServiceEndpoints(RoamingService roaming) {
        this.roaming = roaming;
    }

    record DesiredState(Boolean active) {}
    record ServiceView(String serviceId, String name, boolean active, String status, UUID operationId,
                       Boolean requestedActive, UUID eventId) {}

    @GetMapping("/api/services")
    List<ServiceView> list(@AuthenticationPrincipal Jwt customer) {
        return List.of(view(roaming.read(customer.getSubject()), null));
    }

    @PutMapping("/api/services/{serviceId}")
    ResponseEntity<ServiceView> update(@AuthenticationPrincipal Jwt customer, @PathVariable String serviceId,
                                       @RequestBody DesiredState desired) {
        if (!RoamingService.ID.equals(serviceId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Service unavailable.");
        }
        if (desired.active() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Provide the desired active state.");
        }
        var result = roaming.change(customer.getSubject(), desired.active());
        var view = view(result.state(), result.eventId());
        return ResponseEntity.status(view.operationId() == null ? HttpStatus.OK : HttpStatus.ACCEPTED).body(view);
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String, String>> rejected(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode()).body(Map.of("message", error.getReason()));
    }

    private ServiceView view(RoamingService.State state, UUID eventId) {
        String status = state.operationId() != null ? "PENDING" : state.active() ? "ACTIVE" : "INACTIVE";
        return new ServiceView(RoamingService.ID, "International roaming", state.active(), status,
                state.operationId(), state.requestedActive(), eventId);
    }
}
