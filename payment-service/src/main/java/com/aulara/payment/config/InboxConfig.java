package com.aulara.payment.config;

import com.aulara.common.inbox.JdbcProcessedEventStore;
import com.aulara.common.inbox.ProcessedEventStore;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

/** The shared consumer-inbox store, backed by this service's {@code processed_events} table (Phase A). */
@Configuration
public class InboxConfig {

    @Bean
    public ProcessedEventStore processedEventStore(DataSource dataSource, MeterRegistry meters) {
        return new JdbcProcessedEventStore(dataSource, meters);
    }
}
