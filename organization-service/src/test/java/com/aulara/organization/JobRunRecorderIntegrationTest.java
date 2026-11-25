package com.aulara.organization;

import com.aulara.common.observability.JobRunRecorder;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Job-run visibility + metrics on real PostgreSQL (Phase 27 PR-C). Proves the kernel {@link
 * JobRunRecorder} both writes the queryable {@code job_runs} row and moves the alertable meters, for a
 * successful run and a failed one — and that a failure is recorded then rethrown so the scheduler still
 * sees it. Also proves the outbox depth/age gauges are registered (the "money events stuck?" signal).
 */
@SpringBootTest(properties = {"eureka.client.enabled=false", "spring.jpa.hibernate.ddl-auto=validate",
        "aulara.platform.admin.email=ops@aulara.test", "aulara.platform.admin.password=platform-secret-1"})
@Testcontainers
class JobRunRecorderIntegrationTest {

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
    private JobRunRecorder recorder;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private MeterRegistry meters;

    private long rows(String job, String outcome) {
        Long n = jdbc.queryForObject(
                "SELECT count(*) FROM job_runs WHERE job = ? AND outcome = ?", Long.class, job, outcome);
        return n == null ? 0 : n;
    }

    @Test
    void successWritesRowAndMovesMeters() {
        recorder.record("probe-ok", () -> { /* a trivial successful run */ });

        assertThat(rows("probe-ok", "SUCCESS")).isEqualTo(1);
        assertThat(meters.get("aulara.job.runs").tags("job", "probe-ok", "outcome", "SUCCESS")
                .counter().count()).isEqualTo(1.0);
        assertThat(meters.get("aulara.job.last.success.seconds").tags("job", "probe-ok")
                .gauge().value()).isGreaterThan(0.0);
    }

    @Test
    void failureRecordsFailedRunAndRethrows() {
        assertThatThrownBy(() -> recorder.record("probe-fail", JobRunRecorder.SCOPE_ALL, () -> {
            throw new IllegalStateException("boom");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(rows("probe-fail", "FAILED")).isEqualTo(1);
        assertThat(meters.get("aulara.job.runs").tags("job", "probe-fail", "outcome", "FAILED")
                .counter().count()).isEqualTo(1.0);
    }

    @Test
    void outboxDepthGaugesAreRegistered() {
        // The "money events stuck?" signal: the gauges must exist and be scrapeable, returning a sane
        // non-negative value. We deliberately do NOT assert a specific count — the app publishes
        // registry/seed events to the outbox on boot (and the drainer may or may not have cleared them
        // yet), so the live depth is not zero and is timing-dependent; registration + scrapeability is
        // the invariant under test. (meters.get(...) throws if a gauge is missing.)
        assertThat(meters.get("aulara.outbox.pending").gauge().value()).isGreaterThanOrEqualTo(0.0);
        assertThat(meters.get("aulara.outbox.oldest.age.seconds").gauge().value()).isGreaterThanOrEqualTo(0.0);
        assertThat(meters.get("aulara.outbox.failed").gauge().value()).isGreaterThanOrEqualTo(0.0);
    }
}
