package com.aulara.payment.config;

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
 * Topology-as-code via the shared {@link EventTopology} factory (identical queue args across all
 * declaring services); the published queue dead-letters into the shared DLX (Step 15).
 */
@Configuration
public class RabbitConfig {

    /** Own queue (queue-per-consumer-group) for the organization registry feed — see {@code RegistryEventConsumer}. */
    public static final String REGISTRY_QUEUE = "organization.registry.payment.queue";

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
    public Queue paymentRecordedQueue() {
        return EventTopology.durableQueue(EventChannels.Q_PAYMENT_RECORDED);
    }

    @Bean
    public Binding paymentRecordedBinding() {
        return EventTopology.bind(paymentRecordedQueue(), tutoringEventsExchange(),
                EventChannels.RK_PAYMENT_RECORDED);
    }

    // --- consumed (Phase A: subscription.created -> issue the plan's charge) ---

    @Bean
    public Queue subscriptionCreatedChargeQueue() {
        return EventTopology.durableQueue(EventChannels.Q_SUBSCRIPTION_CREATED_CHARGE);
    }

    @Bean
    public Binding subscriptionCreatedChargeBinding() {
        return EventTopology.bind(subscriptionCreatedChargeQueue(), tutoringEventsExchange(),
                EventChannels.RK_SUBSCRIPTION_CREATED);
    }

    // --- consumed (Phase C, optional: attendance.unentitled -> ad-hoc drop-in charge) ---

    @Bean
    public Queue unentitledAttendanceChargeQueue() {
        return EventTopology.durableQueue(EventChannels.Q_UNENTITLED_ATTENDANCE_CHARGE);
    }

    @Bean
    public Binding unentitledAttendanceChargeBinding() {
        return EventTopology.bind(unentitledAttendanceChargeQueue(), tutoringEventsExchange(),
                EventChannels.RK_UNENTITLED_ATTENDANCE);
    }

    // --- organization registry feed (L11): keeps organizations_ref current so charge/payment/receipt
    //     dates are judged in each org's own timezone ---

    @Bean
    public Queue registryQueue() {
        return EventTopology.durableQueue(REGISTRY_QUEUE);
    }

    @Bean
    public Binding organizationCreatedBinding() {
        return EventTopology.bind(registryQueue(), tutoringEventsExchange(), EventChannels.RK_ORGANIZATION_CREATED);
    }

    @Bean
    public Binding organizationUpdatedBinding() {
        return EventTopology.bind(registryQueue(), tutoringEventsExchange(), EventChannels.RK_ORGANIZATION_UPDATED);
    }
}
