package lk.sricare.gateway;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CustomerTokenTest {
    private static final String ISSUER = "urn:sri-care:accounts";
    private static final String AUDIENCE = "sri-care-api";
    private final Instant now = Instant.now();
    private final OAuth2TokenValidator<Jwt> validator = CustomerGatewayFilter.claims(ISSUER, AUDIENCE);

    @Test
    void requiresExpectedIssuerAudienceAndSubject() {
        assertFalse(validator.validate(token(ISSUER, AUDIENCE, "CUST-001", now.plusSeconds(30))).hasErrors());
        assertTrue(validator.validate(token("urn:other:issuer", AUDIENCE, "CUST-001", now.plusSeconds(30))).hasErrors());
        assertTrue(validator.validate(token(ISSUER, "other-api", "CUST-001", now.plusSeconds(30))).hasErrors());
        assertTrue(validator.validate(token(ISSUER, AUDIENCE, " ", now.plusSeconds(30))).hasErrors());
    }

    @Test
    void rejectsRecentlyExpiredAccessToken() {
        assertTrue(validator.validate(token(ISSUER, AUDIENCE, "CUST-001", now.minusSeconds(5))).hasErrors());
    }

    private Jwt token(String issuer, String audience, String customerId, Instant expiry) {
        return Jwt.withTokenValue("test-token").header("alg", "RS256")
                .issuer(issuer).audience(List.of(audience)).subject(customerId)
                .issuedAt(now.minusSeconds(40)).expiresAt(expiry).build();
    }
}
