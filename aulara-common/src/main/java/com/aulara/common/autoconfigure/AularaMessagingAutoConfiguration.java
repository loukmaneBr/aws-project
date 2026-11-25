package com.aulara.common.autoconfigure;

import com.aulara.common.messaging.AmqpCorrelationBeanPostProcessor;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Bean;

/**
 * AMQP-side correlation wiring, active only in services that actually use RabbitMQ (the gateway,
 * infra services and non-messaging domain services skip it via the class condition).
 */
@AutoConfiguration
@ConditionalOnClass(RabbitTemplate.class)
public class AularaMessagingAutoConfiguration {

    /** Static: bean post-processors must be instantiated before regular beans. */
    @Bean
    public static BeanPostProcessor amqpCorrelationBeanPostProcessor() {
        return new AmqpCorrelationBeanPostProcessor();
    }
}
