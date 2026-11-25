package com.aulara.organization;

import com.aulara.common.security.SecurityHeaders;
import com.aulara.organization.dto.request.CreateOrganizationRequest;
import com.aulara.organization.dto.response.OrganizationResponse;
import com.aulara.organization.dto.response.PublicSchoolPage;
import com.aulara.organization.security.PlatformRole;
import org.junit.jupiter.api.Tag;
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

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The public school directory (V11) on real PostgreSQL + RabbitMQ (Testcontainers). This is the security
 * proof that opening school profiles to the world does not weaken multi-tenant isolation:
 *
 * <ul>
 *   <li>a centre is invisible until it opts in — private by default however it is created (self-service
 *       signup or direct platform provisioning), listed only by a deliberate opt-in — and a private/unknown
 *       slug is an indistinguishable 404 (no existence oracle);</li>
 *   <li>the profile carries ONLY the whitelist — never branches/addresses (a row-secured tenant table),
 *       the numeric id, status, or commercial data;</li>
 *   <li>a forged {@code X-Org-Id} (what an attacker would send if they bypassed the gateway's header
 *       strip) cannot coax a private school out of the public endpoint.</li>
 * </ul>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"eureka.client.enabled=false", "spring.jpa.hibernate.ddl-auto=validate",
                "aulara.outbox.poll-interval-ms=400"})
@Testcontainers
class PublicDirectoryIntegrationTest {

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

    @Autowired
    private Environment environment;

    private RestClient rest() {
        return RestClient.builder()
                .baseUrl("http://localhost:" + environment.getProperty("local.server.port"))
                .requestFactory(new JdkClientHttpRequestFactory())
                .build();
    }

    // ------------------------------------------------------------------ directory content

    @Test
    void aPrivateCentreIsInvisibleAndAnOptedInOneIsFound() {
        long listed = provision("pubvis-alpha", "Pubvis Alpha Academy");
        optIn(listed, "Casablanca", "A welcoming maths centre");
        long beta = provision("pubvis-beta", "Pubvis Beta Academy");
        patchTenant(beta, "{\"publicListed\":false}"); // its owner opted back out

        PublicSchoolPage page = publicPage("?q=pubvis");
        assertThat(page.content()).extracting("slug").containsExactly("pubvis-alpha");
        assertThat(page.content()).extracting("name").doesNotContain("Pubvis Beta Academy");
        assertThat(page.totalElements()).isEqualTo(1);
        // The seeded org #1 (a Flyway seed, not created through this service) is ACTIVE but not listed — it
        // must never leak into the public directory.
        assertThat(publicPage("?q=aulara").totalElements()).isZero();
    }

    @Test
    @Tag("tenant-isolation")
    void theProfileExposesOnlyTheWhitelistAndNeverBranchOrTenantData() {
        long org = provision("leaktest", "Leaktest Academy");
        // A real branch with a distinctive address — tenant data that must NOT surface publicly. (The
        // marker is deliberately mundane text: a secret-scanner must never see a "secret"-shaped token.)
        addBranch(org, "Downtown", "12 Maple Row, Industrial Zone");
        optIn(org, "Rabat", "Est. 1998");

        String body = rest().get().uri("/api/public/schools/leaktest").retrieve().body(String.class);

        // Present: exactly the public whitelist.
        assertThat(body).contains("\"slug\":\"leaktest\"").contains("\"name\":\"Leaktest Academy\"")
                .contains("\"city\":\"Rabat\"").contains("\"description\":\"Est. 1998\"")
                .contains("\"timezone\":");
        // Absent: branch/tenant data, the numeric id, lifecycle status, timestamps.
        assertThat(body).doesNotContain("Maple Row").doesNotContain("Industrial Zone")
                .doesNotContain("branch").doesNotContain("\"id\"")
                .doesNotContain("\"status\"").doesNotContain("createdAt");
    }

