package com.aulara.notification;

import com.aulara.common.event.AttendanceMarkedEvent;
import com.aulara.common.event.OrganizationCreatedEvent;
import com.aulara.common.messaging.EventChannels;
import com.aulara.common.messaging.EventTopology;
import com.aulara.common.security.SecurityHeaders;
import com.aulara.notification.dispatch.EmailDispatchTask;
import com.aulara.notification.domain.OrganizationRef;
import com.aulara.notification.domain.SendStatus;
import com.aulara.notification.domain.enums.Channel;
import com.aulara.notification.domain.enums.SendState;
import com.aulara.notification.dto.request.TokenEmailRequest;
import com.aulara.notification.dto.request.UpdatePreferencesRequest;
import com.aulara.notification.dto.response.PreferencesResponse;
import com.aulara.notification.repository.NotificationRepository;
import com.aulara.notification.repository.OrganizationRefRepository;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mongodb.MongoDBContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * The real email pipeline on MongoDB + RabbitMQ (Testcontainers), with the provider stubbed at the
 * HTTP boundary (the established stub pattern) and {@code aulara.email.enabled=true}. Exercises the
 * Phase 24 completion criteria: an absence produces an org-named FR email with row status SENT; a
 * stubbed provider outage retries and parks to the DLQ without blocking the bell; a recipient with
 * no address is SKIPPED; the in-app floor cannot be disabled; the verification capability renders FR
 * and reaches the provider.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"eureka.client.enabled=false"})
@Testcontainers
class EmailDispatchIntegrationTest {

    @Container
    static MongoDBContainer mongo = new MongoDBContainer("mongo:7");

    @Container
    static RabbitMQContainer rabbit = new RabbitMQContainer("rabbitmq:3-management-alpine")
            .withStartupTimeout(java.time.Duration.ofMinutes(4));

    static HttpServer stub;
    static final List<String> providerBodies = Collections.synchronizedList(new ArrayList<>());
    static final AtomicInteger providerCalls = new AtomicInteger();
    static volatile int providerStatus = 200;

    static {
        try {
            stub = HttpServer.create(new InetSocketAddress(0), 0);
            stub.createContext("/api/users/ids", exchange -> {
                String q = exchange.getRequestURI().getQuery();
                respond(exchange, 200, q != null && q.contains("ORG_ADMIN") ? "[1]" : "[]");
            });
            // /api/users/{id} — user 900 has no email (SKIPPED path); everyone else has one.
            stub.createContext("/api/users/", exchange -> {
                String path = exchange.getRequestURI().getPath();
                String idStr = path.substring(path.lastIndexOf('/') + 1);
                if (idStr.equals("900")) {
                    respond(exchange, 200, "{\"id\":900,\"name\":\"No Email\",\"email\":null}");
                } else {
                    respond(exchange, 200, "{\"id\":" + idStr + ",\"name\":\"User " + idStr
                            + "\",\"email\":\"u" + idStr + "@example.test\"}");
                }
            });
            // The transactional-email provider: records the payload, returns the current status toggle.
            stub.createContext("/provider/emails", exchange -> {
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                providerBodies.add(body);
                providerCalls.incrementAndGet();
                int status = providerStatus;
                respond(exchange, status, status >= 400 ? "{\"error\":\"outage\"}" : "{\"id\":\"prov-1\"}");
            });
            stub.start();
        } catch (IOException e) {
            throw new IllegalStateException("could not start stub", e);
        }
    }

    private static void respond(HttpExchange exchange, int status, String json) throws IOException {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }

    @AfterAll
    static void stopStub() {
        stub.stop(0);
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.mongodb.uri", () -> mongo.getReplicaSetUrl("notification_db"));
        registry.add("spring.rabbitmq.host", rabbit::getHost);
        registry.add("spring.rabbitmq.port", rabbit::getAmqpPort);
        registry.add("spring.rabbitmq.username", rabbit::getAdminUsername);
        registry.add("spring.rabbitmq.password", rabbit::getAdminPassword);
        registry.add("spring.cloud.discovery.client.simple.instances.user-service[0].uri",
                () -> "http://localhost:" + stub.getAddress().getPort());
        // Real pipeline, provider = the stub.
        registry.add("aulara.email.enabled", () -> "true");
        registry.add("aulara.email.provider-base-url", () -> "http://localhost:" + stub.getAddress().getPort());
        registry.add("aulara.email.send-path", () -> "/provider/emails");
        registry.add("aulara.email.api-key", () -> "test-key");
        registry.add("aulara.email.from-address", () -> "no-reply@aulara.test");
        registry.add("aulara.email.from-name", () -> "Aulara");
        // Tight retry so the outage→DLQ path resolves in well under a second.
        registry.add("spring.rabbitmq.listener.simple.retry.max-attempts", () -> "3");
        registry.add("spring.rabbitmq.listener.simple.retry.initial-interval", () -> "50");
        registry.add("spring.rabbitmq.listener.simple.retry.multiplier", () -> "1.0");
        registry.add("spring.rabbitmq.listener.simple.retry.max-interval", () -> "50");
    }

    @Autowired
    private Environment environment;
    @Autowired
    private RabbitTemplate rabbitTemplate;
    @Autowired
    private NotificationRepository notifications;
    @Autowired
    private OrganizationRefRepository organizations;

