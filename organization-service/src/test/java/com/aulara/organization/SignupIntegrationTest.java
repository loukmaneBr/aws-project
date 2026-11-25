package com.aulara.organization;

import com.aulara.common.event.OrganizationCreatedEvent;
import com.aulara.organization.domain.enums.OrganizationStatus;
import com.aulara.organization.dto.request.ResendVerificationRequest;
import com.aulara.organization.dto.request.SignupRequest;
import com.aulara.organization.dto.request.VerifySignupRequest;
import com.aulara.organization.repository.OrganizationRepository;
import com.aulara.organization.repository.SaasSubscriptionRepository;
import com.aulara.organization.service.NeverActivatedPurgeJob;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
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
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * The signup funnel on real PostgreSQL + RabbitMQ (Testcontainers), with user-service and
 * notification-service stubbed at the HTTP boundary via simple discovery. Proves the completion
 * criterion's org side: signup creates an inert PENDING shell (no trial, no event), and verify brings
 * it alive (TRIAL + trial subscription + the deferred OrganizationCreated + owner activation). Also
 * covers slug/disposable/expiry rejections, enumeration-safe resend, and the never-activated purge.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"eureka.client.enabled=false", "spring.jpa.hibernate.ddl-auto=validate",
                "aulara.outbox.poll-interval-ms=400"})
@Testcontainers
class SignupIntegrationTest {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    @Container
    static RabbitMQContainer rabbit = new RabbitMQContainer("rabbitmq:3-management-alpine")
            .withStartupTimeout(java.time.Duration.ofMinutes(4));

    static HttpServer stub;
    static final AtomicReference<String> lastVerificationLink = new AtomicReference<>();
    static final AtomicReference<Long> activatedOwnerId = new AtomicReference<>();
    static volatile boolean purgeCalled;
    static volatile boolean failProvision; // H5: simulate a failed/lost provision response

    static {
        try {
            stub = HttpServer.create(new InetSocketAddress(0), 0);
            stub.createContext("/internal/users/provision-owner", exchange -> {
                drain(exchange);
                if (failProvision) {
                    respond(exchange, 502, ""); // provision fails (or its ack was lost) -> org-service compensates
                } else {
                    respond(exchange, 200, "{\"userId\":777}");
                }
            });
            stub.createContext("/internal/users/pending", exchange -> {
                drain(exchange);
                purgeCalled = true;
                respond(exchange, 204, "");
            });
            stub.createContext("/internal/email/verification", exchange -> {
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                int at = body.indexOf("\"link\":\"");
                if (at >= 0) {
                    int start = at + 8;
                    lastVerificationLink.set(body.substring(start, body.indexOf('"', start)));
                }
                respond(exchange, 202, "");
            });
            // Catches /internal/users/{id}/activate (the provision-owner + pending contexts are more specific).
            stub.createContext("/internal/users/", exchange -> {
                String path = exchange.getRequestURI().getPath();
                String[] parts = path.split("/");
                if (parts.length >= 4) {
                    activatedOwnerId.set(Long.parseLong(parts[3]));
                }
                drain(exchange);
                respond(exchange, 204, "");
            });
            stub.start();
        } catch (IOException e) {
            throw new IllegalStateException("could not start stub", e);
        }
    }

    private static void drain(HttpExchange exchange) throws IOException {
        exchange.getRequestBody().readAllBytes();
    }

    private static void respond(HttpExchange exchange, int status, String json) throws IOException {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        if (body.length == 0) {
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
            return;
        }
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
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.rabbitmq.host", rabbit::getHost);
        registry.add("spring.rabbitmq.port", rabbit::getAmqpPort);
        registry.add("spring.rabbitmq.username", rabbit::getAdminUsername);
        registry.add("spring.rabbitmq.password", rabbit::getAdminPassword);
        String stubUri = "http://localhost:" + stub.getAddress().getPort();
        registry.add("spring.cloud.discovery.client.simple.instances.user-service[0].uri", () -> stubUri);
        registry.add("spring.cloud.discovery.client.simple.instances.notification-service[0].uri", () -> stubUri);
    }

    /** Captures organization.created so we can assert it fires at activation, not at signup. */
    @TestConfiguration
    static class TapConfig {
        static final String QUEUE = "test.signup.tap.queue";

        @Bean
        Queue signupTapQueue() {
            return new Queue(QUEUE, false);
        }

        @Bean
        Binding signupTapBinding(Queue signupTapQueue, TopicExchange tutoringEventsExchange) {
            return BindingBuilder.bind(signupTapQueue).to(tutoringEventsExchange).with("organization.created");
        }
    }

    @Autowired
    private Environment environment;
    @Autowired
    private RabbitTemplate rabbitTemplate;
    @Autowired
    private OrganizationRepository organizations;
    @Autowired
    private SaasSubscriptionRepository subscriptions;
    @Autowired
    private NeverActivatedPurgeJob purgeJob;

    @BeforeEach
    void reset() {
        lastVerificationLink.set(null);
        activatedOwnerId.set(null);
        purgeCalled = false;
        failProvision = false;
        while (rabbitTemplate.receiveAndConvert(TapConfig.QUEUE, 200) != null) {
            // drain the tap between tests
        }
    }

    private RestClient rest() {
        return RestClient.builder()
                .baseUrl("http://localhost:" + environment.getProperty("local.server.port"))
                .requestFactory(new JdkClientHttpRequestFactory())
                .build();
    }

