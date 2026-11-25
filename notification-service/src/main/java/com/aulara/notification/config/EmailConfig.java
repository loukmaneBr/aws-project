package com.aulara.notification.config;

import com.aulara.common.messaging.EventTopology;
import org.springframework.amqp.core.Queue;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Email dispatch wiring (Phase 24): binds {@link EmailProperties} and declares the internal
 * dispatch queue. The queue is a plain work queue reached over the default exchange (routing key =
 * queue name) — it carries no domain event, it is this service's own async buffer so a provider
 * outage never blocks the event consumers. It dead-letters into the shared DLX (via the topology
 * factory), so a permanently failing send parks in the DLQ rather than looping.
 */
@Configuration
@EnableConfigurationProperties(EmailProperties.class)
public class EmailConfig {

    /** Internal async dispatch queue for the email channel. */
    public static final String EMAIL_DISPATCH_QUEUE = "notification.dispatch.email";

    @Bean
    public Queue emailDispatchQueue() {
        return EventTopology.durableQueue(EMAIL_DISPATCH_QUEUE);
    }
}
