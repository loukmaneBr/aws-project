package com.aulara.common.messaging;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;

import static org.assertj.core.api.Assertions.assertThat;

class QueueTypeBeanPostProcessorTest {

    private final QueueTypeBeanPostProcessor quorum = new QueueTypeBeanPostProcessor("quorum");

    @Test
    void sharedDurableQueuesBecomeQuorumAndKeepTheirDeadLetterArguments() {
        Queue work = (Queue) quorum.postProcessAfterInitialization(EventTopology.durableQueue("session.created.queue"), "q");
        Queue dlq = (Queue) quorum.postProcessAfterInitialization(EventTopology.deadLetterQueue(), "dlq");

        assertThat(work.getArguments())
                .containsEntry("x-queue-type", "quorum")
                .containsEntry("x-dead-letter-exchange", EventTopology.DLX)
                .containsEntry("x-dead-letter-routing-key", "session.created.queue");
        assertThat(dlq.getArguments()).containsEntry("x-queue-type", "quorum");
    }

    @Test
    void queuesInsideADeclarablesCollectionBecomeQuorumToo() {
        org.springframework.amqp.core.Declarables topology = new org.springframework.amqp.core.Declarables(
                EventTopology.deadLetterQueue(), EventTopology.durableQueue("session.created.queue"),
                EventTopology.deadLetterExchange());

        quorum.postProcessAfterInitialization(topology, "notificationTopology");

        assertThat(topology.getDeclarablesByType(Queue.class))
                .hasSize(2).allMatch(q -> "quorum".equals(q.getArguments().get("x-queue-type")));
    }

    @Test
    void exclusiveAutoDeleteOrExplicitlyTypedQueuesAreLeftAlone() {
        Queue exclusive = new Queue("reply", false, true, true);
        Queue typed = QueueBuilder.durable("stream.q").withArgument("x-queue-type", "stream").build();

        quorum.postProcessAfterInitialization(exclusive, "e");
        quorum.postProcessAfterInitialization(typed, "t");

        assertThat(exclusive.getArguments()).doesNotContainKey("x-queue-type");
        assertThat(typed.getArguments()).containsEntry("x-queue-type", "stream");
    }
}
