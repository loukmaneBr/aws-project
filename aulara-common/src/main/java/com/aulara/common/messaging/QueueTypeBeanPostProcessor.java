package com.aulara.common.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.Queue;
import org.springframework.beans.factory.config.BeanPostProcessor;

/**
 * Declares every durable, shared work queue (event queues, registry queues, the DLQ, the e-mail queue) as
 * a RabbitMQ <b>quorum</b> queue when {@code aulara.messaging.queue-type=quorum}.
 *
 * <p>Quorum queues are replicated (Raft) across the members of a RabbitMQ cluster, so a broker pod can be
 * lost without losing queued messages; they are always durable and keep working with publisher confirms,
 * manual/auto acks, dead-lettering ({@code x-dead-letter-exchange}) and the existing bindings.
 *
 * <p>Applied as a post-processor so every queue bean in every service gets the same argument — RabbitMQ
 * rejects redeclaring a queue with a different type ({@code PRECONDITION_FAILED}), so all services must
 * agree. Default is {@code classic} (single broker in Docker Compose, kind and DEV): nothing changes.
 * Switching an EXISTING broker from classic to quorum requires deleting the classic queues first — see
 * {@code scripts/aws/rabbitmq-queue-migration.sh}.
 *
 * <p>Skipped: exclusive or auto-delete queues (quorum queues cannot be either), non-durable queues, and
 * queues that already set {@code x-queue-type} explicitly.
 */
public class QueueTypeBeanPostProcessor implements BeanPostProcessor {

    public static final String QUEUE_TYPE_ARG = "x-queue-type";
    private static final Logger log = LoggerFactory.getLogger(QueueTypeBeanPostProcessor.class);

    private final String queueType;

    public QueueTypeBeanPostProcessor(String queueType) {
        this.queueType = queueType;
    }

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        if (bean instanceof Queue queue) {
            apply(queue);
        } else if (bean instanceof Declarables declarables) {
            // Topology declared as one collection bean (e.g. notification-service): its queues are not beans.
            declarables.getDeclarablesByType(Queue.class).forEach(this::apply);
        }
        return bean;
    }

    private void apply(Queue queue) {
        if (eligible(queue)) {
            queue.addArgument(QUEUE_TYPE_ARG, queueType);
            log.debug("queue {} declared as {}", queue.getName(), queueType);
        }
    }

    private static boolean eligible(Queue queue) {
        return queue.isDurable() && !queue.isExclusive() && !queue.isAutoDelete()
                && !queue.getArguments().containsKey(QUEUE_TYPE_ARG);
    }
}
