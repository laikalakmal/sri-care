package lk.sricare.accounts;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

@Component
class CustomerAccounts {
    private final JdbcClient database;
    private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder();
    private final String dummyHash = passwords.encode("unused-credential");

    CustomerAccounts(JdbcClient database) {
        this.database = database;
    }

    record Account(String customerId, String passwordHash, long credentialVersion) {}
    record VerificationTarget(String customerId, Long credentialVersion) {}

    Optional<VerificationTarget> verificationTarget(String phone) {
        return database.sql("""
                select s.customer_id, a.credential_version from subscriber s
                left join customer_account a on a.customer_id = s.customer_id where s.phone_number = ?
                """).param(phone).query(VerificationTarget.class).optional();
    }

    boolean register(String customerId, String passwordHash) {
        return database.sql("""
                insert into customer_account(customer_id, password_hash) values (?, ?)
                on conflict (customer_id) do nothing
                """).params(customerId, passwordHash).update() == 1;
    }

    Optional<Account> verify(String identifier, String password) {
        if (identifier == null || identifier.isBlank() || identifier.length() > 64 || password == null
                || password.isEmpty() || password.length() > 72 || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            return Optional.empty();
        }
        String value = identifier.strip().toUpperCase(Locale.ROOT);
        String phone = normalizePhone(value);
        var account = database.sql("""
                select a.customer_id, a.password_hash, a.credential_version from customer_account a
                join subscriber s on s.customer_id = a.customer_id where a.customer_id = ? or s.phone_number = ?
                """).params(value, phone == null ? value : phone).query(Account.class).optional();
        boolean valid = passwords.matches(password, account.map(Account::passwordHash).orElse(dummyHash));
        return valid ? account : Optional.empty();
    }

    static String normalizePhone(String value) {
        if (value == null || value.length() > 40) return null;
        String compact = value.replaceAll("[\\s()-]", "");
        if (compact.matches("0[0-9]{9}")) compact = "+94" + compact.substring(1);
        return compact.matches("\\+94[0-9]{9}") ? compact : null;
    }

    String encodeNewPassword(String password) {
        if (password == null || password.length() < 12 || password.length() > 72
                || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ResponseStatusException(BAD_REQUEST,
                    "Use a password of at least 12 characters and at most 72 UTF-8 bytes.");
        }
        return passwords.encode(password);
    }

    @Transactional
    public void changePassword(String customerId, String currentPassword, String password) {
        var account = verify(customerId, currentPassword)
                .orElseThrow(() -> new ResponseStatusException(BAD_REQUEST, "Current password is incorrect."));
        if (!replacePassword(customerId, account.credentialVersion(), encodeNewPassword(password))) {
            throw new ResponseStatusException(BAD_REQUEST, "Your credentials changed. Sign in and try again.");
        }
    }

    boolean replacePassword(String customerId, long version, String hash) {
        int updated = database.sql("""
                update customer_account set password_hash = ?, credential_version = credential_version + 1
                where customer_id = ? and credential_version = ?
                """).params(hash, customerId, version).update();
        if (updated == 1) {
            database.sql("delete from browser_session where customer_id = ?").param(customerId).update();
        }
        return updated == 1;
    }

    @Configuration(proxyBeanMethods = false)
    @Profile("demo")
    static class DemoAccounts {
        @Bean
        ApplicationRunner seedDemoAccounts(JdbcClient database, TransactionTemplate transactions,
                                           @Value("${sri.demo-password}") String password) {
            return args -> {
                var encoder = new BCryptPasswordEncoder();
                String firstHash = encoder.encode(password);
                String secondHash = encoder.encode(password);
                transactions.executeWithoutResult(status -> {
                    database.sql("""
                            insert into subscriber(customer_id, phone_number) values
                              ('CUST-001', '+94000000001'), ('CUST-002', '+94000000002'), ('CUST-003', '+94000000003')
                            on conflict (customer_id) do nothing
                            """).update();
                    database.sql("""
                            insert into customer_account(customer_id, password_hash)
                            values ('CUST-001', ?), ('CUST-002', ?) on conflict (customer_id) do nothing
                            """).params(firstHash, secondHash).update();
                });
            };
        }
    }
}
