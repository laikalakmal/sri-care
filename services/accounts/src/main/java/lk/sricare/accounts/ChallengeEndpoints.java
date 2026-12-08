package lk.sricare.accounts;

import java.util.UUID;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import static lk.sricare.accounts.AccountChallenges.Purpose.REGISTER;
import static lk.sricare.accounts.AccountChallenges.Purpose.RESET;
import static lk.sricare.accounts.BrowserSessions.COOKIE;
import static lk.sricare.accounts.BrowserSessions.CSRF;
import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.NOT_FOUND;

@RestController
@Profile("demo")
@ConditionalOnProperty(name = "sri.auth-enabled", havingValue = "true")
class ChallengeEndpoints {
    private final BrowserSessions sessions;
    private final AccountChallenges challenges;

    ChallengeEndpoints(BrowserSessions sessions, AccountChallenges challenges) {
        this.sessions = sessions;
        this.challenges = challenges;
    }

    record Start(String phoneNumber) {}
    record Accepted(UUID requestId, String message) {}
    record Complete(UUID requestId, String code, String password) {}
    record DemoSms(String code) {}

    @PostMapping("/api/auth/register/start")
    ResponseEntity<Accepted> register(@RequestBody Start request,
                                     @CookieValue(name = COOKIE, required = false) String id,
                                     @RequestHeader(name = CSRF, required = false) String csrf) {
        return start(request, id, csrf, REGISTER);
    }

    @PostMapping("/api/auth/password/reset/start")
    ResponseEntity<Accepted> reset(@RequestBody Start request,
                                  @CookieValue(name = COOKIE, required = false) String id,
                                  @RequestHeader(name = CSRF, required = false) String csrf) {
        return start(request, id, csrf, RESET);
    }

    @PostMapping("/api/auth/register/complete")
    ResponseEntity<Void> registerComplete(@RequestBody Complete request,
                                         @CookieValue(name = COOKIE, required = false) String id,
                                         @RequestHeader(name = CSRF, required = false) String csrf) {
        return complete(request, id, csrf, REGISTER);
    }

    @PostMapping("/api/auth/password/reset/complete")
    ResponseEntity<Void> resetComplete(@RequestBody Complete request,
                                      @CookieValue(name = COOKIE, required = false) String id,
                                      @RequestHeader(name = CSRF, required = false) String csrf) {
        return complete(request, id, csrf, RESET);
    }

    @GetMapping("/api/demo/sms/{requestId}")
    ResponseEntity<DemoSms> inbox(@PathVariable UUID requestId,
                                 @CookieValue(name = COOKIE, required = false) String id) {
        var code = sessions.find(id).filter(session -> session.customerId() == null)
                .flatMap(session -> challenges.demoCode(requestId, id))
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "No demo message is available for this request."));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new DemoSms(code));
    }

    private ResponseEntity<Accepted> start(Start request, String id, String csrf, AccountChallenges.Purpose purpose) {
        sessions.requirePreLogin(id, csrf);
        var accepted = new Accepted(challenges.start(request.phoneNumber(), purpose, id),
                "If this number is eligible, a verification code will be sent.");
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).body(accepted);
    }

    private ResponseEntity<Void> complete(Complete request, String id, String csrf, AccountChallenges.Purpose purpose) {
        sessions.requirePreLogin(id, csrf);
        if (!challenges.complete(request.requestId(), purpose, id, request.code(), request.password())) {
            throw new ResponseStatusException(BAD_REQUEST, "The code is invalid or has expired.");
        }
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
}
