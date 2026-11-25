package com.aulara.course.config;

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
 * Consumes {@code organization.*} and {@code branch.*} registry events into the local read-model
 * (Phase 06). Its own queue (queue-per-consumer-group) dead-letters into the shared DLX.
 */
@Configuration
public class RegistryRabbitConfig {

    public static final String QUEUE = "organization.registry.course.queue";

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
    public Queue registryQueue() {
        return EventTopology.durableQueue(QUEUE);
    }

    @Bean
    public Binding organizationCreatedBinding() {
        return EventTopology.bind(registryQueue(), tutoringEventsExchange(), EventChannels.RK_ORGANIZATION_CREATED);
    }

    @Bean
    public Binding organizationUpdatedBinding() {
        return EventTopology.bind(registryQueue(), tutoringEventsExchange(), EventChannels.RK_ORGANIZATION_UPDATED);
    }

    @Bean
    public Binding branchCreatedBinding() {
        return EventTopology.bind(registryQueue(), tutoringEventsExchange(), EventChannels.RK_BRANCH_CREATED);
    }

    @Bean
    public Binding branchUpdatedBinding() {
        return EventTopology.bind(registryQueue(), tutoringEventsExchange(), EventChannels.RK_BRANCH_UPDATED);
    }

    // Entitlement feed (Phase 18): the commercial state stream, consumed into the allowance cache.
    @Bean
    public Queue entitlementFeedQueue() {
        return EventTopology.durableQueue(EventChannels.Q_SAAS_SUBSCRIPTION_CHANGED_ENTITLEMENT);
    }

    @Bean
    public Binding entitlementFeedBinding() {
        return EventTopology.bind(entitlementFeedQueue(), tutoringEventsExchange(),
                EventChannels.RK_SAAS_SUBSCRIPTION_CHANGED);
    }
}
