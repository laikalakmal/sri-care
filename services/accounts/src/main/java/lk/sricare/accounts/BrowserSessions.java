package lk.sricare.accounts;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.regex.Pattern;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import static org.springframework.http.HttpStatus.FORBIDDEN;
import static org.springframework.http.HttpStatus.UNAUTHORIZED;

@Component
class BrowserSessions {
    static final String COOKIE = "sri_session";
    static final String CSRF = "X-CSRF-Token";
    private static final Duration ANONYMOUS_LIFETIME = Duration.ofMinutes(10);
    private static final Duration SESSION_LIFETIME = Duration.ofHours(2);
    private static final Pattern TOKEN_FORMAT = Pattern.compile("[A-Za-z0-9_-]{43}");
    private final SecureRandom random = new SecureRandom();
    private final JdbcClient database;

    record Session(String customerId, String csrfToken) {}
    record IssuedSession(String id, String csrfToken, Duration lifetime) {}

    BrowserSessions(JdbcClient database) {
        this.database = database;
    }

    Optional<Session> find(String id) {
        if (id == null || !TOKEN_FORMAT.matcher(id).matches()) {
            return Optional.empty();
        }
        return database.sql("""
                select customer_id, csrf_token from browser_session
                where id_hash = ? and expires_at > now()
                """).param(hash(id)).query(Session.class).optional();
    }

    Session requireCustomer(String id) {
        return find(id).filter(session -> session.customerId() != null)
                .orElseThrow(() -> new ResponseStatusException(UNAUTHORIZED, "Please sign in."));
    }

    void requirePreLogin(String id, String csrfToken) {
        var session = find(id).filter(value -> value.customerId() == null)
                .orElseThrow(() -> new ResponseStatusException(FORBIDDEN, "Refresh the sign-in form and try again."));
        checkCsrf(session, csrfToken);
    }

    void checkCsrf(Session session, String provided) {
        if (!sameSecret(session.csrfToken(), provided)) {
            throw new ResponseStatusException(FORBIDDEN, "Invalid CSRF token.");
        }
    }

    IssuedSession begin() {
        return create(null, ANONYMOUS_LIFETIME);
    }

    @Transactional
    public IssuedSession authenticate(String previous, CustomerAccounts.Account account) {
        var version = database.sql("select credential_version from customer_account where customer_id = ? for update")
                .param(account.customerId()).query(Long.class).optional();
        if (version.isEmpty() || version.get() != account.credentialVersion()) {
            throw new ResponseStatusException(UNAUTHORIZED, "Invalid sign-in details.");
        }
        int consumed = database.sql("""
                delete from browser_session where id_hash = ? and customer_id is null and expires_at > now()
                """).param(hash(previous)).update();
        if (consumed != 1) {
            throw new ResponseStatusException(FORBIDDEN, "Refresh the sign-in form and try again.");
        }
        return create(account.customerId(), SESSION_LIFETIME);
    }

    void revoke(String id) {
        database.sql("delete from browser_session where id_hash = ?").param(hash(id)).update();
    }

    @Scheduled(fixedDelay = 300_000)
    void deleteExpired() {
        database.sql("delete from browser_session where expires_at <= now()").update();
    }

    private IssuedSession create(String customerId, Duration lifetime) {
        String id = newToken();
        String csrfToken = newToken();
        var expiresAt = OffsetDateTime.ofInstant(Instant.now().plus(lifetime), ZoneOffset.UTC);
        database.sql("""
                insert into browser_session(id_hash, customer_id, csrf_token, expires_at)
                values (:idHash, :customerId, :csrfToken, :expiresAt)
                """).param("idHash", hash(id)).param("customerId", customerId, Types.VARCHAR)
                .param("csrfToken", csrfToken).param("expiresAt", expiresAt).update();
        return new IssuedSession(id, csrfToken, lifetime);
    }

    private String newToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String hash(String id) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(id.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
    }

    static boolean sameSecret(String expected, String provided) {
        return provided != null && MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                provided.getBytes(StandardCharsets.UTF_8));
    }
}
