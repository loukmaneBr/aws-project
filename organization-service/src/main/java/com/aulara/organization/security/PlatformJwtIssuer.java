package com.aulara.organization.security;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Date;
import java.util.UUID;

/**
 * Issues HS256 platform-admin tokens the gateway validates: {@code role = PLATFORM_ADMIN} and a
 * unique {@code jti}, but <b>no org claim</b> — platform operators act outside any tenant. Same
 * signing secret as user-service/api-gateway.
 */
@Component
public class PlatformJwtIssuer {

    private final SecretKey key;
    private final String activeKid;
    private final long expiryMillis;

    public PlatformJwtIssuer(JwtProperties properties) {
        this.key = Keys.hmacShaKeyFor(properties.secret().getBytes(StandardCharsets.UTF_8));
        this.activeKid = properties.activeKid();
        this.expiryMillis = Duration.ofHours(properties.expiryHours()).toMillis();
    }

    public String issue(String subject) {
        long now = System.currentTimeMillis();
        return Jwts.builder()
                .header().keyId(activeKid).and() // kid -> lets the gateway rotate signing keys
                .subject(subject)
                .id(UUID.randomUUID().toString())
                .claim("role", PlatformRole.PLATFORM_ADMIN)
                .issuedAt(new Date(now))
                .expiration(new Date(now + expiryMillis))
                .signWith(key)
                .compact();
    }
}
