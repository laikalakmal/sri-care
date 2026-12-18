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
    static final String ROAMING_ID = "international-roaming";
    private final ServiceProvisioning services;
    private final DataTopUps dataTopUps;

    ServiceEndpoints(ServiceProvisioning services, DataTopUps dataTopUps) {
        this.services = services;
        this.dataTopUps = dataTopUps;
    }

    record DesiredState(Boolean active, String toneId) {}
    record ServiceView(String serviceId, String name, boolean active, String status, UUID operationId,
                       Boolean requestedActive, UUID eventId, String toneId, String requestedToneId,
                       List<RingInTone> tones) {}

    @GetMapping("/api/services")
    List<ServiceView> list(@AuthenticationPrincipal Jwt customer) {
        String customerId = customer.getSubject();
        return List.of(view(ROAMING_ID, services.read(customerId, ROAMING_ID), null),
                view(RingInTone.SERVICE_ID, services.read(customerId, RingInTone.SERVICE_ID), null));
    }

    @PutMapping("/api/services/{serviceId}")
    ResponseEntity<ServiceView> update(@AuthenticationPrincipal Jwt customer, @PathVariable String serviceId,
                                       @RequestBody DesiredState desired) {
        boolean ringInTone = RingInTone.SERVICE_ID.equals(serviceId);
        if (!ringInTone && !ROAMING_ID.equals(serviceId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Service unavailable.");
        }
        if (desired.active() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Provide the desired active state.");
        }
        if (ringInTone && desired.active()) {
            if (RingInTone.CATALOGUE.stream().noneMatch(tone -> tone.id().equals(desired.toneId()))) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a tone from the catalogue.");
            }
        } else if (desired.toneId() != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "This request does not accept a tone.");
        }
        var configuration = new ServiceProvisioning.Configuration(desired.active(), desired.toneId());
        var result = services.change(customer.getSubject(), serviceId, configuration);
        var view = view(serviceId, result.state(), result.eventId());
        return ResponseEntity.status(view.operationId() == null ? HttpStatus.OK : HttpStatus.ACCEPTED).body(view);
    }

    @GetMapping("/api/services/data-top-ups")
    DataTopUps.Summary dataTopUps(@AuthenticationPrincipal Jwt customer) {
        return dataTopUps.summary(customer.getSubject());
    }

    @PutMapping("/api/services/data-top-ups/{operationId}")
    ResponseEntity<DataTopUps.Result> applyTopUp(@AuthenticationPrincipal Jwt customer, @PathVariable UUID operationId) {
        var result = dataTopUps.apply(customer.getSubject(), operationId);
        return ResponseEntity.status("PENDING".equals(result.status()) ? HttpStatus.ACCEPTED : HttpStatus.OK)
                .body(result);
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String, String>> rejected(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode()).body(Map.of("message", error.getReason()));
    }

    private ServiceView view(String serviceId, ServiceProvisioning.State state, UUID eventId) {
        boolean ringInTone = RingInTone.SERVICE_ID.equals(serviceId);
        var confirmed = state.confirmed();
        var requested = state.requested();
        String status = requested != null ? "PENDING" : confirmed.active() ? "ACTIVE" : "INACTIVE";
        return new ServiceView(serviceId, ringInTone ? "Ring-in tone" : "International roaming",
                confirmed.active(), status, state.operationId(), requested == null ? null : requested.active(),
                eventId, confirmed.toneId(), requested == null ? null : requested.toneId(),
                ringInTone ? RingInTone.CATALOGUE : List.of());
    }
}
