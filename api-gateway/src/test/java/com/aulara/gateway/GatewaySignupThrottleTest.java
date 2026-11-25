package com.aulara.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The public funnel's abuse ceiling (Phase 25, docs/SIGNUP.md): the five open write surfaces that issue or reset
 * credentials — signup, verify, resend, forgot-password, reset-password — share ONE per-IP budget, so an attacker
 * cannot get five budgets by rotating between them. With a real Redis and a budget of three, three calls across
 * different funnel paths pass and the fourth, on yet another path, is 429'd. Login has its own bucket, and the public
 * reads are never throttled. (The limiter fails open without Redis, so a real one is needed to observe it.)
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"eureka.client.enabled=false", "aulara.auth.signup-rate-limit.max-attempts=3"})
@Testcontainers
class GatewaySignupThrottleTest {

    @Container
    static GenericContainer<?> redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    @DynamicPropertySource
    static void redisProps(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
    }

    @Autowired
    private Environment environment;

    private RestClient rest() {
        return RestClient.create("http://localhost:" + environment.getProperty("local.server.port"));
    }

    private HttpStatusCode post(String path) {
        return rest().post().uri(path).exchange((rq, rs) -> rs.getStatusCode());
    }

    private HttpStatusCode get(String path) {
        return rest().get().uri(path).exchange((rq, rs) -> rs.getStatusCode());
    }

    @Test
    void theFiveFunnelPathsShareOneBudgetPerIpAndLoginAndPublicReadsAreUnaffected() {
        // Budget 3, spent across three different paths: none of them is throttled yet (they route on to a
        // no-instance 5xx, which is fine — the point is that they are not 429).
        for (String path : new String[]{"/api/signup", "/api/signup/verify", "/api/users/forgot-password"}) {
            assertThat(post(path)).as("%s within the shared budget", path).isNotEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        }

        // The fourth call — on a path that has not been used yet — finds the shared budget spent.
        assertThat(post("/api/users/reset-password")).as("a fresh path, spent bucket")
                .isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(post("/api/signup/resend")).as("the last funnel path too").isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(post("/api/signup")).as("and the first again").isEqualTo(HttpStatus.TOO_MANY_REQUESTS);

        // Login is a separate bucket with its own budget; the public directory is read-only and never throttled.
        assertThat(post("/api/users/login")).as("login has its own bucket").isNotEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(get("/api/public/schools")).as("public reads are not throttled")
                .isNotEqualTo(HttpStatus.TOO_MANY_REQUESTS);
    }
}