    private HttpStatusCode signup(SignupRequest request) {
        return rest().post().uri("/api/signup").contentType(MediaType.APPLICATION_JSON).body(request)
                .exchange((rq, rs) -> rs.getStatusCode());
    }

    private String tokenFromEmail() {
        String link = await().atMost(Duration.ofSeconds(5)).until(lastVerificationLink::get, l -> l != null);
        return link.substring(link.indexOf("token=") + 6);
    }

    // ------------------------------------------------------------- the funnel

    @Test
    void signupCreatesAnInertShellAndVerifyBringsItAlive() {
        assertThat(signup(new SignupRequest("Cardinal Tutors", "cardinal", "Africa/Casablanca",
                "Amina Owner", "owner@cardinal.test", "s3cret-pass"))).isEqualTo(HttpStatus.ACCEPTED);

        // Inert: PENDING_VERIFICATION, no trial subscription, no OrganizationCreated event.
        var pending = organizations.findBySlug("cardinal").orElseThrow();
        assertThat(pending.getStatus()).isEqualTo(OrganizationStatus.PENDING_VERIFICATION);
        assertThat(subscriptions.findByOrganizationId(pending.getId())).isEmpty();

        // Verify with the emailed token → alive.
        String token = tokenFromEmail();
        HttpStatusCode verified = rest().post().uri("/api/signup/verify").contentType(MediaType.APPLICATION_JSON)
                .body(new VerifySignupRequest(token)).exchange((rq, rs) -> rs.getStatusCode());
        assertThat(verified).isEqualTo(HttpStatus.OK);

        var live = organizations.findBySlug("cardinal").orElseThrow();
        assertThat(live.getStatus()).isEqualTo(OrganizationStatus.TRIAL);
        assertThat(subscriptions.findByOrganizationId(live.getId())).isPresent();     // trial started
        assertThat(activatedOwnerId.get()).isEqualTo(777L);                            // owner enabled

        // OrganizationCreated fires now (at activation), carrying a populated envelope.
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            Object event = rabbitTemplate.receiveAndConvert(TapConfig.QUEUE, 500);
            assertThat(event).isInstanceOf(OrganizationCreatedEvent.class);
            assertThat(((OrganizationCreatedEvent) event).slug()).isEqualTo("cardinal");
        });
    }

    @Test
    void failedProvisionCompensatesAndReclaimsTheOwnerToAvoidAnOrphan() {
        // H5: provision fails (or its ack is lost). Compensation must remove the shell AND purge any
        // owner the provision may have created in user-service, so no orphaned owner is left behind.
        failProvision = true;
        HttpStatusCode status = signup(new SignupRequest("Orphan Co", "orphan-co", "Africa/Casablanca",
                "Orph Owner", "owner@orphan.test", "s3cret-pass"));

        assertThat(status).isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThat(organizations.findBySlug("orphan-co")).as("shell removed").isEmpty();
        assertThat(purgeCalled).as("compensation reclaimed the (possibly-provisioned) owner").isTrue();
    }

    @Test
    void aTakenSlugIsAnExplicitError() {
        // org #1 ("aulara") is seeded.
        HttpStatusCode status = signup(new SignupRequest("Dup", "aulara", "Africa/Casablanca",
                "Dup Owner", "dup@example.test", "s3cret-pass"));
        assertThat(status).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void aDisposableEmailIsRejected() {
        HttpStatusCode status = signup(new SignupRequest("Throwaway", "throwaway-org", "Africa/Casablanca",
                "Temp Owner", "temp@mailinator.com", "s3cret-pass"));
        assertThat(status).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void anInvalidVerificationTokenIsRejected() {
        HttpStatusCode status = rest().post().uri("/api/signup/verify").contentType(MediaType.APPLICATION_JSON)
                .body(new VerifySignupRequest("not-a-real-token")).exchange((rq, rs) -> rs.getStatusCode());
        assertThat(status).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void resendIsEnumerationSafeAndReissuesForAPendingOrg() {
        // Unknown slug still reports pending (no oracle).
        HttpStatusCode unknown = resend("no-such-org");
        assertThat(unknown).isEqualTo(HttpStatus.ACCEPTED);

        signup(new SignupRequest("Beacon", "beacon", "Africa/Casablanca",
                "Bea Owner", "owner@beacon.test", "s3cret-pass"));
        tokenFromEmail();               // consume the signup email
        lastVerificationLink.set(null);

        HttpStatusCode pending = resend("beacon");
        assertThat(pending).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(tokenFromEmail()).isNotBlank(); // a fresh token was emailed
    }

    private HttpStatusCode resend(String slug) {
        return rest().post().uri("/api/signup/resend").contentType(MediaType.APPLICATION_JSON)
                .body(new ResendVerificationRequest(slug)).exchange((rq, rs) -> rs.getStatusCode());
    }

    @Test
    void theNeverActivatedPurgeRemovesShells() {
        signup(new SignupRequest("Ghost", "ghost", "Africa/Casablanca",
                "Ghost Owner", "owner@ghost.test", "s3cret-pass"));
        tokenFromEmail();
        assertThat(organizations.findBySlug("ghost")).isPresent();

        // Sweep with a clock far enough ahead that the shell is past the horizon.
        int purged = purgeJob.run(LocalDateTime.now().plusDays(365));
        assertThat(purged).isGreaterThanOrEqualTo(1);
        assertThat(organizations.findBySlug("ghost")).isEmpty();
        assertThat(purgeCalled).isTrue(); // user-side owner purge was invoked
    }
}
