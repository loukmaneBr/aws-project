package com.aulara.course;

import com.aulara.common.event.EnrollmentActivatedEvent;
import com.aulara.common.messaging.EventChannels;
import com.aulara.course.messaging.EnrollmentEventPublisher;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SpanProcessor;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Trace continuity across the broker (Phase 27 PR-B, the phase's linchpin DoD): one HTTP request that
 * publishes an event in-path, and the consumer that receives it, are <b>one trace</b>. Proven on real
 * RabbitMQ with an in-memory span exporter: the SERVER span (HTTP), the PRODUCER span (AMQP publish)
 * and the CONSUMER span (AMQP receive) share a single trace id — trace context rides the message
 * headers, so a flow is followable end to end even though it crossed the broker.
 *
 * <p>An in-path publisher is used deliberately: the outbox publishers (money/entitlement) drain on a
 * scheduled thread, so their publish is a <em>separate</em> trace by design — the request's trace ends
 * at commit.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"eureka.client.enabled=false", "spring.jpa.hibernate.ddl-auto=validate",
                "management.tracing.sampling.probability=1.0"})
@Testcontainers
class TraceContinuityIntegrationTest {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    @Container
    static RabbitMQContainer rabbit = new RabbitMQContainer("rabbitmq:3-management-alpine")
            .withStartupTimeout(java.time.Duration.ofMinutes(4));

    static final CountDownLatch consumed = new CountDownLatch(1);

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.rabbitmq.host", rabbit::getHost);
        registry.add("spring.rabbitmq.port", rabbit::getAmqpPort);
        registry.add("spring.rabbitmq.username", rabbit::getAdminUsername);
        registry.add("spring.rabbitmq.password", rabbit::getAdminPassword);
    }

    /** Captures every finished span, plus a probe queue/listener and an endpoint that publishes in-path. */
    @TestConfiguration
    static class TracingProbe {

        @Bean
        InMemorySpanExporter inMemorySpanExporter() {
            return InMemorySpanExporter.create();
        }

        @Bean
        SpanProcessor testSpanProcessor(InMemorySpanExporter exporter) {
            return SimpleSpanProcessor.create(exporter);
        }

        @Bean
        TopicExchange eventsExchange() {
            return new TopicExchange(EventChannels.EXCHANGE, true, false);
        }

        @Bean
        Queue traceProbeQueue() {
            return new Queue("trace.probe.queue", false, false, true);
        }

        @Bean
        Binding traceProbeBinding(Queue traceProbeQueue, TopicExchange eventsExchange) {
            return BindingBuilder.bind(traceProbeQueue).to(eventsExchange).with(EventChannels.RK_ENROLLMENT_ACTIVATED);
        }

        @Bean
        ProbeListener probeListener() {
            return new ProbeListener();
        }

        @Bean
        ProbePublishController probePublishController(EnrollmentEventPublisher publisher) {
            return new ProbePublishController(publisher);
        }
    }

    static class ProbeListener {
        @RabbitListener(queues = "trace.probe.queue")
        void onEvent(EnrollmentActivatedEvent event) {
            consumed.countDown();
        }
    }

    @RestController
    static class ProbePublishController {
        private final EnrollmentEventPublisher publisher;

        ProbePublishController(EnrollmentEventPublisher publisher) {
            this.publisher = publisher;
        }

        /** Publishes in-path within the HTTP request, so the publish span is a child of the server span. */
        @PostMapping("/test/trace/publish")
        void publish() {
            publisher.publishActivated(new EnrollmentActivatedEvent(1L, 2L, 3L));
        }
    }

    @Autowired
    private Environment environment;
    @Autowired
    private InMemorySpanExporter spans;

    private RestClient rest() {
        return RestClient.builder()
                .baseUrl("http://localhost:" + environment.getProperty("local.server.port"))
                .requestFactory(new JdkClientHttpRequestFactory())
                .build();
    }

    @Test
    void oneTraceSpansHttpPublishAndConsume() throws InterruptedException {
        rest().post().uri("/test/trace/publish").retrieve().toBodilessEntity();

        assertThat(consumed.await(15, TimeUnit.SECONDS)).as("the probe listener received the event").isTrue();

        // The consume span ends after the listener method returns; poll until all three kinds are in.
        Set<String> common = Set.of();
        long deadline = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < deadline) {
            List<SpanData> finished = spans.getFinishedSpanItems();
            Set<String> server = traceIdsOfKind(finished, SpanKind.SERVER);
            Set<String> producer = traceIdsOfKind(finished, SpanKind.PRODUCER);
            Set<String> consumer = traceIdsOfKind(finished, SpanKind.CONSUMER);
            common = server.stream().filter(producer::contains).filter(consumer::contains)
                    .collect(Collectors.toSet());
            if (!common.isEmpty()) {
                break;
            }
            Thread.sleep(100);
        }

        assertThat(common)
                .as("exactly one trace id spans the HTTP server, the AMQP publish, and the AMQP consume")
                .hasSize(1);
    }

    private static Set<String> traceIdsOfKind(List<SpanData> spans, SpanKind kind) {
        return spans.stream().filter(s -> s.getKind() == kind).map(SpanData::getTraceId)
                .collect(Collectors.toSet());
    }
}