    @Test
    void privateAndUnknownProfilesAreBothAnIndistinguishable404() {
        long org = provision("hidden-school", "Hidden School");
        patchTenant(org, "{\"publicListed\":false}"); // its owner opted out; exists, but private
        // Private existing slug and a wholly unknown slug return the same 404 — no existence oracle.
        assertThat(publicProfileStatus("hidden-school")).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(publicProfileStatus("no-such-school-anywhere")).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void aListedSchoolLeavesTheDirectoryOnceItIsNoLongerInAListableState() {
        long org = provision("gonesoon", "Gonesoon School");
        optIn(org, "Fes", "Closing chapter");
        assertThat(publicPage("?q=gonesoon").totalElements()).isEqualTo(1);

        setStatus(org, "SUSPENDED"); // a lapsed/blocked centre is withheld even though it opted in
        assertThat(publicPage("?q=gonesoon").totalElements()).isZero();
        assertThat(publicProfileStatus("gonesoon")).isEqualTo(HttpStatus.NOT_FOUND);
    }

    // ------------------------------------------------------------------ login lookup (independent of listing)

    @Test
    void aPrivateSchoolStillResolvesForLoginEvenThoughItIsInvisibleInTheDirectory() {
        long org = provision("quiet-school", "Quiet School");
        patchTenant(org, "{\"publicListed\":false}"); // its owner opted out

        assertThat(publicPage("?q=quiet-school").totalElements()).isZero();
        assertThat(publicProfileStatus("quiet-school")).isEqualTo(HttpStatus.NOT_FOUND);

        String body = rest().get().uri("/api/public/schools/quiet-school/login").retrieve().body(String.class);
        assertThat(body).contains("\"slug\":\"quiet-school\"").contains("\"name\":\"Quiet School\"");
    }

    @Test
    void aSuspendedSchoolStillResolvesForLoginSoItsMembersSeeASpecificReasonAtTheActualAttempt() {
        long org = provision("lapsed-school", "Lapsed School");
        optIn(org, "Oran", "was listed");
        setStatus(org, "SUSPENDED");

        assertThat(publicProfileStatus("lapsed-school")).isEqualTo(HttpStatus.NOT_FOUND); // gone from the directory
        assertThat(loginSchoolStatus("lapsed-school")).isEqualTo(HttpStatus.OK); // but still selectable to sign in
    }

    @Test
    void anArchivedOrUnknownSchoolIsAnIndistinguishable404ForLoginToo() {
        long org = provision("leaving-school", "Leaving School");
        archive(org); // real archival is a dual-control offboard: owner requests, platform confirms

        assertThat(loginSchoolStatus("leaving-school")).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(loginSchoolStatus("no-such-school-anywhere")).isEqualTo(HttpStatus.NOT_FOUND);
    }

    // ------------------------------------------------------------------ search / filter / paging

    @Test
    void searchCityFilterAndPaginationBehaveAndPageSizeIsCapped() {
        long a = provision("pagetest-a", "Pagetest One");
        long b = provision("pagetest-b", "Pagetest Two");
        long c = provision("pagetest-c", "Pagetest Three");
        optIn(a, "Fes", "one");
        optIn(b, "Fes", "two");
        optIn(c, "Tangier", "three");

        // Free-text query over the three.
        assertThat(publicPage("?q=pagetest").totalElements()).isEqualTo(3);
        // City filter narrows to the two in Fes.
        assertThat(publicPage("?q=pagetest&city=fes").totalElements()).isEqualTo(2);

        // Pagination: 3 results over pages of 2 (sorted by name — One, Three, Two).
        PublicSchoolPage first = publicPage("?q=pagetest&size=2&page=0");
        assertThat(first.content()).hasSize(2);
        assertThat(first.totalElements()).isEqualTo(3);
        assertThat(first.totalPages()).isEqualTo(2);
        assertThat(publicPage("?q=pagetest&size=2&page=1").content()).hasSize(1);

        // A caller cannot pull the whole registry in one request — size is clamped server-side.
        assertThat(publicPage("?q=pagetest&size=1000").size()).isLessThanOrEqualTo(50);
    }

    // ------------------------------------------------------------------ opt-in flow

    @Test
    void aPlatformCreatedSchoolIsPrivateByDefault() {
        // Public discovery is strictly opt-in: even a platform-provisioned centre starts unlisted and absent
        // from the directory (self-service signups are likewise private, staying PENDING_VERIFICATION until the
        // funnel completes). Listing is turned on deliberately by the owner (or operator directory control), and
        // the auth/operator surfaces never depend on publicListed (the auth<->public-directory decoupling).
        long org = provision("newly-made", "Newly Made School");
        assertThat(tenantGet(org).publicListed()).isFalse();
        assertThat(publicPage("?q=newly-made").totalElements()).isZero();
    }

    @Test
    void optingOutAndBackInRoundTripsThroughTheOwnerSurface() {
        long org = provision("roundtrip", "Roundtrip School");
        assertThat(tenantGet(org).publicListed()).isFalse(); // private by default until the owner opts in
        assertThat(publicPage("?q=roundtrip").totalElements()).isZero();

        // Opting in publishes the centre to the directory with its curated public fields.
        OrganizationResponse afterOptIn = patchTenant(org,
                "{\"publicListed\":true,\"publicCity\":\"Marrakech\",\"publicDescription\":\"Since 2001\"}");
        assertThat(afterOptIn.publicListed()).isTrue();
        assertThat(afterOptIn.publicCity()).isEqualTo("Marrakech");
        assertThat(publicPage("?q=roundtrip").totalElements()).isEqualTo(1);

        // A blank string clears a public field; opting out removes the centre from the directory again.
        OrganizationResponse afterOptOut = patchTenant(org, "{\"publicCity\":\"\",\"publicListed\":false}");
        assertThat(afterOptOut.publicCity()).isNull();
        assertThat(afterOptOut.publicListed()).isFalse();
        assertThat(publicPage("?q=roundtrip").totalElements()).isZero();

        // ...and opting back in re-lists it through the same owner surface.
        OrganizationResponse afterOptBackIn = patchTenant(org, "{\"publicListed\":true,\"publicCity\":\"Marrakech\"}");
        assertThat(afterOptBackIn.publicListed()).isTrue();
        assertThat(publicPage("?q=roundtrip").totalElements()).isEqualTo(1);
    }

    // ------------------------------------------------------------------ isolation / authz

    @Test
    @Tag("tenant-isolation")
    void aForgedOrgHeaderCannotRevealAPrivateSchool() {
        long privateOrg = provision("forged-target", "Forged Target School");
        patchTenant(privateOrg, "{\"publicListed\":false}"); // its owner opted out

        // An attacker who bypassed the gateway's header strip and forged X-Org-Id (even to the target's
        // own id, with an admin role) still gets 404 — the public path never honours a tenant context.
        HttpStatusCode forged = rest().get().uri("/api/public/schools/forged-target")
                .header(SecurityHeaders.ORG_ID, String.valueOf(privateOrg))
                .header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.USER_ID, "5")
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(forged).isEqualTo(HttpStatus.NOT_FOUND);
    }

