package com.aulara.organization;

import com.aulara.common.event.SaasSubscriptionChangedEvent;
import com.aulara.common.security.SecurityHeaders;
import com.aulara.organization.dto.request.CreateOrganizationRequest;
import com.aulara.organization.dto.response.OrganizationResponse;
import com.aulara.organization.dto.response.PlatformConsoleDtos;
import com.aulara.organization.dto.response.PublicSchoolPage;
import com.aulara.organization.dto.response.PublicSchoolSummary;
import com.aulara.organization.security.PlatformRole;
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

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * The platform operator's console (matrix rows PA-02 .. PA-23) on real PostgreSQL + RabbitMQ, through the real HTTP
 * stack: school search / filter / paging, one-screen overview, profile + branding override, slug change, directory
 * control, audit trail, dashboard statistics, plan-band teacher limits, and the guarantee that no tenant caller
 * reaches any of it.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"eureka.client.enabled=false", "spring.jpa.hibernate.ddl-auto=validate",
                "aulara.outbox.poll-interval-ms=400"})
@Testcontainers
class PlatformConsoleIntegrationTest {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Container
    static RabbitMQContainer rabbit = new RabbitMQContainer("rabbitmq:3-management-alpine")
            .withStartupTimeout(java.time.Duration.ofMinutes(4));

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

    /** Captures the commercial events so a plan change can be asserted on the wire. */
    @TestConfiguration
    static class SaasTapConfig {
        static final String QUEUE = "test.console.saas.tap";

        @Bean
        Queue consoleSaasTapQueue() {
            return new Queue(QUEUE, false);
        }

        @Bean
        Binding consoleSaasTapBinding(Queue consoleSaasTapQueue, TopicExchange tutoringEventsExchange) {
            return BindingBuilder.bind(consoleSaasTapQueue).to(tutoringEventsExchange).with("saas.subscription.#");
        }
    }

    @Autowired
    private Environment environment;
    @Autowired
    private RabbitTemplate rabbitTemplate;

    // ------------------------------------------------------------------------------------------ helpers

    private RestClient rest() {
        return RestClient.builder()
                .baseUrl("http://localhost:" + environment.getProperty("local.server.port"))
                .requestFactory(new JdkClientHttpRequestFactory())
                .build();
    }

    private RestClient.RequestBodySpec platform(String method, String uri) {
        RestClient.RequestBodySpec spec = switch (method) {
            case "PUT" -> rest().put().uri(uri);
            case "PATCH" -> rest().patch().uri(uri);
            default -> rest().post().uri(uri);
        };
        return spec.header(SecurityHeaders.USER_ROLE, PlatformRole.PLATFORM_ADMIN)
                .header(SecurityHeaders.USER_ID, "1")
                .contentType(MediaType.APPLICATION_JSON);
    }

    private RestClient.RequestBodySpec tenant(String method, String uri, String role, long orgId) {
        RestClient.RequestBodySpec spec = "PATCH".equals(method) ? rest().patch().uri(uri) : rest().post().uri(uri);
        return spec.header(SecurityHeaders.USER_ROLE, role)
                .header(SecurityHeaders.USER_ID, "5")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .contentType(MediaType.APPLICATION_JSON);
    }

    private <T> T get(String uri, ParameterizedTypeReference<T> type) {
        return rest().get().uri(uri)
                .header(SecurityHeaders.USER_ROLE, PlatformRole.PLATFORM_ADMIN)
                .header(SecurityHeaders.USER_ID, "1")
                .retrieve().body(type);
    }

    private <T> T get(String uri, Class<T> type) {
        return rest().get().uri(uri)
                .header(SecurityHeaders.USER_ROLE, PlatformRole.PLATFORM_ADMIN)
                .header(SecurityHeaders.USER_ID, "1")
                .retrieve().body(type);
    }

    private Long provision(String slug) {
        return platform("POST", "/api/platform/organizations")
                .body(new CreateOrganizationRequest(slug, slug + " Centre", "UTC", null))
                .retrieve().body(OrganizationResponse.class).id();
    }

