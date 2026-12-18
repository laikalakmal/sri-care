package lk.sricare;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@ConditionalOnProperty(name = "sri.role", havingValue = "billing")
class BillingEndpoints {
    private final Billing billing;
    private final BillIssuance issuance;
    private final OverdueBillingMonitor overdue;
    private final ObjectMapper json;
    private final String secret;
    private final boolean demo;

    BillingEndpoints(Billing billing, BillIssuance issuance, OverdueBillingMonitor overdue, ObjectMapper json,
                     @Value("${sri.shared-secret}") String secret, @Value("${sri.demo:false}") boolean demo) {
        this.billing = billing;
        this.issuance = issuance;
        this.overdue = overdue;
        this.json = json;
        this.secret = secret;
        this.demo = demo;
    }

    record Run(String period, int count) {}
    record OverdueCheck(String asOf) {}

    @GetMapping("/api/bills")
    List<Billing.BillView> bills(@AuthenticationPrincipal Jwt customer) {
        return billing.bills(customer.getSubject());
    }

    @GetMapping("/api/bills/{id}")
    Billing.BillView bill(@AuthenticationPrincipal Jwt customer, @PathVariable UUID id) {
        return billing.bill(customer.getSubject(), id);
    }

    @PostMapping("/api/bills/{id}/payments")
    Billing.PaymentView pay(@AuthenticationPrincipal Jwt customer, @PathVariable UUID id) {
        return billing.pay(customer.getSubject(), id);
    }

    @GetMapping("/api/payments/{id}")
    Billing.PaymentView payment(@AuthenticationPrincipal Jwt customer, @PathVariable UUID id) {
        return billing.payment(customer.getSubject(), id);
    }

    @PostMapping("/internal/payment-callbacks/mock")
    void callback(@RequestHeader("X-Sri-Timestamp") long time, @RequestHeader("X-Sri-Signature") String signature,
                  @RequestBody byte[] payload) throws IOException {
        if (!Wire.valid(secret, time, payload, signature, Instant.now())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        Wire.Callback event;
        try {
            event = json.readValue(payload, Wire.Callback.class);
        } catch (IOException malformed) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        if (event.eventId() == null || event.orderId() == null || event.providerPaymentId() == null
                || event.amount() == null || event.outcome() == null
                || !List.of("SUCCEEDED", "FAILED", "CANCELLED").contains(event.outcome())
                || (event.cardType() != null
                        && (!Wire.validCardType(event.cardType()) || "CANCELLED".equals(event.outcome())))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        billing.applyCallback(event);
    }

    @PostMapping("/internal/demo/bill-runs")
    Map<String, Integer> runBills(@RequestHeader("X-Sri-Secret") String provided, @RequestBody Run request) {
        if (!demo || !Wire.same(secret, provided)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        YearMonth period;
        try {
            period = YearMonth.parse(request.period());
        } catch (RuntimeException badPeriod) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use a period such as 2027-01");
        }
        if (request.count() < 1 || request.count() > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Count must be between 1 and 100");
        }
        return Map.of("created", issuance.issue(period, request.count()));
    }

    @PostMapping("/internal/admin/overdue-check")
    Map<String, Integer> checkOverdue(@RequestHeader(value = "X-Sri-Secret", required = false) String provided,
                                      @RequestBody(required = false) OverdueCheck request) {
        if (!Wire.same(secret, provided)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        LocalDate asOf = LocalDate.now();
        if (request != null && request.asOf() != null && !request.asOf().isBlank()) {
            try {
                asOf = LocalDate.parse(request.asOf());
            } catch (RuntimeException badDate) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use a date such as 2026-12-25");
            }
        }
        return Map.of("notified", overdue.notifyOverdueBills(asOf));
    }
}
