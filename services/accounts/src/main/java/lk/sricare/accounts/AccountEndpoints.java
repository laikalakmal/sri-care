package lk.sricare.accounts;

import java.time.Duration;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import static lk.sricare.accounts.BrowserSessions.COOKIE;
import static lk.sricare.accounts.BrowserSessions.CSRF;
import static org.springframework.http.HttpStatus.UNAUTHORIZED;

@RestController
@ConditionalOnProperty(name = "sri.auth-enabled", havingValue = "true")
class AccountEndpoints {
    private final CustomerAccounts accounts;
    private final BrowserSessions sessions;
    private final AccountIdentity identity;
    private final boolean secureCookie;

    AccountEndpoints(CustomerAccounts accounts, BrowserSessions sessions, AccountIdentity identity,
                     @Value("${sri.session-secure-cookie:true}") boolean secureCookie) {
        this.accounts = accounts;
        this.sessions = sessions;
        this.identity = identity;
        this.secureCookie = secureCookie;
    }

    record Login(String identifier, String password) {}
    record PasswordChange(String currentPassword, String password) {}
    record Customer(String customerId) {}
    record CsrfToken(String csrfToken) {}
    record AccessToken(String accessToken) {}
    record ResolveSession(String sessionId, boolean requireCsrf, String csrfToken) {}

    @GetMapping("/api/auth/csrf")
    ResponseEntity<CsrfToken> csrf(@CookieValue(name = COOKIE, required = false) String id) {
        return sessions.find(id).map(session -> ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new CsrfToken(session.csrfToken()))).orElseGet(() -> {
            var issued = sessions.begin();
            return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                    .header(HttpHeaders.SET_COOKIE, cookie(issued.id(), issued.lifetime()))
                    .body(new CsrfToken(issued.csrfToken()));
        });
    }

    @PostMapping("/api/auth/login")
    ResponseEntity<Customer> login(@RequestBody Login login,
                                   @CookieValue(name = COOKIE, required = false) String id,
                                   @RequestHeader(name = CSRF, required = false) String csrfToken) {
        sessions.requirePreLogin(id, csrfToken);
        var account = accounts.verify(login.identifier(), login.password())
                .orElseThrow(() -> new ResponseStatusException(UNAUTHORIZED, "Invalid sign-in details."));
        var issued = sessions.authenticate(id, account);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, cookie(issued.id(), issued.lifetime()))
                .body(new Customer(account.customerId()));
    }

    @GetMapping("/api/auth/me")
    ResponseEntity<Customer> me(@CookieValue(name = COOKIE, required = false) String id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new Customer(sessions.requireCustomer(id).customerId()));
    }

    @PostMapping("/api/auth/logout")
    ResponseEntity<Void> logout(@CookieValue(name = COOKIE, required = false) String id,
                                @RequestHeader(name = CSRF, required = false) String csrfToken) {
        sessions.checkCsrf(sessions.requireCustomer(id), csrfToken);
        sessions.revoke(id);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO)).build();
    }

    @PostMapping("/api/auth/password/change")
    ResponseEntity<Void> changePassword(@RequestBody PasswordChange change,
                                       @CookieValue(name = COOKIE, required = false) String id,
                                       @RequestHeader(name = CSRF, required = false) String csrfToken) {
        var session = sessions.requireCustomer(id);
        sessions.checkCsrf(session, csrfToken);
        accounts.changePassword(session.customerId(), change.currentPassword(), change.password());
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO)).build();
    }

    @PostMapping("/internal/session/resolve")
    ResponseEntity<AccessToken> resolve(@RequestBody ResolveSession request) {
        var session = sessions.requireCustomer(request.sessionId());
        if (request.requireCsrf()) {
            sessions.checkCsrf(session, request.csrfToken());
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new AccessToken(identity.token(session.customerId())));
    }

    @GetMapping("/internal/jwks")
    Map<String, Object> jwks() {
        return identity.jwks();
    }

    private String cookie(String value, Duration lifetime) {
        return ResponseCookie.from(COOKIE, value).httpOnly(true).sameSite("Lax").secure(secureCookie)
                .path("/api").maxAge(lifetime).build().toString();
    }
}

@RestControllerAdvice(assignableTypes = {AccountEndpoints.class, ChallengeEndpoints.class})
class AccountErrors {
    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String, String>> rejected(ResponseStatusException error) {
        String message = error.getReason() == null ? "The request could not be completed." : error.getReason();
        return ResponseEntity.status(error.getStatusCode()).cacheControl(CacheControl.noStore())
                .body(Map.of("message", message));
    }
}
