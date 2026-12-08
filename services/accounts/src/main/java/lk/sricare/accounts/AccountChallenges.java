package lk.sricare.accounts;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Profile("demo")
class AccountChallenges {
    enum Purpose { REGISTER, RESET }

    private final ChallengeStore challenges;
    private final DemoSmsInbox inbox;
    private final CustomerAccounts accounts;
    private final SecretKeySpec signingKey;
    private final SecureRandom random = new SecureRandom();

    AccountChallenges(ChallengeStore challenges, DemoSmsInbox inbox, CustomerAccounts accounts, @Value("${sri.challenge-key}") String key) {
        if (key.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalArgumentException("SRI_CHALLENGE_KEY requires at least 32 UTF-8 bytes");
        }
        this.challenges = challenges;
        this.inbox = inbox;
        this.accounts = accounts;
        this.signingKey = new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    @Transactional
    public UUID start(String input, Purpose purpose, String browserId) {
        UUID reference = UUID.randomUUID();
        String phone = CustomerAccounts.normalizePhone(input);
        if (phone == null) return reference;

        String sessionHash = BrowserSessions.hash(browserId);
        var window = challenges.lockWindow(phone, purpose.name(), reference, sessionHash);
        if (window.sends() > 0 && window.cooldown()) {
            return window.sessionHash().equals(sessionHash) ? window.requestId() : reference;
        }
        if (window.recentWindow() && window.sends() >= 3) return reference;

        var eligible = accounts.verificationTarget(phone)
                .filter(target -> (purpose == Purpose.RESET) == (target.credentialVersion() != null));
        String code = eligible.isPresent() ? String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000)) : null;

        inbox.remove(window.requestId());
        challenges.issue(phone, purpose.name(), window, reference, sessionHash,
                eligible.map(CustomerAccounts.VerificationTarget::customerId).orElse(null),
                eligible.map(CustomerAccounts.VerificationTarget::credentialVersion).orElse(null),
                code == null ? null : digest(reference, code));
        if (code != null) {
            inbox.deliver(reference, code);
        }
        return reference;
    }

    @Transactional
    public boolean complete(UUID ref, Purpose purpose, String browserId, String code, String password) {
        if (ref == null || code == null || !code.matches("[0-9]{6}")) return false;
        var challenge = challenges.lockAttempt(ref, purpose.name(), BrowserSessions.hash(browserId));
        if (challenge.isEmpty()) return false;
        var value = challenge.get();
        if (value.codeDigest() == null || !BrowserSessions.sameSecret(value.codeDigest(), digest(ref, code))) {
            challenges.recordFailure(ref);
            if (value.attempts() == 4) inbox.remove(ref);
            return false;
        }
        String hash = accounts.encodeNewPassword(password);
        boolean updated = switch (purpose) {
            case REGISTER -> accounts.register(value.customerId(), hash);
            case RESET -> accounts.replacePassword(value.customerId(), value.credentialVersion(), hash);
        };
        challenges.consume(ref);
        inbox.remove(ref);
        return updated;
    }

    Optional<String> demoCode(UUID ref, String browserId) {
        return inbox.find(ref, BrowserSessions.hash(browserId));
    }

    @Scheduled(fixedDelay = 300_000)
    void removeExpiredChallenges() {
        inbox.removeExpired();
        challenges.removeOldWindows();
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
