package com.aulara.organization;

import com.aulara.common.security.SecurityHeaders;
import com.aulara.organization.domain.enums.OrganizationStatus;
import com.aulara.organization.domain.enums.SignupReview;
import com.aulara.organization.dto.request.SignupRequest;
import com.aulara.organization.dto.request.VerifySignupRequest;
import com.aulara.organization.dto.response.PlatformConsoleDtos;
import com.aulara.organization.repository.OrganizationRepository;
import com.aulara.organization.repository.SaasSubscriptionRepository;
import com.aulara.organization.security.PlatformRole;
import com.aulara.organization.service.NeverActivatedPurgeJob;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.ParameterizedTypeReference;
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
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * The platform's review of self-service school signups (PA-09 .. PA-11) with {@code aulara.signup.require-approval}
 * on: a verified school waits, inert, for a decision; approving it brings it to life on a trial and mails the owner;
 * rejecting it removes the shell and tells the owner why; the never-activated purge leaves a school that waits for
 * review alone. user-service and notification-service are stubbed at the HTTP boundary via simple discovery.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"eureka.client.enabled=false", "spring.jpa.hibernate.ddl-auto=validate",
                "aulara.outbox.poll-interval-ms=400", "aulara.signup.require-approval=true"})
@Testcontainers
class PlatformSignupReviewIntegrationTest {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    @Container
    static RabbitMQContainer rabbit = new RabbitMQContainer("rabbitmq:3-management-alpine")
            .withStartupTimeout(java.time.Duration.ofMinutes(4));

    static HttpServer stub;
    static final AtomicReference<String> lastVerificationLink = new AtomicReference<>();
    static final AtomicReference<Long> activatedOwnerId = new AtomicReference<>();
    static final AtomicReference<String> lastDecisionEmail = new AtomicReference<>();
    static volatile boolean purgeCalled;

