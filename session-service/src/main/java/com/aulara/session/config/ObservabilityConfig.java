package com.aulara.session.config;

import com.aulara.common.observability.JobRunRecorder;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

/** Phase 27 PR-C: job-run visibility + metrics for this service's scheduled jobs. */
@Configuration
public class ObservabilityConfig {

    @Bean
    public JobRunRecorder jobRunRecorder(DataSource dataSource, MeterRegistry meters) {
        return new JobRunRecorder(dataSource, meters);
    }
}
