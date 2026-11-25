package com.aulara.organization.config;

import com.aulara.common.observability.JobRunRecorder;
import com.aulara.common.observability.OutboxMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

/** Phase 27 PR-C: job-run visibility + metrics, and the outbox depth/age gauges (money events stuck?). */
@Configuration
public class ObservabilityConfig {

    @Bean
    public JobRunRecorder jobRunRecorder(DataSource dataSource, MeterRegistry meters) {
        return new JobRunRecorder(dataSource, meters);
    }

    @Bean
    public OutboxMetrics outboxMetrics(DataSource dataSource, MeterRegistry meters) {
        return new OutboxMetrics(dataSource, meters);
    }
}
