package com.aulara.gateway;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.client.RestClient;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * With the rollout window closed ({@code accept-legacy-tokens=false}), a tenant token that predates
 * the org claim is rejected, while a token carrying the claim still passes.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"eureka.client.enabled=false", "aulara.auth.accept-legacy-tokens=false"})
class GatewayLegacyTokenRejectionTest {

    private static final String SECRET = "aulara-dev-only-jwt-secret-change-me-in-production-0123456789abcdef";
    private final SecretKey key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));

    @Autowired
    private Environment environment;

    private HttpStatusCode getCourses(String bearer) {
        return RestClient.create("http://localhost:" + environment.getProperty("local.server.port"))
                .get().uri("/api/courses/1")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + bearer)
                .exchange((request, response) -> response.getStatusCode());
    }

    private String token(String org) {
        long now = System.currentTimeMillis();
        var builder = Jwts.builder().subject("1").id("jti-" + now).claim("role", "ADMIN")
                .issuedAt(new Date(now)).expiration(new Date(now + 60_000));
        if (org != null) {
            builder.claim("org", org);
        }
        return builder.signWith(key).compact();
    }

    @Test
    void legacyTokenWithoutOrgClaimIsRejected() {
        assertThat(getCourses(token(null))).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void tokenWithOrgClaimStillPasses() {
        assertThat(getCourses(token("1"))).isNotEqualTo(HttpStatus.UNAUTHORIZED);
    }
}
