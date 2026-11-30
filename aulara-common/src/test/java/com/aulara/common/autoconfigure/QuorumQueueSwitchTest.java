package com.aulara.common.autoconfigure;

import com.aulara.common.messaging.EventTopology;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Queue;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The queue-type switch through a real Spring context: only {@code aulara.messaging.queue-type=quorum}
 * turns the shared queues into quorum queues; absent or {@code classic}, the topology is untouched.
 * (Deployments set it via {@code AULARA_MESSAGING_QUEUE_TYPE}, mapped explicitly in config-repo/application.yml —
 * relaxed env binding alone would read that variable as {@code aulara.messaging.queue.type}.)
 */
class QuorumQueueSwitchTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(AularaMessagingAutoConfiguration.class))
            .withUserConfiguration(Topology.class);

    @Configuration(proxyBeanMethods = false)
    static class Topology {
        @Bean
        Queue workQueue() {
            return EventTopology.durableQueue("session.created.queue");
        }
    }

    @Test
    void quorumWhenEnabled() {
        runner.withPropertyValues("aulara.messaging.queue-type=quorum").run(ctx ->
                assertThat(ctx.getBean(Queue.class).getArguments()).containsEntry("x-queue-type", "quorum"));
    }

    @Test
    void classicByDefaultAndWhenSetToClassic() {
        runner.run(ctx -> assertThat(ctx.getBean(Queue.class).getArguments()).doesNotContainKey("x-queue-type"));
        runner.withPropertyValues("aulara.messaging.queue-type=classic").run(ctx ->
                assertThat(ctx.getBean(Queue.class).getArguments()).doesNotContainKey("x-queue-type"));
    }
}