    private PlatformConsoleDtos.PageResponse<PlatformConsoleDtos.SchoolRow> search(String query) {
        return get("/api/platform/organizations/search?" + query,
                new ParameterizedTypeReference<PlatformConsoleDtos.PageResponse<PlatformConsoleDtos.SchoolRow>>() { });
    }

    private HttpStatusCode tenantStatus(String role, long orgId, String body) {
        return tenant("PATCH", "/api/organization", role, orgId).body(body).exchange((rq, rs) -> rs.getStatusCode());
    }

    private HttpStatusCode publicStatus(String slug) {
        return rest().get().uri("/api/public/schools/" + slug).exchange((rq, rs) -> rs.getStatusCode());
    }

    private List<String> publicSlugs(String query) {
        return rest().get().uri("/api/public/schools?q=" + query).retrieve().body(PublicSchoolPage.class)
                .content().stream().map(PublicSchoolSummary::slug).toList();
    }

    private void list(long orgId) {
        tenant("PATCH", "/api/organization", "OWNER", orgId).body("{\"publicListed\":true}")
                .retrieve().toBodilessEntity();
    }

    // -------------------------------------------------------------------------------------- PA-02 list

    @Test
    void theSchoolListSearchesFiltersPagesAndSorts() {
        // A prefix no other test in this shared database uses, so the counts below are exact.
        Long beta = provision("ranked-beta");
        Long gamma = provision("ranked-gamma");
        provision("ranked-alpha");
        tenant("PATCH", "/api/organization", "OWNER", beta)
                .body("{\"publicListed\":true,\"publicCity\":\"Oran\"}").retrieve().toBodilessEntity();
        platform("PUT", "/api/platform/organizations/" + beta + "/subscription/band")
                .body("{\"bandCode\":\"MEDIUM\"}").retrieve().toBodilessEntity();

        var first = search("q=ranked&sort=name,asc&size=2&page=0");
        assertThat(first.content()).extracting(PlatformConsoleDtos.SchoolRow::slug)
                .containsExactly("ranked-alpha", "ranked-beta");
        assertThat(first.totalElements()).isEqualTo(3);
        assertThat(first.totalPages()).isEqualTo(2);
        assertThat(search("q=ranked&sort=name,asc&size=2&page=1").content())
                .extracting(PlatformConsoleDtos.SchoolRow::slug).containsExactly("ranked-gamma");
        assertThat(search("q=ranked&sort=name,desc").content().get(0).slug()).isEqualTo("ranked-gamma");

        assertThat(search("q=ranked&listed=true").content())
                .extracting(PlatformConsoleDtos.SchoolRow::slug).containsExactly("ranked-beta");
        assertThat(search("q=Oran").content()).extracting(PlatformConsoleDtos.SchoolRow::slug)
                .contains("ranked-beta").doesNotContain("ranked-alpha", "ranked-gamma"); // city match, any case
        assertThat(search("q=ranked&band=MEDIUM").content())
                .extracting(PlatformConsoleDtos.SchoolRow::slug).containsExactly("ranked-beta");
        assertThat(search("q=ranked&band=NO-SUCH-BAND").totalElements()).isZero();

        platform("PATCH", "/api/platform/organizations/" + gamma + "/status")
                .body("{\"status\":\"SUSPENDED\"}").retrieve().toBodilessEntity();
        assertThat(search("q=ranked&status=SUSPENDED").content())
                .extracting(PlatformConsoleDtos.SchoolRow::slug).containsExactly("ranked-gamma");

        var row = search("q=ranked-beta").content().get(0);
        assertThat(row.subscriptionStatus()).isEqualTo("TRIALING");
        assertThat(row.publicListed()).isTrue();
        assertThat(row.city()).isEqualTo("Oran");
        assertThat(row.studentsAllowed()).isNotNull();
        assertThat(row.teachersAllowed()).isNotNull();
    }

