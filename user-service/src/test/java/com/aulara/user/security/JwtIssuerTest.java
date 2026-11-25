package com.aulara.user.security;

import com.aulara.common.security.Role;
import com.aulara.user.config.JwtProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;

class JwtIssuerTest {

    private static final String SECRET = "user-svc-test-secret-user-svc-test-secret-0123456789abcdef";
    private final SecretKey key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
    private final JwtIssuer issuer = new JwtIssuer(new JwtProperties(SECRET, 24, "v1"));

    @Test
    void issuesTokenWithSubjectRoleOrgAndJti() {
        String token = issuer.issue(42L, Role.ORG_ADMIN, 7L, java.util.List.of(), java.util.List.of());

        var jws = Jwts.parser().verifyWith(key).build().parseSignedClaims(token);
        assertThat(jws.getHeader().getKeyId()).as("kid enables gateway key rotation").isEqualTo("v1");
        Claims claims = jws.getPayload();
        assertThat(claims.getSubject()).isEqualTo("42");
        assertThat(claims.get("role", String.class)).isEqualTo("ORG_ADMIN");
        assertThat(claims.get("org", String.class)).isEqualTo("7");
        assertThat(claims.getId()).isNotBlank();
        assertThat(claims.getExpiration()).isAfter(new Date());
        assertThat(claims.get("branches", String.class)).as("no branch scope -> no claim").isNull();
        assertThat(claims.get("capabilities", String.class)).as("no capabilities -> no claim").isNull();
    }

    @Test
    void embedsBranchScopeAsAClaim() {
        String token = issuer.issue(9L, Role.BRANCH_MANAGER, 7L, java.util.List.of(3L, 5L), java.util.List.of());
        Claims claims = Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
        assertThat(claims.get("branches", String.class)).isEqualTo("3,5"); // Phase E
    }

    @Test
    void embedsCapabilitiesAsAClaim() {
        String token = issuer.issue(9L, Role.STAFF, 7L, java.util.List.of(),
                java.util.List.of(com.aulara.common.security.Capability.RECORD_PAYMENT,
                        com.aulara.common.security.Capability.MARK_ATTENDANCE));
        Claims claims = Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
        assertThat(claims.get("capabilities", String.class)).isEqualTo("RECORD_PAYMENT,MARK_ATTENDANCE"); // Phase K
    }
}
