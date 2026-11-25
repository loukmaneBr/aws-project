package com.aulara.subscription.config;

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
 * declaring services). Every work queue dead-letters into the shared DLX; a message that exhausts
 * listener retries parks in {@code tutoring.events.dlq} instead of looping (Step 15).
 */
@Configuration
public class RabbitConfig {

    /** Own queue (queue-per-consumer-group) for the organization registry feed — see {@code RegistryEventConsumer}. */
    public static final String REGISTRY_QUEUE = "organization.registry.subscription.queue";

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

    // --- consumed ---

    // Organization registry feed (H3): keeps the local organizations_ref read-model current so the
    // service can derive "today" in each org's own timezone. Its own durable queue dead-letters into
    // the shared DLX; only the organization.* routing keys are bound (branches are not needed here).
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

    @Bean
    public Queue attendanceMarkedQueue() {
        return EventTopology.durableQueue(EventChannels.Q_ATTENDANCE_MARKED);
    }

    @Bean
    public Binding attendanceMarkedBinding() {
        return EventTopology.bind(attendanceMarkedQueue(), tutoringEventsExchange(),
                EventChannels.RK_ATTENDANCE_MARKED);
    }

    /** Corrections (Phase 15): the pack delta of an amended attendance mark. */
    @Bean
    public Queue attendanceCorrectedQueue() {
        return EventTopology.durableQueue(EventChannels.Q_ATTENDANCE_CORRECTED);
    }

    @Bean
    public Binding attendanceCorrectedBinding() {
        return EventTopology.bind(attendanceCorrectedQueue(), tutoringEventsExchange(),
                EventChannels.RK_ATTENDANCE_CORRECTED);
    }

    // --- published (owned event types) ---

    @Bean
    public Queue subscriptionExpiredQueue() {
        return EventTopology.durableQueue(EventChannels.Q_SUBSCRIPTION_EXPIRED);
    }

    @Bean
    public Binding subscriptionExpiredBinding() {
        return EventTopology.bind(subscriptionExpiredQueue(), tutoringEventsExchange(),
                EventChannels.RK_SUBSCRIPTION_EXPIRED);
    }

    @Bean
    public Queue subscriptionExpiringSoonQueue() {
        return EventTopology.durableQueue(EventChannels.Q_SUBSCRIPTION_EXPIRING_SOON);
    }

    @Bean
    public Binding subscriptionExpiringSoonBinding() {
        return EventTopology.bind(subscriptionExpiringSoonQueue(), tutoringEventsExchange(),
                EventChannels.RK_SUBSCRIPTION_EXPIRING_SOON);
    }

    @Bean
    public Queue renewalRequestedQueue() {
        return EventTopology.durableQueue(EventChannels.Q_SUBSCRIPTION_RENEWAL_REQUESTED);
    }

    @Bean
    public Binding renewalRequestedBinding() {
        return EventTopology.bind(renewalRequestedQueue(), tutoringEventsExchange(),
                EventChannels.RK_SUBSCRIPTION_RENEWAL_REQUESTED);
    }

    @Bean
    public Queue renewalDecidedQueue() {
        return EventTopology.durableQueue(EventChannels.Q_SUBSCRIPTION_RENEWAL_DECIDED);
    }

    @Bean
    public Binding renewalDecidedBinding() {
        return EventTopology.bind(renewalDecidedQueue(), tutoringEventsExchange(),
                EventChannels.RK_SUBSCRIPTION_RENEWAL_DECIDED);
    }

    // Phase C: attendance.unentitled is emitted here and consumed by notification-service. Declared so
    // the topology exists and tests can observe the emission; notification-service also declares + consumes it.
    @Bean
    public Queue unentitledAttendanceQueue() {
        return EventTopology.durableQueue(EventChannels.Q_UNENTITLED_ATTENDANCE_NOTIFICATION);
    }

    @Bean
    public Binding unentitledAttendanceBinding() {
        return EventTopology.bind(unentitledAttendanceQueue(), tutoringEventsExchange(),
                EventChannels.RK_UNENTITLED_ATTENDANCE);
    }
}