    @Test
    void aSchoolIsArchivedOnlyThroughOffboardingNeverByAStatusPatch() {
        Long id = provision("status-guard");
        for (String target : new String[]{"ARCHIVED", "PENDING_VERIFICATION"}) {
            HttpStatusCode refused = platform("PATCH", "/api/platform/organizations/" + id + "/status")
                    .body("{\"status\":\"" + target + "\"}").exchange((rq, rs) -> rs.getStatusCode());
            assertThat(refused.value()).as("PATCH status " + target).isEqualTo(400);
        }
        assertThat(get("/api/platform/organizations/" + id, OrganizationResponse.class).status()).isEqualTo("TRIAL");

        // The live states still move freely in both directions.
        for (String live : new String[]{"SUSPENDED", "ACTIVE", "PAST_DUE", "TRIAL"}) {
            HttpStatusCode moved = platform("PATCH", "/api/platform/organizations/" + id + "/status")
                    .body("{\"status\":\"" + live + "\"}").exchange((rq, rs) -> rs.getStatusCode());
            assertThat(moved.value()).as("PATCH status " + live).isEqualTo(200);
        }
    }

    @Test
    void anUnverifiedSignupShellIsNotListedAsASchool() {
        assertThat(search("size=100").content())
                .noneSatisfy(r -> assertThat(r.status()).isEqualTo("PENDING_VERIFICATION"));
    }

    // ---------------------------------------------------------------------------- PA-04 / PA-08 / AD-47

    @Test
    void platformEditsProfileAndBrandingAndTheOwnerCanRestrictAdmins() {
        Long org = provision("branding-console");
        OrganizationResponse edited = platform("PATCH", "/api/platform/organizations/" + org)
                .body("{\"name\":\"Renamed By Platform\",\"tagline\":\"Curious\",\"theme\":\"violet\",\"accentColor\":\"#7545C6\"}")
                .retrieve().body(OrganizationResponse.class);
        assertThat(edited.name()).isEqualTo("Renamed By Platform");
        assertThat(edited.accentColor()).isEqualTo("#7545c6"); // normalised, secondary accent stored
        assertThat(edited.theme()).isEqualTo("violet");
        assertThat(edited.adminsMayEditBranding()).isTrue();

        HttpStatusCode invalid = platform("PATCH", "/api/platform/organizations/" + org)
                .body("{\"accentColor\":\"purple\"}").exchange((rq, rs) -> rs.getStatusCode());
        assertThat(invalid).isEqualTo(HttpStatus.BAD_REQUEST);

        // The owner decides whether admins may touch the branding.
        assertThat(tenantStatus("OWNER", org, "{\"adminsMayEditBranding\":false}")).isEqualTo(HttpStatus.OK);
        assertThat(tenantStatus("ORG_ADMIN", org, "{\"tagline\":\"By an admin\"}")).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(tenantStatus("ORG_ADMIN", org, "{\"accentColor\":\"#112233\"}")).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(tenantStatus("ORG_ADMIN", org, "{\"publicCity\":\"Algiers\"}")).isEqualTo(HttpStatus.OK); // not branding
        assertThat(tenantStatus("OWNER", org, "{\"tagline\":\"By the owner\"}")).isEqualTo(HttpStatus.OK);
        assertThat(tenantStatus("ORG_ADMIN", org, "{\"adminsMayEditBranding\":true}")).isEqualTo(HttpStatus.FORBIDDEN);
    }

    // -------------------------------------------------------------------------------------- PA-05 slug

    @Test
    void changingASlugIsValidatedRecordedAndMovesTheSchool() {
        Long org = provision("slug-old");
        provision("slug-taken");
        list(org);
        assertThat(publicStatus("slug-old")).isEqualTo(HttpStatus.OK);

        OrganizationResponse renamed = platform("PATCH", "/api/platform/organizations/" + org + "/slug")
                .body("{\"slug\":\"Slug-New\"}").retrieve().body(OrganizationResponse.class);
        assertThat(renamed.slug()).isEqualTo("slug-new"); // normalised
        assertThat(publicStatus("slug-new")).isEqualTo(HttpStatus.OK);
        assertThat(publicStatus("slug-old")).isEqualTo(HttpStatus.NOT_FOUND); // the old slug stops resolving

        String[][] cases = {{"slug-taken", "409"}, {"platform", "400"}, {"slug-new", "400"}, {"Bad Slug!", "400"}, {"x", "400"}};
        for (String[] bad : cases) {
            HttpStatusCode status = platform("PATCH", "/api/platform/organizations/" + org + "/slug")
                    .body("{\"slug\":\"" + bad[0] + "\"}").exchange((rq, rs) -> rs.getStatusCode());
            assertThat(status.value()).as("slug " + bad[0]).isEqualTo(Integer.parseInt(bad[1]));
        }

        var overview = get("/api/platform/organizations/" + org + "/overview", PlatformConsoleDtos.SchoolOverview.class);
        assertThat(overview.slugHistory()).hasSize(1);
        assertThat(overview.slugHistory().get(0).oldSlug()).isEqualTo("slug-old");
        assertThat(overview.slugHistory().get(0).newSlug()).isEqualTo("slug-new");
    }

