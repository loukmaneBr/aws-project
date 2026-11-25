package com.aulara.course;

import com.aulara.common.security.SecurityHeaders;
import com.aulara.course.dto.request.CourseRequest;
import com.aulara.course.dto.request.GroupRequest;
import com.aulara.course.dto.response.CourseResponse;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Resilience check (blueprint §4 design note): with user-service down (dead endpoint), a write
 * fails fast with 503 — validation is never silently skipped, and the caller never hangs.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"eureka.client.enabled=false", "spring.jpa.hibernate.ddl-auto=validate",
                // This test is about the resilient user-service client, not messaging: don't start
                // the registry listener (no RabbitMQ here).
                "spring.rabbitmq.listener.simple.auto-startup=false"})
@Testcontainers
@Tag("failure-mode") // org-service-down fail-fast (Phase 29 resilience pack)
class CourseServiceUnavailableTest {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        // Nothing listens here: connection is refused immediately.
        registry.add("spring.cloud.discovery.client.simple.instances.user-service[0].uri",
                () -> "http://localhost:1");
    }

    @Autowired
    private Environment environment;

    @Test
    void downstreamOutageFailsFastWith503() {
        RestClient client = RestClient.create("http://localhost:" + environment.getProperty("local.server.port"));
        // Creating the course needs no downstream (teacher validation moved to the group).
        CourseResponse course = client.post().uri("/api/courses")
                .header(SecurityHeaders.USER_ID, "1")
                .header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new CourseRequest("Host", null))
                .retrieve().body(CourseResponse.class);

        // Creating a group validates the teacher via user-service — which is down here.
        long start = System.nanoTime();
        HttpStatusCode status = client.post().uri("/api/courses/" + course.id() + "/groups")
                .header(SecurityHeaders.USER_ID, "1")
                .header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new GroupRequest("Doomed Group", 10L, 5))
                .exchange((request, response) -> response.getStatusCode());
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;

        assertThat(status).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        // Fail-fast, not a hang: well under the 3s read timeout + margin.
        assertThat(elapsedMs).isLessThan(10_000);
    }
}
