package lk.sricare.accounts;

import java.util.Optional;
import java.util.UUID;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
@Profile("demo")
class DemoSmsInbox {
    private final JdbcClient db;

    DemoSmsInbox(JdbcClient db) {
        this.db = db;
    }

    void deliver(UUID ref, String code) {
        db.sql("insert into demo_verification_sms(request_id, code) values (?, ?)").params(ref, code).update();
    }

    Optional<String> find(UUID ref, String sessionHash) {
        return db.sql("""
                select sms.code from demo_verification_sms sms join account_challenge c using (request_id)
                where c.request_id = ? and c.session_hash = ? and c.expires_at > now()
                    and not c.consumed and c.attempts < 5
                """).params(ref, sessionHash).query(String.class).optional();
    }

    void removeExpired() {
        db.sql("""
                delete from demo_verification_sms using account_challenge c
                where demo_verification_sms.request_id = c.request_id and c.expires_at <= now()
                """).update();
    }

    void remove(UUID ref) {
        db.sql("delete from demo_verification_sms where request_id = ?").param(ref).update();
    }
}