    // ------------------------------------------------------------------ helpers

    private Long provision(String slug, String name) {
        return rest().post().uri("/api/platform/organizations")
                .header(SecurityHeaders.USER_ROLE, PlatformRole.PLATFORM_ADMIN)
                .header(SecurityHeaders.USER_ID, "1")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new CreateOrganizationRequest(slug, name, "Africa/Casablanca", null))
                .retrieve().body(OrganizationResponse.class).id();
    }

    private void optIn(long orgId, String city, String description) {
        patchTenant(orgId, "{\"publicListed\":true,\"publicCity\":\"" + city
                + "\",\"publicDescription\":\"" + description + "\"}");
    }

    private OrganizationResponse patchTenant(long orgId, String jsonBody) {
        return rest().patch().uri("/api/organization")
                .header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.USER_ID, "5")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .contentType(MediaType.APPLICATION_JSON)
                .body(jsonBody)
                .retrieve().body(OrganizationResponse.class);
    }

    private OrganizationResponse tenantGet(long orgId) {
        return rest().get().uri("/api/organization")
                .header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.USER_ID, "5")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .retrieve().body(OrganizationResponse.class);
    }

    private void addBranch(long orgId, String name, String address) {
        rest().post().uri("/api/organization/branches")
                .header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.USER_ID, "5")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"name\":\"" + name + "\",\"address\":\"" + address + "\"}")
                .retrieve().toBodilessEntity();
    }

    /** Real archival: the owner requests offboarding, then the platform confirms it (instant lockout). */
    private void archive(long orgId) {
        rest().post().uri("/api/organization/offboard")
                .header(SecurityHeaders.USER_ROLE, "OWNER")
                .header(SecurityHeaders.USER_ID, "5")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .retrieve().toBodilessEntity();
        rest().post().uri("/api/platform/organizations/" + orgId + "/offboard/confirm")
                .header(SecurityHeaders.USER_ROLE, PlatformRole.PLATFORM_ADMIN)
                .header(SecurityHeaders.USER_ID, "1")
                .retrieve().toBodilessEntity();
    }

    private void setStatus(long id, String status) {
        rest().patch().uri("/api/platform/organizations/" + id + "/status")
                .header(SecurityHeaders.USER_ROLE, PlatformRole.PLATFORM_ADMIN)
                .header(SecurityHeaders.USER_ID, "1")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"status\":\"" + status + "\"}")
                .retrieve().toBodilessEntity();
    }

    private PublicSchoolPage publicPage(String query) {
        return rest().get().uri("/api/public/schools" + query).retrieve().body(PublicSchoolPage.class);
    }

    private HttpStatusCode publicProfileStatus(String slug) {
        return rest().get().uri("/api/public/schools/" + slug).exchange((rq, rs) -> rs.getStatusCode());
    }

    private HttpStatusCode loginSchoolStatus(String slug) {
        return rest().get().uri("/api/public/schools/" + slug + "/login").exchange((rq, rs) -> rs.getStatusCode());
    }
}
