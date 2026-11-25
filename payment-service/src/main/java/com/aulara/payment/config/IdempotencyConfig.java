package com.aulara.payment.config;

import com.aulara.common.idempotency.ClientOperationCleanup;
import com.aulara.common.idempotency.ClientOperationStore;
import com.aulara.common.idempotency.JdbcClientOperationStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;

/**
 * Wires the shared op-id (Idempotency-Key) store for the payment-record endpoint (Phase 13) plus its
 * retention job. Scheduling is already enabled by {@link OutboxConfig}.
 */
@Configuration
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
