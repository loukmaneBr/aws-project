package com.aulara.gateway;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Revocation end-to-end at the gateway against REAL Redis (Step 17): a logout-blacklisted token
 * and a deactivated user's token are both rejected with 401, while an untouched token still passes
 * the filter (and only dies downstream, since no services run here).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "eureka.client.enabled=false")
@Testcontainers
class GatewayRevocationIntegrationTest {

    @Container
    static GenericContainer<?> redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
    }

    private static final String SECRET = "aulara-dev-only-jwt-secret-change-me-in-production-0123456789abcdef";
    private final SecretKey key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));

    @Autowired
    private Environment environment;
    @Autowired
    private StringRedisTemplate redisTemplate;

    private String token(String userId, String jti) {
        long now = System.currentTimeMillis();
        // A realistic tenant token carries an org claim (now mandatory under M1,
        // aulara.auth.accept-legacy-tokens=false); revocation is orthogonal to the org gate.
        return Jwts.builder().subject(userId).id(jti).claim("role", "PARENT").claim("org", "1")
                .issuedAt(new Date(now)).expiration(new Date(now + 60_000)).signWith(key).compact();
    }

    private HttpStatusCode get(String bearer) {
        return RestClient.create("http://localhost:" + environment.getProperty("local.server.port"))
                .get().uri("/api/courses/1")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + bearer)
                .exchange((request, response) -> response.getStatusCode());
    }

    @Test
    void deactivatedUserIsLockedOutImmediately() {
        String bearer = token("55", "jti-55-a");
        assertThat(get(bearer)).isNotEqualTo(HttpStatus.UNAUTHORIZED); // valid before the block

        redisTemplate.opsForValue().set("aulara:user:deactivated:55", "deactivated");
        assertThat(get(bearer)).isEqualTo(HttpStatus.UNAUTHORIZED);    // same token now rejected
    }

    @Test
    void logoutBlacklistedTokenIsRejected() {
        String bearer = token("56", "jti-56-a");
        assertThat(get(bearer)).isNotEqualTo(HttpStatus.UNAUTHORIZED);

        redisTemplate.opsForValue().set("aulara:jwt:blacklist:jti-56-a", "revoked");
        assertThat(get(bearer)).isEqualTo(HttpStatus.UNAUTHORIZED);

        // a different token of the same (non-blocked) user still works
        assertThat(get(token("56", "jti-56-b"))).isNotEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void loginIsRateLimitedPerIp() {
        // Default limit is 10 attempts / 60s window; the 11th from the same IP is throttled.
        RestClient client = RestClient.create("http://localhost:" + environment.getProperty("local.server.port"));
        HttpStatusCode last = null;
        for (int i = 0; i < 11; i++) {
            last = client.post().uri("/api/users/login")
                    .exchange((request, response) -> response.getStatusCode());
        }
        assertThat(last).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
    }
}
