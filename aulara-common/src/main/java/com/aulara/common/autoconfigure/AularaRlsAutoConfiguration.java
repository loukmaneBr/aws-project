package com.aulara.common.autoconfigure;

import com.aulara.common.rls.RlsDataSourceBeanPostProcessor;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.datasource.DelegatingDataSource;

/**
 * Registers the RLS datasource wrapper for any service with spring-jdbc on its classpath — i.e. the
 * relational services (Phase 29). The wrapper enforces PostgreSQL Row-Level Security per connection
 * borrow; behavior is gated by {@code aulara.rls.enabled} (off by default). Non-relational services
 * (gateway, notification) have no {@link DelegatingDataSource} on the classpath and are unaffected.
 */
@AutoConfiguration
@ConditionalOnClass(DelegatingDataSource.class)
public class AularaRlsAutoConfiguration {

    /** Static: a bean post-processor must be instantiated before the DataSource bean it wraps. */
    @Bean
    public static BeanPostProcessor rlsDataSourceBeanPostProcessor() {
        return new RlsDataSourceBeanPostProcessor();
    }
}
