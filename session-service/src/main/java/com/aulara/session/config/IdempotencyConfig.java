package com.aulara.session.config;

import com.aulara.common.idempotency.ClientOperationCleanup;
import com.aulara.common.idempotency.ClientOperationStore;
import com.aulara.common.idempotency.JdbcClientOperationStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;

import javax.sql.DataSource;

/**
 * Wires the shared op-id (Idempotency-Key) store for the attendance-submit endpoint (Phase 13) plus
 * its retention job, and enables scheduling for that job (session-service has no other scheduler).
 */
@Configuration
@EnableScheduling
public class IdempotencyConfig {

    @Bean
    public ClientOperationStore clientOperationStore(DataSource dataSource) {
        return new JdbcClientOperationStore(dataSource);
    }

    @Bean
    public ClientOperationCleanup clientOperationCleanup(DataSource dataSource,
            @Value("${aulara.idempotency.retention-days:30}") int retentionDays) {
        return new ClientOperationCleanup(new JdbcTemplate(dataSource), retentionDays);
    }
}
