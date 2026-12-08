package lk.sricare.accounts;

import java.sql.Types;
import java.util.Optional;
import java.util.UUID;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
@Profile("demo")
class ChallengeStore {
    record Window(UUID requestId, String sessionHash, int sends, boolean recentWindow, boolean cooldown) {}
    record Attempt(String customerId, Long credentialVersion, String codeDigest, int attempts) {}

    private final JdbcClient db;

    ChallengeStore(JdbcClient db) {
        this.db = db;
    }

    Window lockWindow(String phone, String purpose, UUID reference, String sessionHash) {
        db.sql("""
                insert into account_challenge(phone_number, purpose, request_id, session_hash, issued_at,
                    expires_at, window_started_at, sends)
                values (?, ?, ?, ?, now(), now(), now(), 0)
                on conflict (phone_number, purpose) do update set phone_number = excluded.phone_number
                """).params(phone, purpose, reference, sessionHash).update();
        return db.sql("""
                select request_id, session_hash, sends, window_started_at > now() - interval '15 minutes' as recent_window,
                    issued_at > now() - interval '30 seconds' and expires_at > now() and not consumed as cooldown
                from account_challenge where phone_number = ? and purpose = ? for update
                """).params(phone, purpose).query(Window.class).single();
    }

    void issue(String phone, String purpose, Window window, UUID reference,
               String sessionHash, String customerId, Long credentialVersion, String codeDigest) {
        db.sql("""
                update account_challenge set request_id = :ref, session_hash = :sessionHash, customer_id = :customer,
                    credential_version = :version, code_digest = :digest, issued_at = now(),
                    expires_at = now() + interval '5 minutes', attempts = 0, consumed = false,
                    sends = case when :sameWindow then sends + 1 else 1 end,
                    window_started_at = case when :sameWindow then window_started_at else now() end
                where phone_number = :phone and purpose = :purpose
                """).param("ref", reference).param("sessionHash", sessionHash)
                .param("customer", customerId, Types.VARCHAR)
                .param("version", credentialVersion, Types.BIGINT)
                .param("digest", codeDigest, Types.VARCHAR)
                .param("sameWindow", window.recentWindow()).param("phone", phone).param("purpose", purpose).update();
    }

    Optional<Attempt> lockAttempt(UUID ref, String purpose, String sessionHash) {
        return db.sql("""
                select customer_id, credential_version, code_digest, attempts from account_challenge
                where request_id = ? and purpose = ? and session_hash = ?
                    and expires_at > now() and not consumed and attempts < 5 for update
                """).params(ref, purpose, sessionHash).query(Attempt.class).optional();
    }

    void recordFailure(UUID ref) {
        db.sql("update account_challenge set attempts = attempts + 1 where request_id = ?").param(ref).update();
    }

    void consume(UUID ref) {
        db.sql("update account_challenge set consumed = true where request_id = ?").param(ref).update();
    }

    void removeOldWindows() {
        db.sql("delete from account_challenge where window_started_at < now() - interval '1 hour'").update();
    }
}
