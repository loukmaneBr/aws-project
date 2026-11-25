package com.aulara.user.security;

import com.aulara.common.security.Capability;
import com.aulara.common.security.Role;
import com.aulara.user.config.JwtProperties;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Date;
import java.util.UUID;

/**
 * Issues HS256 tokens the api-gateway validates: {@code sub}=userId, {@code role} claim, a unique
 * {@code jti} (so the token can be revoked on logout), and an expiry.
 */
@Component
public class JwtIssuer {

    private final SecretKey key;
    private final String activeKid;
    private final long expiryMillis;

    public JwtIssuer(JwtProperties properties) {
        this.key = Keys.hmacShaKeyFor(properties.secret().getBytes(StandardCharsets.UTF_8));
        this.activeKid = properties.activeKid();
        this.expiryMillis = Duration.ofHours(properties.expiryHours()).toMillis();
    }

    /** The access token's lifetime, surfaced so login/refresh can tell the client when to renew. */
    public long expiresInSeconds() {
        return expiryMillis / 1000;
    }

    public String issue(Long userId, Role role, Long organizationId, java.util.Collection<Long> branchIds,
                        java.util.Collection<Capability> capabilities) {
        long now = System.currentTimeMillis();
        var builder = Jwts.builder()
                .header().keyId(activeKid).and() // kid -> lets the gateway rotate signing keys
                .subject(String.valueOf(userId))
                .id(UUID.randomUUID().toString())
                .claim("role", role.name())
                .claim("org", String.valueOf(organizationId))
                .issuedAt(new Date(now))
                .expiration(new Date(now + expiryMillis));
        // Phase E: the caller's branch scope rides the token so the gateway can inject X-User-Branches.
        if (branchIds != null && !branchIds.isEmpty()) {
            builder.claim("branches", branchIds.stream().map(String::valueOf)
                    .collect(java.util.stream.Collectors.joining(",")));
        }
        // Phase K: the caller's delegable capabilities ride the token -> gateway injects X-User-Capabilities.
        if (capabilities != null && !capabilities.isEmpty()) {
            builder.claim("capabilities", capabilities.stream().map(Enum::name)
                    .collect(java.util.stream.Collectors.joining(",")));
        }
        return builder.signWith(key).compact();
    }
}
