package com.aulara.user.config;

import com.aulara.common.messaging.EventChannels;
import com.aulara.common.messaging.EventTopology;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import com.aulara.common.messaging.EventMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Consumes {@code organization.*} registry events into the local read-model (Phase 03). Its own
 * queue (queue-per-consumer-group) dead-letters into the shared DLX like every other work queue.
 */
@Configuration
public class RegistryRabbitConfig {

    /** This service's registry read-model queue. */
    public static final String QUEUE = "organization.registry.user.queue";

    @Bean
    public MessageConverter messageConverter() {
        return EventMessageConverter.tolerant();
    }

    @Bean
    public TopicExchange tutoringEventsExchange() {
        return EventTopology.eventsExchange();
    }

    @Bean
    public TopicExchange deadLetterExchange() {
        return EventTopology.deadLetterExchange();
    }

    @Bean
    public Queue deadLetterQueue() {
        return EventTopology.deadLetterQueue();
    }

    @Bean
    public Binding deadLetterBinding() {
        return EventTopology.deadLetterBinding();
    }

    @Bean
    public Queue organizationRegistryQueue() {
        return EventTopology.durableQueue(QUEUE);
    }

    @Bean
    public Binding organizationCreatedBinding() {
        return EventTopology.bind(organizationRegistryQueue(), tutoringEventsExchange(),
                EventChannels.RK_ORGANIZATION_CREATED);
    }

    @Bean
    public Binding organizationUpdatedBinding() {
        return EventTopology.bind(organizationRegistryQueue(), tutoringEventsExchange(),
                EventChannels.RK_ORGANIZATION_UPDATED);
    }

    @Bean
    public Binding branchCreatedBinding() {
        return EventTopology.bind(organizationRegistryQueue(), tutoringEventsExchange(),
                EventChannels.RK_BRANCH_CREATED);
    }

    @Bean
    public Binding branchUpdatedBinding() {
        return EventTopology.bind(organizationRegistryQueue(), tutoringEventsExchange(),
                EventChannels.RK_BRANCH_UPDATED);
    }
}
