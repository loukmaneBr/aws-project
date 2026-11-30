package com.aulara.organization;

import com.aulara.organization.service.DunningJob;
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

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Replica safety of the scheduled business jobs on real PostgreSQL: the same job fired concurrently (as
 * two pods would at the same cron instant) and again right after must execute exactly once — the
 * {@code shedlock} row (Flyway V19) admits one holder, and {@code lockAtLeastFor} stops a late replica
 * (clock skew) from re-running a job that just finished.
 */
@SpringBootTest(properties = {"eureka.client.enabled=false", "spring.jpa.hibernate.ddl-auto=validate",
        "aulara.platform.admin.email=ops@aulara.test", "aulara.platform.admin.password=platform-secret-1"})
@Testcontainers
class SchedulerLockIntegrationTest {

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
    private DunningJob dunningJob;
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void concurrentAndRepeatedFiringsRunTheJobOnce() throws Exception {
        ExecutorService pods = Executors.newFixedThreadPool(4);
        CountDownLatch fire = new CountDownLatch(1);
        for (int i = 0; i < 4; i++) {
            pods.submit(() -> {
                fire.await();
                dunningJob.sweep();
                return null;
            });
        }
        fire.countDown();
        pods.shutdown();
        assertThat(pods.awaitTermination(1, TimeUnit.MINUTES)).isTrue();

        dunningJob.sweep(); // a late replica, still inside lockAtLeastFor

        Long runs = jdbc.queryForObject("SELECT count(*) FROM job_runs WHERE job = 'dunning'", Long.class);
        assertThat(runs).as("the job body ran exactly once").isEqualTo(1L);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM shedlock WHERE name = 'organization.dunning' AND lock_until > locked_at",
                Long.class)).isEqualTo(1L);
    }
}