    // ------------------------------------------------------------------------------------ PA-20 directory

    @Test
    void theDirectoryBlockOverridesTheOwnersOptInAndFeaturingOrdersTheList() {
        Long a = provision("dir-a-school");
        Long b = provision("dir-b-school");
        list(a);
        list(b);
        assertThat(publicSlugs("dir-")).containsExactly("dir-a-school", "dir-b-school");

        // Featured first, whatever the alphabet says. A flag left out is left as it was (here: not blocked).
        platform("PATCH", "/api/platform/organizations/" + b + "/directory")
                .body("{\"featured\":true}").retrieve().toBodilessEntity();
        assertThat(publicSlugs("dir-")).containsExactly("dir-b-school", "dir-a-school");

        // A block needs a reason, then hides the school from the list and its profile; the owner's choice stays.
        HttpStatusCode noReason = platform("PATCH", "/api/platform/organizations/" + a + "/directory")
                .body("{\"blocked\":true}").exchange((rq, rs) -> rs.getStatusCode());
        assertThat(noReason).isEqualTo(HttpStatus.BAD_REQUEST);
        OrganizationResponse blocked = platform("PATCH", "/api/platform/organizations/" + a + "/directory")
                .body("{\"blocked\":true,\"reason\":\"Misleading claims\"}").retrieve().body(OrganizationResponse.class);
        assertThat(blocked.directoryBlocked()).isTrue();
        assertThat(blocked.publicListed()).isTrue(); // the owner's opt-in is untouched
        assertThat(publicSlugs("dir-")).containsExactly("dir-b-school");
        assertThat(publicStatus("dir-a-school")).isEqualTo(HttpStatus.NOT_FOUND);

        // Featuring a blocked school neither lifts the block nor loses the reason on record.
        OrganizationResponse stillBlocked = platform("PATCH", "/api/platform/organizations/" + a + "/directory")
                .body("{\"featured\":true}").retrieve().body(OrganizationResponse.class);
        assertThat(stillBlocked.directoryBlocked()).isTrue();
        assertThat(stillBlocked.directoryFeatured()).isFalse();
        assertThat(stillBlocked.directoryBlockReason()).isEqualTo("Misleading claims");

        platform("PATCH", "/api/platform/organizations/" + a + "/directory")
                .body("{\"blocked\":false,\"featured\":false}").retrieve().toBodilessEntity();
        assertThat(publicStatus("dir-a-school")).isEqualTo(HttpStatus.OK);
    }

    // -------------------------------------------------------------------------------------- PA-21 audit

