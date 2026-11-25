package com.aulara.organization;

import com.aulara.common.security.SecurityHeaders;
import com.aulara.organization.dto.request.CreateOrganizationRequest;
import com.aulara.organization.dto.response.OrganizationResponse;
import com.aulara.organization.security.PlatformRole;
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
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Org data export end-to-end on real PostgreSQL + RabbitMQ (Testcontainers), with the six domain
 * services' {@code /internal/export} stubbed at the HTTP boundary via simple discovery. Proves the
 * portability half of Phase 26: the OWNER pulls a complete cross-service bundle — a manifest plus every
 * service's families — of exactly their own org's data, and only the OWNER may.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"eureka.client.enabled=false", "spring.jpa.hibernate.ddl-auto=validate",
                "aulara.platform.admin.email=ops@aulara.test",
                "aulara.platform.admin.password=platform-secret-1"})
@Testcontainers
class OrgExportIntegrationTest {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    @Container
    static RabbitMQContainer rabbit = new RabbitMQContainer("rabbitmq:3-management-alpine")
            .withStartupTimeout(java.time.Duration.ofMinutes(4));

    static final List<String> REMOTE_SERVICES = List.of("user-service", "course-service",
            "session-service", "payment-service", "subscription-service", "notification-service");

    static HttpServer stub;
    static final AtomicInteger remoteExportCalls = new AtomicInteger();

    static {
        try {
            stub = HttpServer.create(new InetSocketAddress(0), 0);
            // Each domain service answers with one family holding one row, so a complete bundle is 6 remote rows.
            stub.createContext("/internal/export", exchange -> {
                remoteExportCalls.incrementAndGet();
                byte[] body = "{\"stub_family\":[{\"id\":1}]}".getBytes(StandardCharsets.UTF_8);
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
        for (String service : REMOTE_SERVICES) {
            registry.add("spring.cloud.discovery.client.simple.instances." + service + "[0].uri", () -> stubUri);
        }
    }

    @Autowired
    private Environment environment;

    private RestClient rest() {
        return RestClient.builder()
                .baseUrl("http://localhost:" + environment.getProperty("local.server.port"))
                .requestFactory(new JdkClientHttpRequestFactory())
                .build();
    }

    private OrganizationResponse createOrg(String slug) {
        return rest().post().uri("/api/platform/organizations")
                .header(SecurityHeaders.USER_ROLE, PlatformRole.PLATFORM_ADMIN).header(SecurityHeaders.USER_ID, "1")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new CreateOrganizationRequest(slug, slug + " Center", "UTC", null))
                .retrieve().body(OrganizationResponse.class);
    }

    private RestClient.RequestHeadersSpec<?> exportAs(String role, long org) {
        return rest().post().uri("/api/organization/export")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, role)
                .header(SecurityHeaders.ORG_ID, String.valueOf(org));
    }

    // ---------------------------------------------------------------- the bundle

    @Test
    @SuppressWarnings("unchecked")
    void ownerExportsCompleteCrossServiceBundleOfOwnOrgOnly() {
        remoteExportCalls.set(0);
        OrganizationResponse mine = createOrg("exporting-org");
        OrganizationResponse other = createOrg("other-org"); // a second tenant, to prove isolation
        long id = mine.id();

        Map<String, Object> bundle = exportAs("OWNER", id).retrieve().body(Map.class);
        assertThat(bundle).containsKeys("manifest", "data");

        // Manifest: this org, all seven services, a positive row total.
        Map<String, Object> manifest = (Map<String, Object>) bundle.get("manifest");
        assertThat(manifest.get("schema")).isEqualTo("aulara.org-export.v1");
        assertThat(((Number) manifest.get("organizationId")).longValue()).isEqualTo(id);
        assertThat((List<String>) manifest.get("services"))
                .containsExactly("organization-service", "user-service", "course-service",
                        "session-service", "payment-service", "subscription-service", "notification-service");
        assertThat(((Number) manifest.get("totalRows")).longValue()).isPositive();

        // Every service contributes its section; the six remote ones were actually called.
        Map<String, Object> data = (Map<String, Object>) bundle.get("data");
        assertThat(data).containsOnlyKeys("organization-service", "user-service", "course-service",
                "session-service", "payment-service", "subscription-service", "notification-service");
        assertThat(remoteExportCalls.get()).as("all six domain services exported").isEqualTo(6);
        for (String service : REMOTE_SERVICES) {
            assertThat((Map<String, Object>) data.get(service)).containsKey("stub_family");
        }

        // Local families are present, and scoped to THIS org only — the other tenant never leaks in.
        Map<String, Object> local = (Map<String, Object>) data.get("organization-service");
        assertThat(local).containsKeys("organizations", "branches", "saas_subscriptions",
                "invoices", "org_active_enrollments", "org_usage", "signup_verification_tokens", "audit_log");
        List<Map<String, Object>> organizations = (List<Map<String, Object>>) local.get("organizations");
        assertThat(organizations).hasSize(1);
        assertThat(((Number) organizations.get(0).get("id")).longValue())
                .as("only the caller's own org row, never the other tenant's").isEqualTo(id);
        assertThat(other.id()).isNotEqualTo(id);
    }

    @Test
    @SuppressWarnings("unchecked")
    void thePlatformCanSeeWhetherAndWhenTheOwnerExportedButNothingOfTheData() {
        long id = createOrg("export-status-org").id();
        String lifecycleUri = "/api/platform/organizations/" + id + "/lifecycle";
        java.util.function.Supplier<Map<String, Object>> lifecycle = () -> rest().get().uri(lifecycleUri)
                .header(SecurityHeaders.USER_ROLE, PlatformRole.PLATFORM_ADMIN).header(SecurityHeaders.USER_ID, "1")
                .retrieve().body(Map.class);

        assertThat(lifecycle.get().get("lastExportAt")).as("never exported yet").isNull();

        exportAs("OWNER", id).retrieve().body(Map.class);

        Map<String, Object> after = lifecycle.get();
        assertThat(after.get("lastExportAt")).as("the export is on record").isNotNull();
        assertThat(after.keySet()).as("a timestamp only, never the exported data")
                .doesNotContain("data", "manifest", "bundle");
    }

    @Test
    void onlyTheOwnerMayExport() {
        long id = createOrg("guarded-org").id();
        HttpStatusCode admin = exportAs("ORG_ADMIN", id).exchange((rq, rs) -> rs.getStatusCode());
        assertThat(admin).as("admins run the school; taking out all its data is the owner's prerogative")
                .isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void exportingAnUnknownOrgIsNotFound() {
        HttpStatusCode missing = exportAs("OWNER", 999_999L).exchange((rq, rs) -> rs.getStatusCode());
        assertThat(missing).isEqualTo(HttpStatus.NOT_FOUND);
    }
}
