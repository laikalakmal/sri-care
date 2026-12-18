package lk.sricare;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

final class Wire {
    static final String BILL_ISSUED_KEY = "billing.bill-issued.v1";
    static final String TELCO_STATUS_KEY = "telco.service-status-changed.v1";

    private Wire() {}

    record CheckoutRequest(UUID orderId, BigDecimal amount, String currency) {}
    record Checkout(UUID providerPaymentId, String checkoutUrl) {}
    record Callback(UUID eventId, UUID orderId, UUID providerPaymentId, String outcome,
                    BigDecimal amount, String currency, String cardType) {}
    record Event(UUID eventId, String type, int version, Instant occurredAt, String customerId,
                 Map<String, String> data) {}

    static boolean validCardType(String cardType) {
        return "CREDIT".equals(cardType) || "DEBIT".equals(cardType);
    }

    static String signature(String key, long time, byte[] body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            mac.update((time + ".").getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(mac.doFinal(body));
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    static boolean valid(String key, long time, byte[] body, String provided, Instant now) {
        long current = now.getEpochSecond();
        return time >= current - 300 && time <= current + 300
                && same(signature(key, time, body), provided);
    }

    static boolean same(String expected, String provided) {
        return provided != null && MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                provided.getBytes(StandardCharsets.UTF_8));
    }
}
