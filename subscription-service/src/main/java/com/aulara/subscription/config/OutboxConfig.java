package com.aulara.subscription.config;

import com.aulara.common.outbox.OutboxCleanup;
import com.aulara.common.outbox.OutboxPublisher;
import com.aulara.common.outbox.OutboxRepublisher;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;

import javax.sql.DataSource;

/**
 * Wires the shared transactional outbox (Phase 12) against this service's datasource and broker.
 * The scheduled drainer/cleanup activate via the existing {@code @EnableScheduling} (SchedulingConfig).
 * A dedicated {@link ObjectMapper} is used so the outbox payload round-trip is independent of any
 * app-wide Jackson customization — the events are plain records and need no special configuration.
 */
@Configuration
public class OutboxConfig {

    private final ObjectMapper mapper = new ObjectMapper();

    @Bean
    public OutboxPublisher outboxPublisher(DataSource dataSource) {
        return new OutboxPublisher(new JdbcTemplate(dataSource), mapper);
    }

    @Bean
    public OutboxRepublisher outboxRepublisher(DataSource dataSource, RabbitTemplate rabbit,
            @Value("${aulara.outbox.batch-size:100}") int batchSize,
            @Value("${aulara.outbox.confirm-timeout-ms:5000}") long confirmTimeoutMs,
            @Value("${aulara.outbox.max-attempts:10}") int maxAttempts) {
        return new OutboxRepublisher(new JdbcTemplate(dataSource), rabbit, mapper, batchSize, confirmTimeoutMs,
                maxAttempts);
    }

    @Bean
    public OutboxCleanup outboxCleanup(DataSource dataSource,
            @Value("${aulara.outbox.retention-days:7}") int retentionDays) {
        return new OutboxCleanup(new JdbcTemplate(dataSource), retentionDays);
    }
}
