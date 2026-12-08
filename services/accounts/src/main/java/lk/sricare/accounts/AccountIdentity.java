package lk.sricare.accounts;

import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPublicKey;
import java.security.interfaces.RSAPrivateKey;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "sri.auth-enabled", havingValue = "true")
class AccountIdentity {
    private final RSAKey signingKey;
    private final NimbusJwtEncoder encoder;
    private final String issuer;
    private final String audience;

    AccountIdentity(@Value("${sri.issuer:urn:sri-care:accounts}") String issuer,
                    @Value("${sri.audience:sri-care-api}") String audience) throws NoSuchAlgorithmException {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        var pair = generator.generateKeyPair();
        signingKey = new RSAKey.Builder((RSAPublicKey) pair.getPublic())
                .privateKey((RSAPrivateKey) pair.getPrivate())
                .algorithm(JWSAlgorithm.RS256).keyUse(KeyUse.SIGNATURE).keyID(UUID.randomUUID().toString()).build();
        encoder = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(signingKey)));
        this.issuer = issuer;
        this.audience = audience;
    }

    Map<String, Object> jwks() {
        return new JWKSet(signingKey.toPublicJWK()).toJSONObject();
    }

    String token(String customerId) {
        var now = Instant.now();
        var claims = JwtClaimsSet.builder().issuer(issuer).subject(customerId).audience(List.of(audience))
                .issuedAt(now).notBefore(now).expiresAt(now.plusSeconds(30)).build();
        var header = JwsHeader.with(SignatureAlgorithm.RS256).keyId(signingKey.getKeyID()).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}
