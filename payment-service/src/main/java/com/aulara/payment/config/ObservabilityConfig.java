package com.aulara.payment.config;

import com.aulara.common.observability.OutboxMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

/** Phase 27 PR-C: the outbox depth/age gauges — is the money ledger's event stream stuck? */
@Configuration
public class ObservabilityConfig {

    @Bean
    public OutboxMetrics outboxMetrics(DataSource dataSource, MeterRegistry meters) {
        return new OutboxMetrics(dataSource, meters);
    }
}
