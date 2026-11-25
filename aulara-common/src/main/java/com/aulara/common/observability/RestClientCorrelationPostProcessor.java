package com.aulara.common.observability;

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.web.client.RestClient;

/**
 * Attaches {@link CorrelationHeaderInterceptor} to every {@code RestClient.Builder} bean — the
 * services define their builders manually (plain {@code @Primary} + {@code @LoadBalanced}, the
 * Eureka-transport fix), so a plain {@code RestClientCustomizer} would not reach them. Idempotent:
 * the interceptor is added once per builder.
 */
public class RestClientCorrelationPostProcessor implements BeanPostProcessor {

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        if (bean instanceof RestClient.Builder builder) {
            builder.requestInterceptors(interceptors -> {
                boolean present = interceptors.stream().anyMatch(i -> i instanceof CorrelationHeaderInterceptor);
                if (!present) {
                    interceptors.add(new CorrelationHeaderInterceptor());
                }
            });
        }
        return bean;
    }
}
