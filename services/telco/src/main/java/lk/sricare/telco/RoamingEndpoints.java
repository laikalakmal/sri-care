package lk.sricare.telco;

import java.util.List;
import java.util.Map;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/services")
@ConditionalOnProperty(name = "sri.telco-enabled", havingValue = "true")
class RoamingEndpoints {
    private final RoamingService roaming;

    RoamingEndpoints(RoamingService roaming) {
        this.roaming = roaming;
    }

    record Update(Boolean active) {}

    @GetMapping
    ResponseEntity<List<RoamingService.View>> services(@AuthenticationPrincipal Jwt customer) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(List.of(roaming.read(customer.getSubject())));
    }

    @PutMapping("/{serviceId}")
    ResponseEntity<?> update(@AuthenticationPrincipal Jwt customer, @PathVariable String serviceId,
                             @RequestBody Update request) {
        if (!RoamingService.ID.equals(serviceId)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if (request.active() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);

        var change = roaming.change(customer.getSubject(), request.active());
        if (change.rejected()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).cacheControl(CacheControl.noStore())
                    .body(Map.of("message", "The provider declined this change. Try again later."));
        }
        return ResponseEntity.status(change.service().pendingActive() == null ? HttpStatus.OK : HttpStatus.ACCEPTED)
                .cacheControl(CacheControl.noStore()).body(change.service());
    }
}
