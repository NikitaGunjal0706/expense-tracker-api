package com.nikita.expense_tracker.security;

import com.nikita.expense_tracker.model.User;
import com.nikita.expense_tracker.service.JwtService;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Issues real tokens and decodes them with the same kind of decoder the app uses. */
class JwtServiceTest {

    private static final String ISSUER = "expense-tracker";

    private static SecretKey key(String secret) {
        return new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    private static JwtService serviceWith(SecretKey key, Clock clock) {
        JwtEncoder encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
        return new JwtService(encoder, clock, ISSUER, 60);
    }

    private static JwtDecoder decoderWith(SecretKey key) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(ISSUER));
        return decoder;
    }

    private static User userWithId(long id) {
        User u = new User("a@b.com", "hash");
        ReflectionTestUtils.setField(u, "id", id);
        return u;
    }

    @Test
    void issuedToken_carriesTheUserIdAsSubject_andExpiresInAnHour() {
        SecretKey key = key("0123456789abcdef0123456789abcdef");
        JwtService.IssuedToken issued = serviceWith(key, Clock.systemUTC()).issue(userWithId(42L));

        Jwt jwt = decoderWith(key).decode(issued.token());

        assertThat(jwt.getSubject()).isEqualTo("42");
        // read the raw claim: Spring's getIssuer() insists the issuer is a URL, ours is a plain name
        assertThat(jwt.getClaimAsString("iss")).isEqualTo(ISSUER);
        assertThat(Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt())).isEqualTo(Duration.ofMinutes(60));
        assertThat(issued.expiresInSeconds()).isEqualTo(3600);
    }

    @Test
    void tokenSignedWithADifferentSecret_isRejected() {
        SecretKey ours = key("0123456789abcdef0123456789abcdef");
        SecretKey attacker = key("ffffffffffffffffffffffffffffffff");
        String forged = serviceWith(attacker, Clock.systemUTC()).issue(userWithId(1L)).token();

        assertThatThrownBy(() -> decoderWith(ours).decode(forged)).isInstanceOf(JwtException.class);
    }

    @Test
    void expiredToken_isRejected() {
        SecretKey key = key("0123456789abcdef0123456789abcdef");
        Clock longAgo = Clock.fixed(Instant.parse("2020-01-01T00:00:00Z"), ZoneOffset.UTC);
        String old = serviceWith(key, longAgo).issue(userWithId(1L)).token();

        assertThatThrownBy(() -> decoderWith(key).decode(old)).isInstanceOf(JwtException.class);
    }

    @Test
    void tamperedPayload_isRejected() {
        SecretKey key = key("0123456789abcdef0123456789abcdef");
        String token = serviceWith(key, Clock.systemUTC()).issue(userWithId(1L)).token();
        String[] parts = token.split("\\.");
        char c = parts[1].charAt(5);
        parts[1] = parts[1].substring(0, 5) + (c == 'A' ? 'B' : 'A') + parts[1].substring(6);
        String tampered = String.join(".", parts);

        assertThatThrownBy(() -> decoderWith(key).decode(tampered)).isInstanceOf(JwtException.class);
    }
}
