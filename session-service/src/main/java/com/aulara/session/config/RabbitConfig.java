package com.aulara.session.config;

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
 * declaring services). Every work queue dead-letters into the shared DLX (Step 15).
 */
@Configuration
public class RabbitConfig {

    /** This service's registry read-model queue (organization.* / branch.* events, Phase 07). */
    public static final String REGISTRY_QUEUE = "organization.registry.session.queue";

    @Bean
    public MessageConverter messageConverter() {
        // Jackson 3 converter; the shared event records must be trusted for __TypeId__ deserialization.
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
    public Queue attendanceMarkedQueue() {
        return EventTopology.durableQueue(EventChannels.Q_ATTENDANCE_MARKED);
    }

    @Bean
    public Binding attendanceMarkedBinding() {
        return EventTopology.bind(attendanceMarkedQueue(), tutoringEventsExchange(),
                EventChannels.RK_ATTENDANCE_MARKED);
    }

    @Bean
    public Queue sessionCreatedQueue() {
        return EventTopology.durableQueue(EventChannels.Q_SESSION_CREATED);
    }

    @Bean
    public Binding sessionCreatedBinding() {
        return EventTopology.bind(sessionCreatedQueue(), tutoringEventsExchange(),
                EventChannels.RK_SESSION_CREATED);
    }

    @Bean
    public Queue sessionCancelledQueue() {
        return EventTopology.durableQueue(EventChannels.Q_SESSION_CANCELLED);
    }

    @Bean
    public Binding sessionCancelledBinding() {
        return EventTopology.bind(sessionCancelledQueue(), tutoringEventsExchange(),
                EventChannels.RK_SESSION_CANCELLED);
    }

    @Bean
    public Queue sessionRescheduledQueue() {
        return EventTopology.durableQueue(EventChannels.Q_SESSION_RESCHEDULED);
    }

    @Bean
    public Binding sessionRescheduledBinding() {
        return EventTopology.bind(sessionRescheduledQueue(), tutoringEventsExchange(),
                EventChannels.RK_SESSION_RESCHEDULED);
    }

    @Bean
    public Queue changeRequestDecidedQueue() {
        return EventTopology.durableQueue(EventChannels.Q_CHANGE_REQUEST_DECIDED);
    }

    @Bean
    public Binding changeRequestDecidedBinding() {
        return EventTopology.bind(changeRequestDecidedQueue(), tutoringEventsExchange(),
                EventChannels.RK_CHANGE_REQUEST_DECIDED);
    }

    // ---- registry read-model (consumer) ------------------------------------------------------

    @Bean
    public Queue registryQueue() {
        return EventTopology.durableQueue(REGISTRY_QUEUE);
    }

    @Bean
    public Binding registryOrgCreatedBinding() {
        return EventTopology.bind(registryQueue(), tutoringEventsExchange(), EventChannels.RK_ORGANIZATION_CREATED);
    }

    @Bean
    public Binding registryOrgUpdatedBinding() {
        return EventTopology.bind(registryQueue(), tutoringEventsExchange(), EventChannels.RK_ORGANIZATION_UPDATED);
    }

    @Bean
    public Binding registryBranchCreatedBinding() {
        return EventTopology.bind(registryQueue(), tutoringEventsExchange(), EventChannels.RK_BRANCH_CREATED);
    }

    @Bean
    public Binding registryBranchUpdatedBinding() {
        return EventTopology.bind(registryQueue(), tutoringEventsExchange(), EventChannels.RK_BRANCH_UPDATED);
    }
}
