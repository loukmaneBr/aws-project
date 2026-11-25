package com.aulara.gateway.security;

import com.aulara.gateway.config.JwtProperties;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final String SECRET = "unit-test-secret-unit-test-secret-unit-test-secret-0123456789";
    private static final String PREV_SECRET = "prev-unit-test-secret-prev-unit-test-secret-prev-0123456789";
    private final SecretKey key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
    private final SecretKey prevKey = Keys.hmacShaKeyFor(PREV_SECRET.getBytes(StandardCharsets.UTF_8));

    // Active key only, no rotation window (previous-* blank).
    private final JwtService service = new JwtService(new JwtProperties(SECRET, "v1", "", ""));

    private String token(SecretKey signingKey, String kid, long ttlMillis) {
        long now = System.currentTimeMillis();
        var builder = Jwts.builder().subject("42").claim("role", "ADMIN")
                .issuedAt(new Date(now)).expiration(new Date(now + ttlMillis));
        if (kid != null) {
            builder.header().keyId(kid).and();
        }
        return builder.signWith(signingKey).compact();
    }

    @Test
    void parsesValidToken() { // stamped with the active kid, as the issuers now do
        var claims = service.parse(token(key, "v1", 60_000));
        assertThat(claims.getSubject()).isEqualTo("42");
        assertThat(claims.get("role", String.class)).isEqualTo("ADMIN");
    }

    @Test
    void parsesPreKidTokenViaActiveFallback() { // token issued before kid existed (no header)
        assertThat(service.parse(token(key, null, 60_000)).getSubject()).isEqualTo("42");
    }

    @Test
    void rejectsExpiredToken() {
        assertThatThrownBy(() -> service.parse(token(key, "v1", -1_000)))
                .isInstanceOf(ExpiredJwtException.class);
    }

    @Test
    void rejectsTokenSignedWithAnotherKey() {
        SecretKey other = Keys.hmacShaKeyFor(
                "another-secret-another-secret-another-secret-0123456789".getBytes(StandardCharsets.UTF_8));
        assertThatThrownBy(() -> service.parse(token(other, "v1", 60_000)))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void rejectsUnknownKid() { // signed by the real active key, but the kid points at no known key
        assertThatThrownBy(() -> service.parse(token(key, "v9", 60_000)))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void acceptsBothKeysDuringRotation() { // dual-accept: active AND the retiring key verify
        JwtService rotating = new JwtService(new JwtProperties(SECRET, "v2", PREV_SECRET, "v1"));
        assertThat(rotating.parse(token(key, "v2", 60_000)).getSubject()).isEqualTo("42");     // new key
        assertThat(rotating.parse(token(prevKey, "v1", 60_000)).getSubject()).isEqualTo("42"); // retiring key
    }

    @Test
    void afterWindowClosesTheRetiredKeyIsRejected() { // previous-* cleared -> old tokens no longer accepted
        assertThatThrownBy(() -> service.parse(token(prevKey, "v1", 60_000)))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void rejectsGarbage() {
        assertThatThrownBy(() -> service.parse("not-a-jwt"))
                .isInstanceOf(RuntimeException.class);
    }
}
