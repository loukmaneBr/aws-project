package com.aulara.notification.config;

import com.aulara.common.messaging.EventChannels;
import com.aulara.common.messaging.EventTopology;
import org.springframework.amqp.core.Declarable;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import com.aulara.common.messaging.EventMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Topology-as-code via the shared {@link EventTopology} factory: every queue this service consumes,
 * bound to the shared topic exchange, all dead-lettering into the shared DLX (Step 15).
 * attendance.marked gets a DEDICATED queue here — subscription-service owns
 * {@code attendance.marked.queue}; sharing it would split messages between the two consumers.
 */
@Configuration
public class RabbitConfig {

    /** This service's registry read-model queue (organization.* events — Phase 24 org-named email). */
    public static final String REGISTRY_QUEUE = "organization.registry.notification.queue";

    @Bean
    public MessageConverter messageConverter() {
        // Trust the shared events package and this service's own dispatch tasks (Phase 24 internal
        // queue), so both event payloads and EmailDispatchTask deserialize by their type header.
        return EventMessageConverter.tolerant("com.aulara.notification.dispatch");
    }

    @Bean
    public TopicExchange tutoringEventsExchange() {
        return EventTopology.eventsExchange();
    }

    @Bean
    public Declarables notificationTopology(TopicExchange exchange) {
        // Map.ofEntries rather than Map.of: the latter tops out at ten pairs, and corrections
        // (Phase 15) made this the eleventh.
        Map<String, String> queueToRoutingKey = Map.ofEntries(
                Map.entry(EventChannels.Q_ATTENDANCE_MARKED_NOTIFICATION, EventChannels.RK_ATTENDANCE_MARKED),
                Map.entry(EventChannels.Q_ATTENDANCE_CORRECTED_NOTIFICATION, EventChannels.RK_ATTENDANCE_CORRECTED),
                Map.entry(EventChannels.Q_SESSION_CREATED, EventChannels.RK_SESSION_CREATED),
                Map.entry(EventChannels.Q_SESSION_CANCELLED, EventChannels.RK_SESSION_CANCELLED),
                Map.entry(EventChannels.Q_SESSION_RESCHEDULED, EventChannels.RK_SESSION_RESCHEDULED),
                Map.entry(EventChannels.Q_TEACHER_SUBSTITUTED_NOTIFICATION, EventChannels.RK_TEACHER_SUBSTITUTED),
                Map.entry(EventChannels.Q_CHANGE_REQUEST_DECIDED, EventChannels.RK_CHANGE_REQUEST_DECIDED),
                Map.entry(EventChannels.Q_SUBSCRIPTION_EXPIRED, EventChannels.RK_SUBSCRIPTION_EXPIRED),
                Map.entry(EventChannels.Q_SUBSCRIPTION_EXPIRING_SOON, EventChannels.RK_SUBSCRIPTION_EXPIRING_SOON),
                Map.entry(EventChannels.Q_SUBSCRIPTION_RENEWAL_REQUESTED, EventChannels.RK_SUBSCRIPTION_RENEWAL_REQUESTED),
                Map.entry(EventChannels.Q_SUBSCRIPTION_RENEWAL_DECIDED, EventChannels.RK_SUBSCRIPTION_RENEWAL_DECIDED),
                Map.entry(EventChannels.Q_PAYMENT_RECORDED, EventChannels.RK_PAYMENT_RECORDED),
                Map.entry(EventChannels.Q_CHARGE_CREATED_NOTIFICATION, EventChannels.RK_CHARGE_CREATED),
                Map.entry(EventChannels.Q_UNENTITLED_ATTENDANCE_NOTIFICATION, EventChannels.RK_UNENTITLED_ATTENDANCE),
                Map.entry(EventChannels.Q_SAAS_BILLING_REMINDER_NOTIFICATION, EventChannels.RK_SAAS_BILLING_REMINDER));

        List<Declarable> declarables = new ArrayList<>();
        declarables.add(EventTopology.deadLetterExchange());
        declarables.add(EventTopology.deadLetterQueue());
        declarables.add(EventTopology.deadLetterBinding());
        queueToRoutingKey.forEach((queueName, routingKey) -> {
            Queue queue = EventTopology.durableQueue(queueName);
            declarables.add(queue);
            declarables.add(EventTopology.bind(queue, exchange, routingKey));
        });

        // One registry queue fed by both organization.* events (a single queue, two bindings) — the
        // read-model that lets outbound email name the sending organization.
        Queue registry = EventTopology.durableQueue(REGISTRY_QUEUE);
        declarables.add(registry);
        declarables.add(EventTopology.bind(registry, exchange, EventChannels.RK_ORGANIZATION_CREATED));
        declarables.add(EventTopology.bind(registry, exchange, EventChannels.RK_ORGANIZATION_UPDATED));
        return new Declarables(declarables);
    }
}