    @BeforeEach
    void reset() {
        providerBodies.clear();
        providerCalls.set(0);
        providerStatus = 200;
        // Org #1 is the tenant for context-less events; seed its display name for the header.
        organizations.save(new OrganizationRef(1L, "descartes", "Descartes Academy"));
    }

    private RestClient rest() {
        return RestClient.builder()
                .baseUrl("http://localhost:" + environment.getProperty("local.server.port"))
                .requestFactory(new JdkClientHttpRequestFactory())
                .build();
    }

    private void publish(String routingKey, Object event) {
        rabbitTemplate.convertAndSend(EventChannels.EXCHANGE, routingKey, event);
    }

    private SendStatus awaitEmailStatus(Long recipientId, SendState expected) {
        return await().atMost(Duration.ofSeconds(15)).until(() -> {
            var rows = notifications.findByRecipientUserIdAndReadFalse(recipientId);
            if (rows.isEmpty()) {
                return null;
            }
            SendStatus email = rows.get(0).sendStatusFor(Channel.EMAIL);
            return (email != null && email.getState() == expected) ? email : null;
        }, s -> s != null);
    }

    // --------------------------------------------------------------------- the completion criterion

    @Test
    void anAbsenceProducesAnOrgNamedFrEmailWithStatusSent() {
        // Distinct recipient id per test: preferences persist in the shared Mongo, and the floor test
        // turns email off for user 111 — so this test owns 101, untouched by any other.
        publish(EventChannels.RK_ATTENDANCE_MARKED, new AttendanceMarkedEvent(701L, 20L, List.of(101L), "ABSENT"));

        awaitEmailStatus(101L, SendState.SENT);
        assertThat(providerBodies).anySatisfy(body -> assertThat(body)
                .contains("u101@example.test")        // resolved recipient address
                .contains("Alerte")                    // FR per-type subject prefix (ALERT)
                .contains("Absence recorded")          // the notification content
                .contains("Bonjour")                   // FR layout greeting
                .contains("Descartes Academy"));       // org-named header
    }

    @Test
    void aRecipientWithoutAnEmailIsSkippedNotSilent() {
        publish(EventChannels.RK_ATTENDANCE_MARKED, new AttendanceMarkedEvent(702L, 21L, List.of(900L), "ABSENT"));

        SendStatus email = awaitEmailStatus(900L, SendState.SKIPPED);
        assertThat(email.getLastError()).contains("no email");
        assertThat(providerBodies).isEmpty(); // never handed to the provider
    }

    @Test
    @Tag("failure-mode") // poison → retry → DLQ without blocking the bell (Phase 29 resilience pack)
    void aProviderOutageRetriesThenParksToDlqWithoutBlockingTheBell() {
        providerStatus = 500;
        publish(EventChannels.RK_ATTENDANCE_MARKED, new AttendanceMarkedEvent(703L, 22L, List.of(811L), "ABSENT"));

        // The bell is delivered immediately — the provider outage never blocks the consumer.
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(notifications.findByRecipientUserIdAndReadFalse(811L)).isNotEmpty());

        // The exhausted task parks in the shared DLQ for the undeliverable audit (this happens only
        // after every retry is spent).
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(rabbitTemplate.receiveAndConvert(EventTopology.DLQ, 200))
                        .isInstanceOf(EmailDispatchTask.class));

        // By then the provider was hit more than once (retried) and the row rests at FAILED.
        assertThat(providerCalls.get()).isGreaterThan(1);
        awaitEmailStatus(811L, SendState.FAILED);
    }

    // ----------------------------------------------------------------------------- floor + capability

    @Test
    void theInAppFloorCannotBeDisabledButOtherChannelsCan() {
        HttpStatusCode floorViolation = rest().put().uri("/api/notifications/preferences")
                .header(SecurityHeaders.USER_ID, "111").header(SecurityHeaders.USER_ROLE, "PARENT")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new UpdatePreferencesRequest(false, null, null, null))
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(floorViolation).isEqualTo(HttpStatus.BAD_REQUEST);

        // Turning email off (in-app stays the floor) is allowed.
        PreferencesResponse updated = rest().put().uri("/api/notifications/preferences")
                .header(SecurityHeaders.USER_ID, "111").header(SecurityHeaders.USER_ROLE, "PARENT")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new UpdatePreferencesRequest(null, null, false, null))
                .retrieve().body(PreferencesResponse.class);
        assertThat(updated.inAppEnabled()).isTrue();
        assertThat(updated.emailEnabled()).isFalse();
    }

    @Test
    void theVerificationCapabilityRendersFrAndReachesTheProvider() {
        HttpStatusCode status = rest().post().uri("/internal/email/verification")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new TokenEmailRequest("newuser@example.test", 1L,
                        "https://app.aulara.test/verify?token=abc123"))
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(status).isEqualTo(HttpStatus.ACCEPTED);

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(providerBodies).anySatisfy(body -> assertThat(body)
                        .contains("newuser@example.test")
                        .contains("token=abc123")               // the tokenized link is embedded
                        .contains("adresse")                     // FR verification copy
                        .contains("Descartes Academy")));        // org-named
    }

    @Test
    void theRegistryConsumerLearnsAnOrgNameForTheHeader() {
        publish(EventChannels.RK_ORGANIZATION_CREATED,
                new OrganizationCreatedEvent(5L, "acme", "Acme Tutoring", "Africa/Casablanca", "ACTIVE"));

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(organizations.findById(5L))
                        .get().extracting(OrganizationRef::getName).isEqualTo("Acme Tutoring"));
    }
}
