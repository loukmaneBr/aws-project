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
 * Coarse write-rate limit at the gateway (Phase 29). With a real Redis and a tiny budget, an
 * authenticated caller's mutations are allowed up to the ceiling and then 429'd — while reads are never
 * throttled. Proves the per-user-per-org abuse ceiling actually bites (the limiter fail-opens without
 * Redis, so a real Redis is required to observe it).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"eureka.client.enabled=false", "aulara.auth.write-rate-limit.max-attempts=3"})
@Testcontainers
class GatewayWriteRateLimitTest {

    @Container
    static GenericContainer<?> redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    @DynamicPropertySource
    static void redisProps(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
    }

    private static final String SECRET = "aulara-dev-only-jwt-secret-change-me-in-production-0123456789abcdef";
    private final SecretKey key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));

    @Autowired
    private Environment environment;

    private RestClient rest() {
        return RestClient.create("http://localhost:" + environment.getProperty("local.server.port"));
    }

    private String token(String userId, String org) {
        long now = System.currentTimeMillis();
        return Jwts.builder().subject(userId).id("jti-" + now).claim("role", "ADMIN").claim("org", org)
                .issuedAt(new Date(now)).expiration(new Date(now + 60_000)).signWith(key).compact();
    }

    private HttpStatusCode post(String path, String bearer) {
        return rest().post().uri(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + bearer)
                .exchange((rq, rs) -> rs.getStatusCode());
    }

    private HttpStatusCode get(String path, String bearer) {
        return rest().get().uri(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + bearer)
                .exchange((rq, rs) -> rs.getStatusCode());
    }

    @Test
    void mutationsAreAllowedToTheCeilingThen429WhileReadsAreNeverLimited() {
        String token = token("1", "42");

        // Budget is 3: the first three writes pass the limiter (they route on to a no-instance 5xx,
        // but crucially are NOT 429).
        for (int i = 1; i <= 3; i++) {
            assertThat(post("/api/courses/x", token)).as("write %d within budget", i)
                    .isNotEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        }
        // The fourth write for the same user+org exceeds the ceiling.
        assertThat(post("/api/courses/x", token)).as("write over budget").isEqualTo(HttpStatus.TOO_MANY_REQUESTS);

        // Reads are never throttled by this limiter, even after the write budget is spent.
        assertThat(get("/api/courses/1", token)).as("read not limited").isNotEqualTo(HttpStatus.TOO_MANY_REQUESTS);
    }
}