    static {
        try {
            stub = HttpServer.create(new InetSocketAddress(0), 0);
            stub.createContext("/internal/users/provision-owner", exchange -> {
                drain(exchange);
                respond(exchange, 200, "{\"userId\":777}");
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
            stub.createContext("/internal/email/signup-decision", exchange -> {
                lastDecisionEmail.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                respond(exchange, 202, "");
            });
            stub.createContext("/internal/users/", exchange -> {
                String[] parts = exchange.getRequestURI().getPath().split("/");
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

    @Autowired
    private Environment environment;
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
        lastDecisionEmail.set(null);
        purgeCalled = false;
    }

    private RestClient rest() {
        return RestClient.builder()
                .baseUrl("http://localhost:" + environment.getProperty("local.server.port"))
                .requestFactory(new JdkClientHttpRequestFactory())
                .build();
    }

    private RestClient.RequestBodySpec platformPost(String uri) {
        return rest().post().uri(uri)
                .header(SecurityHeaders.USER_ROLE, PlatformRole.PLATFORM_ADMIN)
                .header(SecurityHeaders.USER_ID, "ops-1")
                .contentType(MediaType.APPLICATION_JSON);
    }

    private List<PlatformConsoleDtos.SignupRow> queue(String state) {
        return rest().get().uri("/api/platform/signups" + (state == null ? "" : "?state=" + state))
                .header(SecurityHeaders.USER_ROLE, PlatformRole.PLATFORM_ADMIN)
                .header(SecurityHeaders.USER_ID, "ops-1")
                .retrieve().body(new ParameterizedTypeReference<List<PlatformConsoleDtos.SignupRow>>() { });
    }

    private void signup(String slug, String email) {
        HttpStatusCode status = rest().post().uri("/api/signup").contentType(MediaType.APPLICATION_JSON)
                .body(new SignupRequest("School " + slug, slug, "Africa/Algiers", "Owner " + slug, email, "s3cret-pass"))
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(status).isEqualTo(HttpStatus.ACCEPTED);
    }

    private String verifyWithEmailedToken() {
        String link = await().atMost(Duration.ofSeconds(5)).until(lastVerificationLink::get, l -> l != null);
        String token = link.substring(link.indexOf("token=") + 6);
        return rest().post().uri("/api/signup/verify").contentType(MediaType.APPLICATION_JSON)
                .body(new VerifySignupRequest(token)).retrieve().body(String.class);
    }

    /** A signup that has confirmed its email and now waits for a decision; returns the school's id. */
    private Long waitingForReview(String slug) {
        lastVerificationLink.set(null);
        signup(slug, "owner@" + slug + ".test");
        assertThat(verifyWithEmailedToken()).contains("pending_review");
        return organizations.findBySlug(slug).orElseThrow().getId();
    }

    // ------------------------------------------------------------------------------------------ tests

    @Test
    void aSignupShellCannotBeActivatedAroundTheQueueThroughTheStatusEndpoint() {
        Long id = waitingForReview("review-bypass");

        HttpStatusCode activate = rest().patch().uri("/api/platform/organizations/" + id + "/status")
                .header(SecurityHeaders.USER_ROLE, PlatformRole.PLATFORM_ADMIN)
                .header(SecurityHeaders.USER_ID, "ops-1")
                .contentType(MediaType.APPLICATION_JSON).body("{\"status\":\"ACTIVE\"}")
                .exchange((rq, rs) -> rs.getStatusCode());

        assertThat(activate).isEqualTo(HttpStatus.CONFLICT);
        var org = organizations.findById(id).orElseThrow();
        assertThat(org.getStatus()).isEqualTo(OrganizationStatus.PENDING_VERIFICATION); // still inert
        assertThat(org.getSignupReview()).isEqualTo(SignupReview.PENDING);              // still waiting for a decision
        assertThat(subscriptions.findByOrganizationId(id)).isEmpty();
    }

    @Test
    void verifyingParksTheSchoolForReviewInsteadOfActivatingIt() {
        Long id = waitingForReview("review-parked");

        var org = organizations.findById(id).orElseThrow();
        assertThat(org.getStatus()).isEqualTo(OrganizationStatus.PENDING_VERIFICATION); // still inert
        assertThat(org.getSignupReview()).isEqualTo(SignupReview.PENDING);
        assertThat(org.getSignupEmailVerifiedAt()).isNotNull();
        assertThat(subscriptions.findByOrganizationId(id)).isEmpty();
        assertThat(activatedOwnerId.get()).isNull(); // the owner still cannot sign in

        assertThat(queue(null)).anySatisfy(row -> {
            assertThat(row.slug()).isEqualTo("review-parked");
            assertThat(row.state()).isEqualTo("AWAITING_REVIEW");
            assertThat(row.ownerEmail()).isEqualTo("owner@review-parked.test");
            assertThat(row.emailVerifiedAt()).isNotNull();
        });
    }

    @Test
    void approvingActivatesTheSchoolOnATrialAndTellsTheOwner() {
        Long id = waitingForReview("review-approved");

        platformPost("/api/platform/signups/" + id + "/approve").body("{\"note\":\"Looks legitimate\"}")
                .retrieve().toBodilessEntity();

        var org = organizations.findById(id).orElseThrow();
        assertThat(org.getStatus()).isEqualTo(OrganizationStatus.TRIAL);
        assertThat(org.getSignupReview()).isEqualTo(SignupReview.APPROVED);
        assertThat(org.getSignupReviewNote()).isEqualTo("Looks legitimate");
        assertThat(org.getSignupReviewedAt()).isNotNull();
        assertThat(subscriptions.findByOrganizationId(id)).isPresent(); // trial started
        assertThat(activatedOwnerId.get()).isEqualTo(777L);             // owner enabled
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(lastDecisionEmail.get())
                .contains("\"approved\":true").contains("School review-approved").contains("review-approved"));
        assertThat(queue(null)).noneSatisfy(row -> assertThat(row.slug()).isEqualTo("review-approved"));

        // A decision is final: approving again is a conflict, not a second activation.
        HttpStatusCode again = platformPost("/api/platform/signups/" + id + "/approve").body("{}")
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(again).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void rejectingNeedsAReasonThenRemovesTheShellAndTellsTheOwnerWhy() {
        Long id = waitingForReview("review-rejected");

        HttpStatusCode noReason = platformPost("/api/platform/signups/" + id + "/reject").body("{}")
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(noReason).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(organizations.findById(id)).isPresent();

        HttpStatusCode rejected = platformPost("/api/platform/signups/" + id + "/reject")
                .body("{\"reason\":\"Not a real school\"}").exchange((rq, rs) -> rs.getStatusCode());
        assertThat(rejected).isEqualTo(HttpStatus.NO_CONTENT);

        assertThat(organizations.findById(id)).isEmpty();      // the shell is gone
        assertThat(purgeCalled).isTrue();                       // and its inactive owner with it
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(lastDecisionEmail.get())
                .contains("\"approved\":false").contains("Not a real school"));
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            var audit = rest().get().uri("/api/platform/audit?action=signups")
                    .header(SecurityHeaders.USER_ROLE, PlatformRole.PLATFORM_ADMIN).header(SecurityHeaders.USER_ID, "ops-1")
                    .retrieve().body(String.class);
            assertThat(audit).contains("signup rejected: Not a real school").contains("review-rejected")
                    .contains("ops-1");
        });
    }

    @Test
    void theNeverActivatedPurgeLeavesASchoolThatWaitsForReviewAlone() {
        Long waiting = waitingForReview("review-kept");
        lastVerificationLink.set(null);
        signup("review-unverified", "owner@review-unverified.test");
        Long unverified = organizations.findBySlug("review-unverified").orElseThrow().getId();

        purgeJob.run(LocalDateTime.now().plusDays(365)); // everything is "older than the horizon"

        assertThat(organizations.findById(waiting)).isPresent();       // waiting for a decision: not "never activated"
        assertThat(organizations.findById(unverified)).isEmpty();      // an abandoned shell is still removed
        assertThat(queue("ALL")).extracting(PlatformConsoleDtos.SignupRow::slug).contains("review-kept");
    }

    @Test
    void thePlatformCanVouchForAnOwnersEmailWhenTheLinkNeverArrives() {
        signup("review-vouched", "owner@review-vouched.test");
        Long id = organizations.findBySlug("review-vouched").orElseThrow().getId();
        assertThat(queue("UNVERIFIED")).extracting(PlatformConsoleDtos.SignupRow::slug).contains("review-vouched");

        platformPost("/api/platform/signups/" + id + "/verify").retrieve().toBodilessEntity();

        assertThat(organizations.findById(id).orElseThrow().getSignupReview()).isEqualTo(SignupReview.PENDING);
        assertThat(queue(null)).extracting(PlatformConsoleDtos.SignupRow::slug).contains("review-vouched");
        assertThat(queue("UNVERIFIED")).extracting(PlatformConsoleDtos.SignupRow::slug).doesNotContain("review-vouched");
    }

    @Test
    void anUnknownQueueStateIsABadRequestAndTenantCallersAreRefused() {
        HttpStatusCode bad = rest().get().uri("/api/platform/signups?state=NONSENSE")
                .header(SecurityHeaders.USER_ROLE, PlatformRole.PLATFORM_ADMIN).header(SecurityHeaders.USER_ID, "ops-1")
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(bad).isEqualTo(HttpStatus.BAD_REQUEST);
        HttpStatusCode tenant = rest().post().uri("/api/platform/signups/1/approve")
                .header(SecurityHeaders.USER_ROLE, "OWNER").header(SecurityHeaders.USER_ID, "5")
                .contentType(MediaType.APPLICATION_JSON).body("{}").exchange((rq, rs) -> rs.getStatusCode());
        assertThat(tenant).isEqualTo(HttpStatus.FORBIDDEN);
    }
}
