package com.aulara.user;

import com.aulara.common.event.OrganizationCreatedEvent;
import com.aulara.common.messaging.EventChannels;
import com.aulara.user.dto.request.ForgotPasswordRequest;
import com.aulara.user.dto.request.LoginRequest;
import com.aulara.user.dto.request.ProvisionOwnerRequest;
import com.aulara.user.dto.request.RefreshRequest;
import com.aulara.user.dto.request.ResetPasswordRequest;
import com.aulara.user.dto.response.AuthResponse;
import com.aulara.user.repository.OrganizationRefRepository;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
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
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Phase 25 owner provisioning + password recovery, with slug-mandatory login (the production default,
 * not pinned to the rollout fallback). notification-service is stubbed at the HTTP boundary via simple
 * discovery so the reset token can be captured from the emailed link. The signup owner is created
 * INACTIVE, activated at verify, and only then can log in — and a reset revokes every session.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"eureka.client.enabled=false", "spring.jpa.hibernate.ddl-auto=validate",
                "aulara.bootstrap.admin.email=boss@aulara.test",
                "aulara.bootstrap.admin.password=boss-secret-1",
                "aulara.bootstrap.admin.name=Boss"})
@Testcontainers
class SignupProvisioningIntegrationTest {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    @Container
    static GenericContainer<?> redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);
    @Container
    static RabbitMQContainer rabbit = new RabbitMQContainer("rabbitmq:3-management-alpine")
            .withStartupTimeout(java.time.Duration.ofMinutes(4));

    static HttpServer stub;
    static final AtomicReference<String> lastResetLink = new AtomicReference<>();

    static {
        try {
            stub = HttpServer.create(new InetSocketAddress(0), 0);
            stub.createContext("/internal/email/password-reset", exchange -> {
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                int at = body.indexOf("\"link\":\"");
                if (at >= 0) {
                    int start = at + 8;
                    lastResetLink.set(body.substring(start, body.indexOf('"', start)));
                }
                exchange.sendResponseHeaders(202, -1);
                exchange.close();
            });
            stub.start();
        } catch (IOException e) {
            throw new IllegalStateException("could not start stub", e);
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
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
        registry.add("spring.rabbitmq.host", rabbit::getHost);
        registry.add("spring.rabbitmq.port", rabbit::getAmqpPort);
        registry.add("spring.rabbitmq.username", rabbit::getAdminUsername);
        registry.add("spring.rabbitmq.password", rabbit::getAdminPassword);
        registry.add("spring.cloud.discovery.client.simple.instances.notification-service[0].uri",
                () -> "http://localhost:" + stub.getAddress().getPort());
    }

    @Autowired
    private Environment environment;
    @Autowired
    private RabbitTemplate rabbitTemplate;
    @Autowired
    private OrganizationRefRepository organizationRefs;

    private RestClient rest() {
        return RestClient.builder()
                .baseUrl("http://localhost:" + environment.getProperty("local.server.port"))
                .requestFactory(new JdkClientHttpRequestFactory())
                .build();
    }

    private void seedOrg(long id, String slug) {
        rabbitTemplate.convertAndSend(EventChannels.EXCHANGE, EventChannels.RK_ORGANIZATION_CREATED,
                new OrganizationCreatedEvent(id, slug, slug, "UTC", "ACTIVE"));
        await().atMost(Duration.ofSeconds(10)).until(() -> organizationRefs.findById(id).isPresent());
    }

    private long provisionOwner(long orgId, String name, String email, String password) {
        Map<?, ?> body = rest().post().uri("/internal/users/provision-owner")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new ProvisionOwnerRequest(orgId, name, email, password))
                .retrieve().body(Map.class);
        return ((Number) body.get("userId")).longValue();
    }

    private void activateOwner(long orgId, long userId) {
        rest().post().uri(b -> b.path("/internal/users/{id}/activate").queryParam("organizationId", orgId).build(userId))
                .retrieve().toBodilessEntity();
    }

    private HttpStatusCode loginStatus(String email, String password, String slug) {
        return rest().post().uri("/api/users/login").contentType(MediaType.APPLICATION_JSON)
                .body(new LoginRequest(email, password, slug)).exchange((rq, rs) -> rs.getStatusCode());
    }

    private String resetTokenFromEmail() {
        String link = await().atMost(Duration.ofSeconds(5)).until(lastResetLink::get, l -> l != null);
        return link.substring(link.indexOf("token=") + 6);
    }

    // ---------------------------------------------------------------- provisioning

    @Test
    void aProvisionedOwnerCannotLogInUntilActivated() {
        seedOrg(500L, "acme-academy");
        long ownerId = provisionOwner(500L, "Amina Owner", "owner@acme-academy.test", "init-pass-1");

        // INACTIVE until verified → generic 401.
        assertThat(loginStatus("owner@acme-academy.test", "init-pass-1", "acme-academy"))
                .isEqualTo(HttpStatus.UNAUTHORIZED);

        activateOwner(500L, ownerId);
        assertThat(loginStatus("owner@acme-academy.test", "init-pass-1", "acme-academy"))
                .isEqualTo(HttpStatus.OK);
    }

    @Test
    void aRetriedProvisioningRepairsAPendingOwnerInsteadOfStrandingIt() {
        seedOrg(502L, "retry-academy");
        long first = provisionOwner(502L, "Rita Owner", "owner@retry-academy.test", "init-pass-1");

        // The caller timed out before it learned the outcome and asks again: the same pending owner comes back, ready to
        // be activated — not a 409 that leaves an owner nobody can activate.
        long again = provisionOwner(502L, "Rita Owner", "owner@retry-academy.test", "init-pass-1");
        assertThat(again).isEqualTo(first);
        activateOwner(502L, again);
        assertThat(loginStatus("owner@retry-academy.test", "init-pass-1", "retry-academy")).isEqualTo(HttpStatus.OK);

        // Anything that is not that same request is still refused: a different password, or an owner who is already active.
        assertThat(provisionStatus(502L, "owner@retry-academy.test", "another-pass-2")).isEqualTo(HttpStatus.CONFLICT);
        assertThat(provisionStatus(502L, "owner@retry-academy.test", "init-pass-1")).isEqualTo(HttpStatus.CONFLICT);
        seedOrg(503L, "pending-academy");
        provisionOwner(503L, "Pia Owner", "owner@pending-academy.test", "init-pass-1");
        assertThat(provisionStatus(503L, "owner@pending-academy.test", "not-the-same")).isEqualTo(HttpStatus.CONFLICT);
    }

    private HttpStatusCode provisionStatus(long orgId, String email, String password) {
        return rest().post().uri("/internal/users/provision-owner").contentType(MediaType.APPLICATION_JSON)
                .body(new ProvisionOwnerRequest(orgId, "Someone", email, password))
                .exchange((rq, rs) -> rs.getStatusCode());
    }

    @Test
    void loginWithoutASlugIsRejectedNowThatSlugsAreMandatory() {
        // Default (production) is slug-mandatory: no slug → 400, not a fallback to org #1.
        assertThat(loginStatus("boss@aulara.test", "boss-secret-1", null)).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    // ---------------------------------------------------------------- password recovery

    @Test
    void resetPasswordSetsANewPasswordAndRevokesEverySession() {
        seedOrg(501L, "beacon-academy");
        long ownerId = provisionOwner(501L, "Bea Owner", "owner@beacon-academy.test", "init-pass-1");
        activateOwner(501L, ownerId);

        AuthResponse session = rest().post().uri("/api/users/login").contentType(MediaType.APPLICATION_JSON)
                .body(new LoginRequest("owner@beacon-academy.test", "init-pass-1", "beacon-academy"))
                .retrieve().body(AuthResponse.class);

        // Forgot → capture the emailed reset token → reset.
        HttpStatusCode forgot = forgotPassword("beacon-academy", "owner@beacon-academy.test");
        assertThat(forgot).isEqualTo(HttpStatus.ACCEPTED);
        String token = resetTokenFromEmail();

        HttpStatusCode reset = rest().post().uri("/api/users/reset-password").contentType(MediaType.APPLICATION_JSON)
                .body(new ResetPasswordRequest(token, "new-pass-2")).exchange((rq, rs) -> rs.getStatusCode());
        assertThat(reset).isEqualTo(HttpStatus.NO_CONTENT);

        // The pre-reset session is dead (refresh family revoked); the old password no longer works.
        HttpStatusCode staleRefresh = rest().post().uri("/api/users/refresh").contentType(MediaType.APPLICATION_JSON)
                .body(new RefreshRequest(session.refreshToken())).exchange((rq, rs) -> rs.getStatusCode());
        assertThat(staleRefresh).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(loginStatus("owner@beacon-academy.test", "init-pass-1", "beacon-academy"))
                .isEqualTo(HttpStatus.UNAUTHORIZED);
        // The new password works.
        assertThat(loginStatus("owner@beacon-academy.test", "new-pass-2", "beacon-academy"))
                .isEqualTo(HttpStatus.OK);
    }

    @Test
    void forgotPasswordIsEnumerationSafeForUnknownAccounts() {
        // Unknown slug and unknown email both return the same neutral 202 — no oracle.
        HttpStatusCode unknown = forgotPassword("no-such-slug", "nobody@nowhere.test");
        assertThat(unknown).isEqualTo(HttpStatus.ACCEPTED);
    }

    private HttpStatusCode forgotPassword(String slug, String email) {
        return rest().post().uri("/api/users/forgot-password").contentType(MediaType.APPLICATION_JSON)
                .body(new ForgotPasswordRequest(slug, email)).exchange((rq, rs) -> rs.getStatusCode());
    }
}
