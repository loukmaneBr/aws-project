package com.aulara.common.messaging;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;

/**
 * Shared RabbitMQ topology factory. Several services declare the SAME queues (topology-as-code is
 * idempotent only while every declarer uses identical arguments — RabbitMQ rejects a redeclaration
 * with different args with PRECONDITION_FAILED). Building every queue through this helper keeps the
 * dead-letter arguments consistent across all services.
 *
 * <p>Dead-lettering (blueprint §14.7): a message that exhausts listener retries is rejected and
 * routed to {@link #DLX} with its original queue name as the routing key, landing in the single
 * parking queue {@link #DLQ} for inspection/replay — poison messages never loop forever.
 */
public final class EventTopology {

    public static final String DLX = "tutoring.events.dlx";
    public static final String DLQ = "tutoring.events.dlq";

    private EventTopology() {
    }

    public static TopicExchange eventsExchange() {
        return new TopicExchange(EventChannels.EXCHANGE, true, false);
    }

    public static TopicExchange deadLetterExchange() {
        return new TopicExchange(DLX, true, false);
    }

    /** The parking queue: everything dead-lettered, keyed by its original queue name. */
    public static Queue deadLetterQueue() {
        return QueueBuilder.durable(DLQ).build();
    }

    public static Binding deadLetterBinding() {
        return BindingBuilder.bind(deadLetterQueue()).to(deadLetterExchange()).with("#");
    }

    /** A durable work queue that dead-letters into {@link #DLX} under its own name. */
    public static Queue durableQueue(String name) {
        return QueueBuilder.durable(name)
                .withArgument("x-dead-letter-exchange", DLX)
                .withArgument("x-dead-letter-routing-key", name)
                .build();
    }

    public static Binding bind(Queue queue, TopicExchange exchange, String routingKey) {
        return BindingBuilder.bind(queue).to(exchange).with(routingKey);
    }
}
