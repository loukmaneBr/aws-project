package com.aulara.common.autoconfigure;

import com.aulara.common.messaging.AmqpCorrelationBeanPostProcessor;
import com.aulara.common.messaging.QueueTypeBeanPostProcessor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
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

    /**
     * HA brokers only (DEMO): {@code AULARA_MESSAGING_QUEUE_TYPE=quorum} declares every shared queue as a
     * replicated quorum queue. Absent / {@code classic} (default) leaves the topology unchanged.
     */
    @Bean
    @ConditionalOnProperty(name = "aulara.messaging.queue-type", havingValue = "quorum")
    public static BeanPostProcessor quorumQueueTypeBeanPostProcessor() {
        return new QueueTypeBeanPostProcessor("quorum");
    }
}
