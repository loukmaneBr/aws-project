package com.aulara.organization;

import com.aulara.common.security.SecurityHeaders;
import com.aulara.organization.dto.request.CreateOrganizationRequest;
import com.aulara.organization.dto.response.OrganizationResponse;
import com.aulara.organization.security.PlatformRole;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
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
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Offboarding end-to-end on real PostgreSQL + RabbitMQ (Testcontainers), with the six domain services'
 * {@code /internal/purge} stubbed at the HTTP boundary via simple discovery. Proves the completion
 * criterion's back half: a seeded org is archived (dual-control) then purged to verified zero residue,
 * every service walked, with attestation — and the dual-control cannot be short-circuited.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"eureka.client.enabled=false", "spring.jpa.hibernate.ddl-auto=validate",
                "aulara.platform.admin.email=ops@aulara.test",
                "aulara.platform.admin.password=platform-secret-1",
                "aulara.outbox.poll-interval-ms=400"})
@Testcontainers
class OffboardingIntegrationTest {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    @Container
    static RabbitMQContainer rabbit = new RabbitMQContainer("rabbitmq:3-management-alpine")
            .withStartupTimeout(java.time.Duration.ofMinutes(4));

    static HttpServer stub;
    static final AtomicInteger remotePurgeCalls = new AtomicInteger();

    static {
        try {
            stub = HttpServer.create(new InetSocketAddress(0), 0);
            stub.createContext("/internal/purge", exchange -> {
                exchange.getRequestBody().readAllBytes();
                remotePurgeCalls.incrementAndGet();
                byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(body);
                }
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
        registry.add("spring.rabbitmq.host", rabbit::getHost);
        registry.add("spring.rabbitmq.port", rabbit::getAmqpPort);
        registry.add("spring.rabbitmq.username", rabbit::getAdminUsername);
        registry.add("spring.rabbitmq.password", rabbit::getAdminPassword);
        String stubUri = "http://localhost:" + stub.getAddress().getPort();
        for (String service : List.of("user-service", "course-service", "session-service",
                "payment-service", "subscription-service", "notification-service")) {
            registry.add("spring.cloud.discovery.client.simple.instances." + service + "[0].uri", () -> stubUri);
        }
    }

    @Autowired
    private Environment environment;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private RestClient rest() {
        return RestClient.builder()
                .baseUrl("http://localhost:" + environment.getProperty("local.server.port"))
                .requestFactory(new JdkClientHttpRequestFactory())
                .build();
    }

    private RestClient.RequestBodySpec asPlatform(String method, String uri) {
        RestClient.RequestBodySpec spec = "PATCH".equals(method)
                ? rest().patch().uri(uri) : rest().post().uri(uri);
        return spec.header(SecurityHeaders.USER_ROLE, PlatformRole.PLATFORM_ADMIN)
                .header(SecurityHeaders.USER_ID, "1").contentType(MediaType.APPLICATION_JSON);
    }

    private OrganizationResponse createOrg(String slug) {
        return asPlatform("POST", "/api/platform/organizations")
                .body(new CreateOrganizationRequest(slug, slug + " Center", "UTC", null))
                .retrieve().body(OrganizationResponse.class);
    }

    private long orgRowCount(long org) {
        List<String> tables = jdbcTemplate.queryForList(
                "SELECT table_name FROM information_schema.columns "
                        + "WHERE column_name = 'organization_id' AND table_schema = 'public'", String.class);
        long total = jdbcTemplate.queryForObject("SELECT count(*) FROM organizations WHERE id = ?", Long.class, org);
        for (String table : tables) {
            Long n = jdbcTemplate.queryForObject("SELECT count(*) FROM " + table + " WHERE organization_id = ?",
                    Long.class, org);
            total += n != null ? n : 0;
        }
        return total;
    }

    // ---------------------------------------------------------------- the pipeline

    @Test
    void offboardArchiveAndPurgeLeavesZeroResidueEverywhere() {
        remotePurgeCalls.set(0);
        OrganizationResponse org = createOrg("leaving-org");
        long id = org.id();
        assertThat(orgRowCount(id)).as("provisioned rows exist").isGreaterThan(0);

        // OWNER requests offboarding (tenant surface).
        HttpStatusCode requested = rest().post().uri("/api/organization/offboard")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "OWNER")
                .header(SecurityHeaders.ORG_ID, String.valueOf(id))
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(requested).isEqualTo(HttpStatus.ACCEPTED);

        // Platform confirms → ARCHIVED (instant lockout, data intact).
        asPlatform("POST", "/api/platform/organizations/" + id + "/offboard/confirm").retrieve().toBodilessEntity();
        OrganizationResponse archived = rest().get().uri("/api/platform/organizations/" + id)
                .header(SecurityHeaders.USER_ROLE, PlatformRole.PLATFORM_ADMIN).header(SecurityHeaders.USER_ID, "1")
                .retrieve().body(OrganizationResponse.class);
        assertThat(archived.status()).isEqualTo("ARCHIVED");
        assertThat(orgRowCount(id)).as("data intact while archived").isGreaterThan(0);

        // Platform purges → every service walked, then the org itself.
        asPlatform("POST", "/api/platform/organizations/" + id + "/purge").retrieve().toBodilessEntity();
        assertThat(remotePurgeCalls.get()).as("all six domain services purged").isEqualTo(6);
        assertThat(orgRowCount(id)).as("verified zero residue").isZero();

        // The operator's audit trail is kept on purpose (it describes the operator, not the school) and it still says
        // WHICH school was purged — the slug was captured before the purge deleted the row it lives in.
        assertThat(jdbcTemplate.queryForList(
                "SELECT organization_slug FROM platform_audit_log WHERE target_organization_id = ? AND action LIKE '%/purge'",
                String.class, id)).containsExactly("leaving-org");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM platform_audit_log WHERE target_organization_id = ?", Long.class, id))
                .as("create, confirm and purge are all still on record").isGreaterThanOrEqualTo(3L);

        HttpStatusCode gone = rest().get().uri("/api/platform/organizations/" + id)
                .header(SecurityHeaders.USER_ROLE, PlatformRole.PLATFORM_ADMIN).header(SecurityHeaders.USER_ID, "1")
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(gone).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void confirmWithoutAnOwnerRequestIsRefused() {
        OrganizationResponse org = createOrg("no-request-org");
        HttpStatusCode status = asPlatform("POST", "/api/platform/organizations/" + org.id() + "/offboard/confirm")
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(status).isEqualTo(HttpStatus.CONFLICT); // dual-control: platform cannot archive unilaterally
    }

    @Test
    void purgingaLiveOrgIsRefused() {
        OrganizationResponse org = createOrg("still-live-org");
        HttpStatusCode status = asPlatform("POST", "/api/platform/organizations/" + org.id() + "/purge")
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(status).isEqualTo(HttpStatus.CONFLICT); // only an ARCHIVED org can be purged
    }
}
