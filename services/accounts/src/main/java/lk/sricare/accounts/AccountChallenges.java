package lk.sricare.accounts;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.sql.Types;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Profile("demo")
class AccountChallenges {
    enum Purpose { REGISTER, RESET }

    private record Target(String customerId, Long credentialVersion) {}
    private record Window(UUID requestId, String sessionHash, int sends, boolean recentWindow, boolean cooldown) {}
    private record Challenge(String customerId, Long credentialVersion, String codeDigest, int attempts) {}

    private final JdbcClient db;
    private final CustomerAccounts accounts;
    private final SecretKeySpec signingKey;
    private final SecureRandom random = new SecureRandom();

    AccountChallenges(JdbcClient db, CustomerAccounts accounts, @Value("${sri.challenge-key}") String key) {
        if (key.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalArgumentException("SRI_CHALLENGE_KEY requires at least 32 UTF-8 bytes");
        }
        this.db = db;
        this.accounts = accounts;
        this.signingKey = new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    @Transactional
    public UUID start(String input, Purpose purpose, String browserId) {
        UUID reference = UUID.randomUUID();
        String phone = CustomerAccounts.normalizePhone(input);
        if (phone == null) return reference;

        String sessionHash = BrowserSessions.hash(browserId);
        db.sql("""
                insert into account_challenge(phone_number, purpose, request_id, session_hash, issued_at,
                    expires_at, window_started_at, sends)
                values (?, ?, ?, ?, now(), now(), now(), 0)
                on conflict (phone_number, purpose) do update set phone_number = excluded.phone_number
                """).params(phone, purpose.name(), reference, sessionHash).update();
        var window = db.sql("""
                select request_id, session_hash, sends, window_started_at > now() - interval '15 minutes' as recent_window,
                    issued_at > now() - interval '30 seconds' and expires_at > now() and not consumed as cooldown
                from account_challenge where phone_number = ? and purpose = ? for update
                """).params(phone, purpose.name()).query(Window.class).single();
        if (window.sends() > 0 && window.cooldown()) {
            return window.sessionHash().equals(sessionHash) ? window.requestId() : reference;
        }
        if (window.recentWindow() && window.sends() >= 3) return reference;

        var subscriber = db.sql("""
                select s.customer_id, a.credential_version from subscriber s
                left join customer_account a on a.customer_id = s.customer_id where s.phone_number = ?
                """).param(phone).query(Target.class).optional();
        var eligible = subscriber.filter(target -> (purpose == Purpose.RESET) == (target.credentialVersion() != null));
        String code = eligible.isPresent() ? String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000)) : null;

        db.sql("delete from demo_verification_sms where request_id = ?").param(window.requestId()).update();
        db.sql("""
                update account_challenge set request_id = :ref, session_hash = :sessionHash, customer_id = :customer,
                    credential_version = :version, code_digest = :digest, issued_at = now(),
                    expires_at = now() + interval '5 minutes', attempts = 0, consumed = false,
                    sends = case when :sameWindow then sends + 1 else 1 end,
                    window_started_at = case when :sameWindow then window_started_at else now() end
                where phone_number = :phone and purpose = :purpose
                """).param("ref", reference).param("sessionHash", sessionHash)
                .param("customer", eligible.map(Target::customerId).orElse(null), Types.VARCHAR)
                .param("version", eligible.map(Target::credentialVersion).orElse(null), Types.BIGINT)
                .param("digest", code == null ? null : digest(reference, code), Types.VARCHAR)
                .param("sameWindow", window.recentWindow()).param("phone", phone).param("purpose", purpose.name()).update();
        if (code != null) {
            db.sql("insert into demo_verification_sms(request_id, code) values (?, ?)").params(reference, code).update();
        }
        return reference;
    }

    @Transactional
    public boolean complete(UUID ref, Purpose purpose, String browserId, String code, String password) {
        if (ref == null || code == null || !code.matches("[0-9]{6}")) return false;
        var challenge = db.sql("""
                select customer_id, credential_version, code_digest, attempts from account_challenge
                where request_id = ? and purpose = ? and session_hash = ?
                    and expires_at > now() and not consumed and attempts < 5 for update
                """).params(ref, purpose.name(), BrowserSessions.hash(browserId)).query(Challenge.class).optional();
        if (challenge.isEmpty()) return false;
        var value = challenge.get();
        if (value.codeDigest() == null || !BrowserSessions.sameSecret(value.codeDigest(), digest(ref, code))) {
            db.sql("update account_challenge set attempts = attempts + 1 where request_id = ?").param(ref).update();
            if (value.attempts() == 4) clearSms(ref);
            return false;
        }
        String hash = accounts.encodeNewPassword(password);
        boolean updated = switch (purpose) {
            case REGISTER -> db.sql("""
                    insert into customer_account(customer_id, password_hash) values (?, ?)
                    on conflict (customer_id) do nothing
                    """).params(value.customerId(), hash).update() == 1;
            case RESET -> accounts.replacePassword(value.customerId(), value.credentialVersion(), hash);
        };
        db.sql("update account_challenge set consumed = true where request_id = ?").param(ref).update();
        clearSms(ref);
        return updated;
    }

    Optional<String> demoCode(UUID ref, String browserId) {
        return db.sql("""
                select sms.code from demo_verification_sms sms join account_challenge c using (request_id)
                where c.request_id = ? and c.session_hash = ? and c.expires_at > now()
                    and not c.consumed and c.attempts < 5
                """).params(ref, BrowserSessions.hash(browserId)).query(String.class).optional();
    }

    @Scheduled(fixedDelay = 300_000)
    void removeExpiredChallenges() {
        db.sql("""
                delete from demo_verification_sms using account_challenge c
                where demo_verification_sms.request_id = c.request_id and c.expires_at <= now()
                """).update();
        db.sql("delete from account_challenge where window_started_at < now() - interval '1 hour'").update();
    }

    private void clearSms(UUID ref) {
        db.sql("delete from demo_verification_sms where request_id = ?").param(ref).update();
    }

    private String digest(UUID ref, String code) {
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(signingKey);
            return HexFormat.of().formatHex(mac.doFinal((ref + ":" + code).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException("Challenge signing is unavailable", error);
        }
    }

}
