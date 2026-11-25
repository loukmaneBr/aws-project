package com.aulara.common.rls;

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.env.Environment;

import javax.sql.DataSource;

/**
 * Wraps every service DataSource in an {@link RlsDataSource} (Phase 29), so RLS scoping is applied at the
 * connection layer with no per-repository code. Reads the {@code aulara.rls.enabled} flag once; wrapping
 * is unconditional (limited to relational services by the DataSource type check) because the FORCE RLS
 * migration may already have run — with the flag off the wrapper sets the maintenance sentinel
 * ({@code app.current_org = 0}) on every borrow, keeping the app working with the app-layer filter as the
 * primary lock.
 */
public class RlsDataSourceBeanPostProcessor implements BeanPostProcessor, EnvironmentAware {

    private boolean enabled;

    @Override
    public void setEnvironment(Environment environment) {
        this.enabled = environment.getProperty("aulara.rls.enabled", Boolean.class, false);
    }

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        if (bean instanceof RlsDataSource) {
            return bean; // already wrapped
        }
        if (bean instanceof DataSource dataSource) {
            return new RlsDataSource(dataSource, enabled);
        }
        return bean;
    }
}
