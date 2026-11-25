package com.aulara.organization.config;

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
 * Messaging config. organization-service was producer-only until Phase 18, when it began consuming the
 * enrollment usage stream — so it now also declares that queue and the dead-letter topology consumers
 * need. It keeps the shared topic exchange and the Jackson-3 converter (trusting the shared event
 * package for {@code __TypeId__} handling).
 */
@Configuration
public class RabbitConfig {

    @Bean
    public MessageConverter messageConverter() {
        return EventMessageConverter.tolerant();
    }

    @Bean
    public TopicExchange tutoringEventsExchange() {
        return EventTopology.eventsExchange();
    }

    // --- dead-letter topology (needed now that we consume) ---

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

    // --- enrollment usage stream (Phase 18): one queue bound to both activated and ended ---

    @Bean
    public Queue enrollmentUsageQueue() {
        return EventTopology.durableQueue(EventChannels.Q_ENROLLMENT_USAGE);
    }

    @Bean
    public Binding enrollmentActivatedBinding() {
        return EventTopology.bind(enrollmentUsageQueue(), tutoringEventsExchange(),
                EventChannels.RK_ENROLLMENT_ACTIVATED);
    }

    @Bean
    public Binding enrollmentEndedBinding() {
        return EventTopology.bind(enrollmentUsageQueue(), tutoringEventsExchange(),
                EventChannels.RK_ENROLLMENT_ENDED);
    }
}
