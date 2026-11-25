package com.aulara.organization;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Health-probe split on real dependencies (Phase 27). Proves the liveness/readiness contract the
 * deploy layer relies on: liveness is "the process is up" (no dependency in it, so a broker blip never
 * restarts a healthy service), while readiness reflects this service's own dependencies — DB and broker
 * — so traffic is only routed when they are actually reachable.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"eureka.client.enabled=false", "spring.jpa.hibernate.ddl-auto=validate",
                "aulara.platform.admin.email=ops@aulara.test",
                "aulara.platform.admin.password=platform-secret-1",
                "management.endpoints.web.exposure.include=health",
                "management.endpoint.health.show-details=always",
                "management.endpoint.health.probes.enabled=true",
                "management.endpoint.health.group.liveness.include=livenessState",
                "management.endpoint.health.group.readiness.include=readinessState,db,rabbit"})
@Testcontainers
class HealthProbesIntegrationTest {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    @Container
    static RabbitMQContainer rabbit = new RabbitMQContainer("rabbitmq:3-management-alpine")
            .withStartupTimeout(java.time.Duration.ofMinutes(4));

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.rabbitmq.host", rabbit::getHost);
        registry.add("spring.rabbitmq.port", rabbit::getAmqpPort);
        registry.add("spring.rabbitmq.username", rabbit::getAdminUsername);
        registry.add("spring.rabbitmq.password", rabbit::getAdminPassword);
    }

    @Autowired
    private Environment environment;

    private RestClient rest() {
        return RestClient.builder()
                .baseUrl("http://localhost:" + environment.getProperty("local.server.port"))
                .requestFactory(new JdkClientHttpRequestFactory())
                .build();
    }

    @Test
    @SuppressWarnings("unchecked")
    void livenessIsProcessOnlyAndReadinessGatesDependencies() {
        Map<String, Object> liveness = rest().get().uri("/actuator/health/liveness").retrieve().body(Map.class);
        assertThat(liveness.get("status")).isEqualTo("UP");
        // Liveness must NOT drag in a dependency — only the process-level state.
        Map<String, Object> livenessComponents = (Map<String, Object>) liveness.get("components");
        assertThat(livenessComponents).containsKey("livenessState");
        assertThat(livenessComponents).doesNotContainKeys("db", "rabbit");

        Map<String, Object> readiness = rest().get().uri("/actuator/health/readiness").retrieve().body(Map.class);
        assertThat(readiness.get("status")).isEqualTo("UP");
        // Readiness DOES gate on this service's own dependencies — DB and broker are reported and UP.
        Map<String, Object> readinessComponents = (Map<String, Object>) readiness.get("components");
        assertThat(readinessComponents).containsKeys("readinessState", "db", "rabbit");
        assertThat(((Map<String, Object>) readinessComponents.get("db")).get("status")).isEqualTo("UP");
        assertThat(((Map<String, Object>) readinessComponents.get("rabbit")).get("status")).isEqualTo("UP");
    }
}