    @Test
    void everyPlatformMutationIsAuditedAndTheAuditCanBeFiltered() {
        Long org = provision("audited-school");
        platform("PATCH", "/api/platform/organizations/" + org + "/status")
                .body("{\"status\":\"SUSPENDED\"}").retrieve().toBodilessEntity();

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            var page = get("/api/platform/audit?organizationId=" + org,
                    new ParameterizedTypeReference<PlatformConsoleDtos.PageResponse<PlatformConsoleDtos.AuditRow>>() { });
            assertThat(page.content()).extracting(PlatformConsoleDtos.AuditRow::action)
                    .contains("POST organizations", "PATCH organizations/{id}/status");
            var status = page.content().stream().filter(r -> r.action().endsWith("/status")).findFirst().orElseThrow();
            assertThat(status.actor()).isEqualTo("1");
            assertThat(status.organizationSlug()).isEqualTo("audited-school");
            assertThat(status.summary()).contains("TRIAL -> SUSPENDED");
        });
        var filtered = get("/api/platform/audit?organizationId=" + org + "&action=status",
                new ParameterizedTypeReference<PlatformConsoleDtos.PageResponse<PlatformConsoleDtos.AuditRow>>() { });
        assertThat(filtered.content()).hasSize(1);
        var none = get("/api/platform/audit?organizationId=" + org + "&from=2999-01-01",
                new ParameterizedTypeReference<PlatformConsoleDtos.PageResponse<PlatformConsoleDtos.AuditRow>>() { });
        assertThat(none.totalElements()).isZero();
    }

    // -------------------------------------------------------------------------- PA-17..PA-19 dashboard

    @Test
    void statsGrowthAndAlertsDescribeThePlatform() {
        Long suspended = provision("stats-suspended");
        platform("PATCH", "/api/platform/organizations/" + suspended + "/status")
                .body("{\"status\":\"SUSPENDED\"}").retrieve().toBodilessEntity();

        var stats = get("/api/platform/stats", PlatformConsoleDtos.PlatformStats.class);
        assertThat(stats.schools()).isGreaterThanOrEqualTo(2);
        assertThat(stats.schoolsByStatus()).containsKeys("TRIAL", "SUSPENDED", "ACTIVE");
        assertThat(stats.schoolsByStatus().get("SUSPENDED")).isGreaterThanOrEqualTo(1);
        assertThat(stats.schoolsByBand()).isNotEmpty();
        assertThat(stats.monthlyRecurringRevenue()).isNotNull();
        assertThat(stats.alerts()).anySatisfy(alert -> {
            assertThat(alert.kind()).isEqualTo("SUSPENDED");
            assertThat(alert.slug()).isEqualTo("stats-suspended");
        });

        var growth = get("/api/platform/stats/growth?months=3",
                new ParameterizedTypeReference<List<PlatformConsoleDtos.GrowthPoint>>() { });
        assertThat(growth).hasSize(3);
        assertThat(growth.get(2).newSchools()).isGreaterThanOrEqualTo(1); // this month
        assertThat(growth.get(2).totalSchools()).isGreaterThanOrEqualTo(growth.get(0).totalSchools());
    }

    // --------------------------------------------------------------------------- PA-07 / PA-15 / PA-23

    @Test
    void theOverviewAssemblesASchoolOnOneScreen() {
        Long org = provision("overview-school");
        var overview = get("/api/platform/organizations/" + org + "/overview", PlatformConsoleDtos.SchoolOverview.class);
        assertThat(overview.organization().slug()).isEqualTo("overview-school");
        assertThat(overview.subscription().status().name()).isEqualTo("TRIALING");
        assertThat(overview.subscription().maxActiveTeachers()).isNotNull();
        assertThat(overview.usage().studentsAllowed()).isEqualTo(overview.subscription().maxActiveStudents());
        assertThat(overview.usage().teachersAllowed()).isEqualTo(overview.subscription().maxActiveTeachers());
        assertThat(overview.lifecycle().status()).isEqualTo("TRIAL");
        assertThat(overview.lifecycle().offboardRequestedAt()).isNull();
        assertThat(overview.slugHistory()).isEmpty();
        assertThat(get("/api/platform/organizations/" + org + "/usage", PlatformConsoleDtos.Usage.class)
                .studentsUsed()).isZero();
        assertThat(get("/api/platform/organizations/" + org + "/lifecycle", PlatformConsoleDtos.Lifecycle.class)
                .purgeEligibleAt()).isNull(); // not archived
    }

    // ------------------------------------------------------------------------------ PA-13 / PA-14 limits

    @Test
    void aBandCarriesATeacherLimitThatTheOperatorEditsAndThatIsPublic() {
        String created = platform("POST", "/api/platform/plans/1/bands")
                .body("{\"code\":\"TEACHERS7\",\"maxActiveStudents\":100,\"monthlyPrice\":10,\"annualPrice\":100,"
                        + "\"currency\":\"DZD\",\"maxActiveTeachers\":7}")
                .retrieve().body(String.class);
        assertThat(created).contains("\"maxActiveTeachers\":7");
        Long bandId = Long.valueOf(created.replaceAll(".*\"id\":(\\d+).*", "$1"));

        String defaulted = platform("POST", "/api/platform/plans/1/bands")
                .body("{\"code\":\"TEACHERS-DEFAULT\",\"maxActiveStudents\":300,\"monthlyPrice\":10,\"annualPrice\":100,"
                        + "\"currency\":\"DZD\"}")
                .retrieve().body(String.class);
        assertThat(defaulted).contains("\"maxActiveTeachers\":60"); // a fifth of the student cap

        String edited = platform("PATCH", "/api/platform/plans/bands/" + bandId)
                .body("{\"maxActiveTeachers\":12}").retrieve().body(String.class);
        assertThat(edited).contains("\"maxActiveTeachers\":12");
        assertThat(rest().get().uri("/api/public/pricing").retrieve().body(String.class)).contains("\"maxActiveTeachers\"");
        HttpStatusCode invalid = platform("PATCH", "/api/platform/plans/bands/" + bandId)
                .body("{\"maxActiveTeachers\":0}").exchange((rq, rs) -> rs.getStatusCode());
        assertThat(invalid).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void movingASchoolToAnotherBandPublishesTheNewLimitsAtOnce() {
        Long org = provision("band-move");
        while (rabbitTemplate.receiveAndConvert(SaasTapConfig.QUEUE, 300) != null) {
            // drain the provisioning events first
        }
        platform("PUT", "/api/platform/organizations/" + org + "/subscription/band")
                .body("{\"bandCode\":\"LARGE\"}").retrieve().toBodilessEntity();

        List<Object> seen = new ArrayList<>();
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            Object next;
            while ((next = rabbitTemplate.receiveAndConvert(SaasTapConfig.QUEUE, 500)) != null) {
                seen.add(next);
            }
            assertThat(seen).anySatisfy(m -> {
                var e = (SaasSubscriptionChangedEvent) m;
                assertThat(e.organizationId()).isEqualTo(org);
                assertThat(e.bandCode()).isEqualTo("LARGE");
                assertThat(e.reason()).isEqualTo("band changed");
                assertThat(e.maxActiveTeachers()).isNotNull();
            });
        });
    }

    @Test
    void servicesReadAnOrganizationsPlanLimitsThroughTheInternalEndpoint() {
        Long org = provision("internal-limits");
        String body = rest().get().uri("/internal/orgs/" + org + "/entitlements").retrieve().body(String.class);
        assertThat(body).contains("\"maxActiveStudents\"").contains("\"maxActiveTeachers\"").contains("\"TRIALING\"");
        HttpStatusCode unknown = rest().get().uri("/internal/orgs/999999/entitlements")
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(unknown).isEqualTo(HttpStatus.NOT_FOUND);
    }

    // ------------------------------------------------------------------------------------------ guard

    @Test
    void tenantCallersAreRefusedOnEveryConsoleEndpoint() {
        Long org = provision("console-guarded");
        String[] uris = {"/api/platform/organizations/search", "/api/platform/organizations/" + org + "/overview",
                "/api/platform/organizations/" + org + "/usage", "/api/platform/organizations/" + org + "/lifecycle",
                "/api/platform/stats", "/api/platform/stats/growth", "/api/platform/audit", "/api/platform/signups"};
        for (String uri : uris) {
            HttpStatusCode status = rest().get().uri(uri).header(SecurityHeaders.USER_ROLE, "OWNER")
                    .header(SecurityHeaders.USER_ID, "5").header(SecurityHeaders.ORG_ID, String.valueOf(org))
                    .exchange((rq, rs) -> rs.getStatusCode());
            assertThat(status).as(uri).isEqualTo(HttpStatus.FORBIDDEN);
        }
        HttpStatusCode write = rest().patch().uri("/api/platform/organizations/" + org + "/slug")
                .header(SecurityHeaders.USER_ROLE, "ORG_ADMIN").header(SecurityHeaders.USER_ID, "5")
                .contentType(MediaType.APPLICATION_JSON).body("{\"slug\":\"hijacked\"}")
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(write).isEqualTo(HttpStatus.FORBIDDEN);
    }
}
