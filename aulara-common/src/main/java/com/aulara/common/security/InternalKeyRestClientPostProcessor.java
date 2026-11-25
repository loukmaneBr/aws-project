package com.aulara.common.security;

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.web.client.RestClient;

/**
 * H6 — attaches {@link InternalKeyInterceptor} to every {@code RestClient.Builder} bean, so any
 * inter-service call carries the shared internal key. Mirrors
 * {@code RestClientCorrelationPostProcessor}: the services define their builders manually (plain
 * {@code @Primary} + {@code @LoadBalanced}, the Eureka-transport fix), so a plain
 * {@code RestClientCustomizer} would not reach them. Idempotent — added once per builder; the
 * interceptor itself is a no-op when no secret is configured.
 */
public class InternalKeyRestClientPostProcessor implements BeanPostProcessor {

    private final InternalKeyInterceptor interceptor;

    public InternalKeyRestClientPostProcessor(InternalKeyInterceptor interceptor) {
        this.interceptor = interceptor;
    }

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        if (bean instanceof RestClient.Builder builder) {
            builder.requestInterceptors(interceptors -> {
                boolean present = interceptors.stream().anyMatch(i -> i instanceof InternalKeyInterceptor);
                if (!present) {
                    interceptors.add(interceptor);
                }
            });
        }
        return bean;
    }
}
