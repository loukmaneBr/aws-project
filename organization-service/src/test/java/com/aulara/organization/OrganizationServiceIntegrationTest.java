package com.aulara.organization;

import com.aulara.common.event.BranchCreatedEvent;
import com.aulara.common.event.OrganizationCreatedEvent;
import com.aulara.common.messaging.EventChannels;
import com.aulara.common.security.SecurityHeaders;
import com.aulara.organization.dto.request.CreateOrganizationRequest;
import com.aulara.organization.dto.request.PlatformLoginRequest;
import com.aulara.organization.dto.response.OrganizationResponse;
import com.aulara.organization.dto.response.PlatformAuthResponse;
import com.aulara.organization.security.PlatformRole;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Tag;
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

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

/**
 * Full-flow test on real PostgreSQL + RabbitMQ (Testcontainers). Proves provisioning, the
 * platform-auth boundary (tenant tokens rejected), slug rules, the seeded org #1, and that registry
 * events carry a populated envelope v2.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"eureka.client.enabled=false", "spring.jpa.hibernate.ddl-auto=validate",
                "aulara.platform.admin.email=ops@aulara.test",
                "aulara.platform.admin.password=platform-secret-1",
                // Phase H: enable the auto-lock so the DunningJob actually moves overdue tenants to PAST_DUE.
                "aulara.commercial.lock-on-past-due=true",
                // Drain the outbox briskly so registry-event assertions see delivery within their window.
                "aulara.outbox.poll-interval-ms=400"})
@Testcontainers
class OrganizationServiceIntegrationTest {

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

    /** A test queue that captures every registry event so the test can assert on the envelope. */
    @TestConfiguration
    static class RegistryTapConfig {
        static final String QUEUE = "test.registry.tap.queue";
        /** A separate tap for saas.subscription.* so it never crowds the registry tap's 50-message window. */
        static final String SAAS_QUEUE = "test.saas.tap.queue";

        @Bean
        Queue registryTapQueue() {
            return new Queue(QUEUE, false);
        }

        @Bean
        Binding registryTapOrgBinding(Queue registryTapQueue, TopicExchange tutoringEventsExchange) {
            return BindingBuilder.bind(registryTapQueue).to(tutoringEventsExchange).with("organization.#");
        }

        @Bean
        Binding registryTapBranchBinding(Queue registryTapQueue, TopicExchange tutoringEventsExchange) {
            return BindingBuilder.bind(registryTapQueue).to(tutoringEventsExchange).with("branch.#");
        }

        @Bean
        Queue saasTapQueue() {
            return new Queue(SAAS_QUEUE, false);
        }

        @Bean
        Binding saasTapBinding(Queue saasTapQueue, TopicExchange tutoringEventsExchange) {
            return BindingBuilder.bind(saasTapQueue).to(tutoringEventsExchange).with("saas.subscription.#");
        }

        @Bean
        Binding saasBillingTapBinding(Queue saasTapQueue, TopicExchange tutoringEventsExchange) {
            return BindingBuilder.bind(saasTapQueue).to(tutoringEventsExchange).with("saas.billing.#");
        }
    }

    @Autowired
    private Environment environment;

    @Autowired
    private RabbitTemplate rabbitTemplate;
    @Autowired
    private com.aulara.common.outbox.OutboxPublisher outboxPublisher;
    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;
    @Autowired
    private org.springframework.transaction.PlatformTransactionManager txManager;

    @Autowired
    private com.aulara.organization.service.TrialExpiryJob trialExpiryJob;
    @Autowired
    private com.aulara.organization.service.RenewalInvoiceJob renewalInvoiceJob;
    @Autowired
    private com.aulara.organization.service.DunningJob dunningJob;
    @Autowired
    private com.aulara.organization.service.TrialReminderJob trialReminderJob;
    @Autowired
    private com.aulara.organization.service.OrgUsageService orgUsage;
    @Autowired
    private com.aulara.organization.service.UsageReconciliationJob usageReconciliation;

    private RestClient rest() {
        return RestClient.builder()
                .baseUrl("http://localhost:" + environment.getProperty("local.server.port"))
                .requestFactory(new JdkClientHttpRequestFactory())
                .build();
    }

    private RestClient.RequestBodySpec asPlatformPost(String uri) {
        return rest().post().uri(uri)
                .header(SecurityHeaders.USER_ROLE, PlatformRole.PLATFORM_ADMIN)
                .header(SecurityHeaders.USER_ID, "1")
                .contentType(MediaType.APPLICATION_JSON);
    }

    private List<Object> drainTap() {
        List<Object> messages = new ArrayList<>();
        Object m;
        while ((m = rabbitTemplate.receiveAndConvert(RegistryTapConfig.QUEUE, 3000)) != null) {
            messages.add(m);
            if (messages.size() > 50) {
                break;
            }
        }
        return messages;
    }

    // ---------------------------------------------------------------- seed

    @Test
    void orgOneIsSeeded() {
        OrganizationResponse org1 = rest().get().uri("/api/platform/organizations/1")
                .header(SecurityHeaders.USER_ROLE, PlatformRole.PLATFORM_ADMIN)
                .retrieve().body(OrganizationResponse.class);
        assertThat(org1.slug()).isEqualTo("aulara");
        assertThat(org1.status()).isEqualTo("ACTIVE");
        assertThat(org1.timezone()).isEqualTo("UTC");
        assertThat(org1.branches()).extracting("name").contains("Main");
    }

    // ----------------------------------------------------------- provisioning

    @Test
    void platformAdminProvisionsOrganizationWithDefaultBranch() {
        OrganizationResponse created = asPlatformPost("/api/platform/organizations")
                .body(new CreateOrganizationRequest("bright-minds", "Bright Minds Academy", "Europe/Paris", null))
                .retrieve().body(OrganizationResponse.class);

        assertThat(created.id()).isNotNull();
        assertThat(created.slug()).isEqualTo("bright-minds");
        assertThat(created.status()).isEqualTo("TRIAL");        // new tenants start trialing
        assertThat(created.timezone()).isEqualTo("Europe/Paris");
        assertThat(created.branches()).hasSize(1);
        assertThat(created.branches().get(0).name()).isEqualTo("Main");
    }

    @Test
    void provisioningEmitsRegistryEventsWithEnvelopeV2() {
        drainTap(); // clear anything from other tests
        OrganizationResponse created = asPlatformPost("/api/platform/organizations")
                .body(new CreateOrganizationRequest("evented-org", "Evented Org", "UTC", null))
                .retrieve().body(OrganizationResponse.class);

        List<Object> messages = drainTap();

        OrganizationCreatedEvent orgEvent = messages.stream()
                .filter(OrganizationCreatedEvent.class::isInstance).map(OrganizationCreatedEvent.class::cast)
                .filter(e -> "evented-org".equals(e.slug()))
                .findFirst().orElseThrow();
        assertThat(orgEvent.eventId()).isNotNull();
        assertThat(orgEvent.occurredAt()).isNotNull();
        assertThat(orgEvent.eventVersion()).isEqualTo(1);
        assertThat(orgEvent.organizationId()).isEqualTo(created.id());
        assertThat(orgEvent.status()).isEqualTo("TRIAL");

        BranchCreatedEvent branchEvent = messages.stream()
                .filter(BranchCreatedEvent.class::isInstance).map(BranchCreatedEvent.class::cast)
                .filter(e -> created.id().equals(e.organizationId()))
                .findFirst().orElseThrow();
        assertThat(branchEvent.branchId()).isNotNull();
        assertThat(branchEvent.name()).isEqualTo("Main");
        assertThat(branchEvent.eventVersion()).isEqualTo(1);
    }

    @Test
    void statusTransitionEmitsUpdateAndReflects() {
        OrganizationResponse created = asPlatformPost("/api/platform/organizations")
                .body(new CreateOrganizationRequest("activate-me", "Activate Me", "UTC", null))
                .retrieve().body(OrganizationResponse.class);

        OrganizationResponse activated = rest().patch()
                .uri("/api/platform/organizations/" + created.id() + "/status")
                .header(SecurityHeaders.USER_ROLE, PlatformRole.PLATFORM_ADMIN)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"status\":\"ACTIVE\"}")
                .retrieve().body(OrganizationResponse.class);
        assertThat(activated.status()).isEqualTo("ACTIVE");
    }

    // ------------------------------------------------------- transactional outbox (Phase 12)

    @Test
    void aRolledBackProvisioningLeavesNoOutboxRowSoNothingIsPublished() {
        var event = new OrganizationCreatedEvent(999999L, "phantom-org", "Phantom Org", "UTC", "ACTIVE");

        // The outbox append shares the provisioning transaction: a rollback discards it, so no phantom
        // organization.created ever reaches the registry.
        assertThatThrownBy(() -> new org.springframework.transaction.support.TransactionTemplate(txManager)
                .executeWithoutResult(status -> {
                    outboxPublisher.publish(EventChannels.RK_ORGANIZATION_CREATED, event);
                    throw new IllegalStateException("provisioning fails after the outbox append");
                })).isInstanceOf(IllegalStateException.class);

        Integer rows = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM outbox_events WHERE event_id = ?", Integer.class, event.eventId());
        assertThat(rows).isZero();
    }

    @Test
    void aCommittedRegistryEventIsDeliveredDurablyByTheRepublisher() {
        var event = new OrganizationCreatedEvent(888888L, "outbox-durability", "Durability Org", "UTC", "ACTIVE");

        // Commit writes only the DB (no broker handle) — durable regardless of broker state. The
        // republisher delivers it and marks the row SENT only once the broker confirms receipt.
        new org.springframework.transaction.support.TransactionTemplate(txManager)
                .executeWithoutResult(status -> outboxPublisher.publish(EventChannels.RK_ORGANIZATION_CREATED, event));

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM outbox_events WHERE event_id = ?", String.class, event.eventId()))
                .isEqualTo("SENT"));

        drainTap(); // consume the delivered event so it does not pollute the registry tap for other tests
    }



    // ------------------------------------------------------- usage & entitlements (Phase 18)

    private void publishEnrollment(String routingKey, com.aulara.common.event.DomainEvent event) {
        rabbitTemplate.convertAndSend(EventChannels.EXCHANGE, routingKey, event);
    }

    @Test
    void usageCountsDistinctActiveStudentsFromTheEnrollmentStream() {
        Long orgId = provisionOrg("usageco");

        // One student in two courses is one active student; a second student makes two.
        publishEnrollment(EventChannels.RK_ENROLLMENT_ACTIVATED,
                new com.aulara.common.event.EnrollmentActivatedEvent(orgId, 500L, 900L));
        publishEnrollment(EventChannels.RK_ENROLLMENT_ACTIVATED,
                new com.aulara.common.event.EnrollmentActivatedEvent(orgId, 500L, 901L));
        publishEnrollment(EventChannels.RK_ENROLLMENT_ACTIVATED,
                new com.aulara.common.event.EnrollmentActivatedEvent(orgId, 501L, 900L));

        await().atMost(java.time.Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(orgUsage.usedStudents(orgId)).isEqualTo(2));

        // Ending one of the two courses for student 500 leaves them active via the other — still 2.
        publishEnrollment(EventChannels.RK_ENROLLMENT_ENDED,
                new com.aulara.common.event.EnrollmentEndedEvent(orgId, 500L, 900L));
        await().pollDelay(java.time.Duration.ofSeconds(1)).atMost(java.time.Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(orgUsage.usedStudents(orgId)).isEqualTo(2));

        // Ending their last course drops them; now only student 501 remains.
        publishEnrollment(EventChannels.RK_ENROLLMENT_ENDED,
                new com.aulara.common.event.EnrollmentEndedEvent(orgId, 500L, 901L));
        await().atMost(java.time.Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(orgUsage.usedStudents(orgId)).isEqualTo(1));
    }

    @Test
    void aStudentInTwoGroupsOfOneCourseIsDroppedOnlyWhenTheLastGroupEnds() {
        // M9: since the Course -> Group split a student can be in several groups of ONE course, so two
        // ACTIVE enrollments emit two EnrollmentActivated(org, student, course) events that collapse to a
        // single usage-mirror row. Ending one group must NOT drop them while a sibling group is active.
        Long orgId = provisionOrg("multigroupco");

        publishEnrollment(EventChannels.RK_ENROLLMENT_ACTIVATED,
                new com.aulara.common.event.EnrollmentActivatedEvent(orgId, 700L, 900L)); // group A
        publishEnrollment(EventChannels.RK_ENROLLMENT_ACTIVATED,
                new com.aulara.common.event.EnrollmentActivatedEvent(orgId, 700L, 900L)); // group B (same course)
        await().atMost(java.time.Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(orgUsage.usedStudents(orgId)).isEqualTo(1));

        // End group A — still active via group B, so still counted.
        publishEnrollment(EventChannels.RK_ENROLLMENT_ENDED,
                new com.aulara.common.event.EnrollmentEndedEvent(orgId, 700L, 900L));
        await().pollDelay(java.time.Duration.ofSeconds(1)).atMost(java.time.Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(orgUsage.usedStudents(orgId)).isEqualTo(1));

        // End group B (the last) — now dropped.
        publishEnrollment(EventChannels.RK_ENROLLMENT_ENDED,
                new com.aulara.common.event.EnrollmentEndedEvent(orgId, 700L, 900L));
        await().atMost(java.time.Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(orgUsage.usedStudents(orgId)).isEqualTo(0));
    }

    @Test
    void theOwnerSeesUsedAndAllowedStudents() {
        Long orgId = provisionOrg("usageviewco");
        publishEnrollment(EventChannels.RK_ENROLLMENT_ACTIVATED,
                new com.aulara.common.event.EnrollmentActivatedEvent(orgId, 600L, 900L));
        await().atMost(java.time.Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(orgUsage.usedStudents(orgId)).isEqualTo(1));

        // The default band's cap is exposed alongside usage (SMALL = 50 in the seeded bands).
        String usage = tenantGet("/api/organization/usage", "ORG_ADMIN", orgId);
        assertThat(usage).contains("\"studentsUsed\":1").contains("\"studentsAllowed\":50");
    }

    @Test
    void reconciliationHealsDriftToTheAuthoritativeCount() {
        Long orgId = provisionOrg("driftco");

        // Simulate a counter that drifted (a lost publish-in-path event) — it reads 7.
        orgUsage.reconcile(orgId, 7);
        assertThat(orgUsage.usedStudents(orgId)).isEqualTo(7);

        // Reconciliation against course-service's authoritative count (5 here) heals it and logs the
        // -2 delta. (The nightly job supplies this count over HTTP; the heal itself is tested directly.)
        orgUsage.reconcile(orgId, 5);
        assertThat(orgUsage.usedStudents(orgId)).isEqualTo(5);

        // Agreement is a no-op — no spurious writes when the counter is already correct.
        orgUsage.reconcile(orgId, 5);
        assertThat(orgUsage.usedStudents(orgId)).isEqualTo(5);
    }

    // ------------------------------------------------- commercial spine (Phase 17)

    private RestClient.RequestBodySpec asPlatform(String method, String uri) {
        RestClient.RequestBodySpec spec = switch (method) {
            case "PUT" -> rest().put().uri(uri);
            case "PATCH" -> rest().patch().uri(uri);
            default -> rest().post().uri(uri);
        };
        return spec.header(SecurityHeaders.USER_ROLE, PlatformRole.PLATFORM_ADMIN)
                .header(SecurityHeaders.USER_ID, "1")
                .contentType(MediaType.APPLICATION_JSON);
    }

    private List<Object> drainSaas() {
        List<Object> messages = new ArrayList<>();
        Object m;
        while ((m = rabbitTemplate.receiveAndConvert(RegistryTapConfig.SAAS_QUEUE, 3000)) != null) {
            messages.add(m);
            if (messages.size() > 50) {
                break;
            }
        }
        return messages;
    }

    private String platformGet(String uri) {
        return rest().get().uri(uri)
                .header(SecurityHeaders.USER_ROLE, PlatformRole.PLATFORM_ADMIN)
                .header(SecurityHeaders.USER_ID, "1")
                .retrieve().body(String.class);
    }

    private Long provisionOrg(String slug) {
        OrganizationResponse org = asPlatformPost("/api/platform/organizations")
                .body(new CreateOrganizationRequest(slug, slug + " Centre", "UTC", null))
                .retrieve().body(OrganizationResponse.class);
        return org.id();
    }

    @Test
    void orgOneIsEnrolledAsTheFirstCommercialTenantWithoutBeingTrialed() {
        // The real centre is already using the product: enrolling it must not start a trial clock or
        // change anything it experiences.
        String subscription = platformGet("/api/platform/organizations/1/subscription");
        assertThat(subscription).contains("\"status\":\"ACTIVE\"").contains("\"organizationId\":1");
        assertThat(subscription).contains("\"trialEndsAt\":null");
    }

    @Test
    void aProvisionedOrganizationStartsOnATrial() {
        Long orgId = provisionOrg("trialco");
        String subscription = platformGet("/api/platform/organizations/" + orgId + "/subscription");
        assertThat(subscription).contains("\"status\":\"TRIALING\"");
        assertThat(subscription).doesNotContain("\"trialEndsAt\":null");
    }

    @Test
    void anOperatorTakesATenantFromTrialThroughInvoicingToActiveAndBack() {
        Long orgId = provisionOrg("journeyco");

        String draft = asPlatform("POST", "/api/platform/organizations/" + orgId + "/invoices")
                .body("{\"periodStart\":\"2026-08-01\",\"periodEnd\":\"2026-08-31\",\"notes\":\"August\"}")
                .retrieve().body(String.class);
        assertThat(draft).contains("\"status\":\"DRAFT\"");
        Long invoiceId = Long.valueOf(draft.replaceAll(".*\"id\":(\\d+).*", "$1"));

        assertThat(asPlatform("POST", "/api/platform/organizations/" + orgId + "/invoices/" + invoiceId + "/issue")
                .retrieve().body(String.class)).contains("\"status\":\"ISSUED\"");
        assertThat(asPlatform("POST", "/api/platform/organizations/" + orgId + "/invoices/" + invoiceId + "/pay")
                .retrieve().body(String.class)).contains("\"status\":\"PAID\"");

        // Settling the invoice is the one place bookkeeping feeds back into access.
        assertThat(platformGet("/api/platform/organizations/" + orgId + "/subscription"))
                .contains("\"status\":\"ACTIVE\"");

        // Suspension is deliberate, and reversible with nothing to rebuild.
        assertThat(asPlatform("POST", "/api/platform/organizations/" + orgId + "/subscription/suspend")
                .body("{\"reason\":\"non-payment after follow-up\"}")
                .retrieve().body(String.class)).contains("\"status\":\"SUSPENDED\"");
        // The tenant's own status mirrors it — this is what the login gate reads.
        assertThat(platformGet("/api/platform/organizations/" + orgId)).contains("\"status\":\"SUSPENDED\"");

        assertThat(asPlatform("POST", "/api/platform/organizations/" + orgId + "/subscription/restore")
                .body("{\"reason\":\"paid\"}")
                .retrieve().body(String.class)).contains("\"status\":\"ACTIVE\"");
        assertThat(platformGet("/api/platform/organizations/" + orgId)).contains("\"status\":\"ACTIVE\"");
    }

    @Test
    void theInvoiceStateMachineRefusesImpossibleTransitions() {
        Long orgId = provisionOrg("invoiceco");
        String draft = asPlatform("POST", "/api/platform/organizations/" + orgId + "/invoices")
                .body("{\"periodStart\":\"2026-08-01\",\"periodEnd\":\"2026-08-31\"}")
                .retrieve().body(String.class);
        Long invoiceId = Long.valueOf(draft.replaceAll(".*\"id\":(\\d+).*", "$1"));

        // A draft has not been sent to anyone, so it cannot have been paid.
        HttpStatusCode payDraft = asPlatform("POST", "/api/platform/organizations/" + orgId + "/invoices/" + invoiceId + "/pay")
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(payDraft).isEqualTo(HttpStatus.CONFLICT);

        // Voiding always demands a reason.
        HttpStatusCode voidNoReason = asPlatform("POST", "/api/platform/organizations/" + orgId + "/invoices/" + invoiceId + "/void")
                .body("{\"reason\":\"\"}")
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(voidNoReason).isEqualTo(HttpStatus.BAD_REQUEST);

        asPlatform("POST", "/api/platform/organizations/" + orgId + "/invoices/" + invoiceId + "/issue")
                .retrieve().toBodilessEntity();
        asPlatform("POST", "/api/platform/organizations/" + orgId + "/invoices/" + invoiceId + "/pay")
                .retrieve().toBodilessEntity();

        // A settled invoice is reversed with a credit note, never edited away.
        HttpStatusCode voidPaid = asPlatform("POST", "/api/platform/organizations/" + orgId + "/invoices/" + invoiceId + "/void")
                .body("{\"reason\":\"changed my mind\"}")
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(voidPaid).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void theTrialSweepLapsesOnlyExpiredTrialsAndNeverSuspends() {
        Long lapsing = provisionOrg("lapsingco");
        Long healthy = provisionOrg("healthyco");

        // Age one trial into the past; leave the other's alone.
        jdbcTemplate.update("UPDATE saas_subscriptions SET trial_ends_at = ? WHERE organization_id = ?",
                java.sql.Date.valueOf(java.time.LocalDate.now().minusDays(1)), lapsing);

        int moved = trialExpiryJob.run(java.time.LocalDate.now());
        assertThat(moved).isEqualTo(1);

        assertThat(platformGet("/api/platform/organizations/" + lapsing + "/subscription"))
                .contains("\"status\":\"PAST_DUE\"");
        assertThat(platformGet("/api/platform/organizations/" + healthy + "/subscription"))
                .contains("\"status\":\"TRIALING\"");

        // A lapsed trial is a billing signal, not a lockout: the centre still gets in tomorrow.
        assertThat(platformGet("/api/platform/organizations/" + lapsing))
                .contains("\"status\":\"PAST_DUE\"").doesNotContain("SUSPENDED");

        // Re-running the sweep is a no-op — those rows have left TRIALING.
        assertThat(trialExpiryJob.run(java.time.LocalDate.now())).isZero();
    }

    // ------------------------------------------------- dynamic plan catalog (Phase F)

    @Test
    void platformListsThePlanCatalogWithBands() {
        String catalog = platformGet("/api/platform/plans");
        assertThat(catalog).contains("\"code\":\"CORE\"")
                .contains("\"code\":\"SMALL\"").contains("\"code\":\"MEDIUM\"").contains("\"code\":\"LARGE\"");
        // SMALL is the seeded trial default.
        assertThat(catalog).contains("\"isDefault\":true");
    }

    @Test
    void operatorCreatesABandAndTheChangeIsAudited() {
        String created = asPlatform("POST", "/api/platform/plans/1/bands")
                .body("{\"code\":\"STARTER\",\"maxActiveStudents\":25,\"monthlyPrice\":0,\"annualPrice\":0,\"currency\":\"DZD\"}")
                .retrieve().body(String.class);
        assertThat(created).contains("\"code\":\"STARTER\"").contains("\"maxActiveStudents\":25")
                .contains("\"active\":true").contains("\"isDefault\":false");
        Long bandId = Long.valueOf(created.replaceAll(".*\"id\":(\\d+).*", "$1"));

        assertThat(platformGet("/api/platform/plans")).contains("\"code\":\"STARTER\"");
        Integer audits = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM plan_band_changes WHERE band_id = ? AND field = 'created'",
                Integer.class, bandId);
        assertThat(audits).isEqualTo(1);
    }

    @Test
    void aDuplicateBandCodeOnAPlanIsConflict() {
        HttpStatusCode status = asPlatform("POST", "/api/platform/plans/1/bands")
                .body("{\"code\":\"SMALL\",\"maxActiveStudents\":10,\"monthlyPrice\":0,\"annualPrice\":0,\"currency\":\"DZD\"}")
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(status).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void aCapChangeReFansOutTheNewAllowanceToSubscribers() {
        Long orgId = provisionOrg("capfanco");
        // Isolate the org on a fresh band so only it is re-fanned when the cap moves.
        String created = asPlatform("POST", "/api/platform/plans/1/bands")
                .body("{\"code\":\"CAPF\",\"maxActiveStudents\":80,\"monthlyPrice\":0,\"annualPrice\":0,\"currency\":\"DZD\",\"sortOrder\":9}")
                .retrieve().body(String.class);
        Long bandId = Long.valueOf(created.replaceAll(".*\"id\":(\\d+).*", "$1"));
        asPlatform("PUT", "/api/platform/organizations/" + orgId + "/subscription/band")
                .body("{\"bandCode\":\"CAPF\"}").retrieve().toBodilessEntity();

        drainSaas(); // clear the provisioning event so we observe only the cap re-fanout

        asPlatform("PATCH", "/api/platform/plans/bands/" + bandId)
                .body("{\"maxActiveStudents\":150}").retrieve().toBodilessEntity();

        List<Object> seen = new ArrayList<>();
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            seen.addAll(drainSaas());
            assertThat(seen).anySatisfy(m -> {
                assertThat(m).isInstanceOf(com.aulara.common.event.SaasSubscriptionChangedEvent.class);
                var e = (com.aulara.common.event.SaasSubscriptionChangedEvent) m;
                assertThat(e.organizationId()).isEqualTo(orgId);
                assertThat(e.maxActiveStudents()).isEqualTo(150);
            });
        });
    }

    @Test
    void aPriceChangeDoesNotRepriceAnAlreadyDraftedInvoice() {
        Long orgId = provisionOrg("priceco");
        // Move the org to a fresh band with a known price and draft an invoice at that price.
        String created = asPlatform("POST", "/api/platform/plans/1/bands")
                .body("{\"code\":\"PRICED\",\"maxActiveStudents\":40,\"monthlyPrice\":1000.00,\"annualPrice\":10000.00,\"currency\":\"DZD\"}")
                .retrieve().body(String.class);
        Long bandId = Long.valueOf(created.replaceAll(".*\"id\":(\\d+).*", "$1"));
        asPlatform("PUT", "/api/platform/organizations/" + orgId + "/subscription/band")
                .body("{\"bandCode\":\"PRICED\"}").retrieve().toBodilessEntity();

        // Default cadence is ANNUAL, so the invoice snapshots the annual price.
        String invoice = asPlatform("POST", "/api/platform/organizations/" + orgId + "/invoices")
                .body("{\"periodStart\":\"2027-01-01\",\"periodEnd\":\"2027-12-31\"}")
                .retrieve().body(String.class);
        assertThat(invoice).contains("\"amount\":10000.00");

        // Raise the price; the already-drafted invoice keeps its snapshot amount.
        asPlatform("PATCH", "/api/platform/plans/bands/" + bandId)
                .body("{\"annualPrice\":15000.00}").retrieve().toBodilessEntity();
        Long invoiceId = Long.valueOf(invoice.replaceAll(".*\"id\":(\\d+).*", "$1"));
        String reread = platformGet("/api/platform/organizations/" + orgId + "/invoices");
        assertThat(reread).contains("\"id\":" + invoiceId).contains("\"amount\":10000.00");
    }

    @Test
    void aBandWithLiveSubscribersCannotBeRetiredButAnUnusedOneCan() {
        Long orgId = provisionOrg("retireco");
        String busy = asPlatform("POST", "/api/platform/plans/1/bands")
                .body("{\"code\":\"BUSY\",\"maxActiveStudents\":40,\"monthlyPrice\":0,\"annualPrice\":0,\"currency\":\"DZD\"}")
                .retrieve().body(String.class);
        Long busyId = Long.valueOf(busy.replaceAll(".*\"id\":(\\d+).*", "$1"));
        asPlatform("PUT", "/api/platform/organizations/" + orgId + "/subscription/band")
                .body("{\"bandCode\":\"BUSY\"}").retrieve().toBodilessEntity();

        HttpStatusCode retireBusy = asPlatform("POST", "/api/platform/plans/bands/" + busyId + "/retire")
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(retireBusy).isEqualTo(HttpStatus.CONFLICT);

        String unused = asPlatform("POST", "/api/platform/plans/1/bands")
                .body("{\"code\":\"RETIREME\",\"maxActiveStudents\":10,\"monthlyPrice\":0,\"annualPrice\":0,\"currency\":\"DZD\"}")
                .retrieve().body(String.class);
        Long unusedId = Long.valueOf(unused.replaceAll(".*\"id\":(\\d+).*", "$1"));
        assertThat(asPlatform("POST", "/api/platform/plans/bands/" + unusedId + "/retire")
                .retrieve().body(String.class)).contains("\"active\":false");
    }

    @Test
    void theDefaultBandDrivesProvisioningAndCanBeReassigned() {
        String created = asPlatform("POST", "/api/platform/plans/1/bands")
                .body("{\"code\":\"DEFT\",\"maxActiveStudents\":30,\"monthlyPrice\":0,\"annualPrice\":0,\"currency\":\"DZD\"}")
                .retrieve().body(String.class);
        Long deftId = Long.valueOf(created.replaceAll(".*\"id\":(\\d+).*", "$1"));

        assertThat(asPlatform("POST", "/api/platform/plans/bands/" + deftId + "/default")
                .retrieve().body(String.class)).contains("\"code\":\"DEFT\"").contains("\"isDefault\":true");

        // A newly provisioned centre now lands on DEFT (cap 30) — the default really drives provisioning.
        Long orgId = provisionOrg("defaultdriveco");
        assertThat(tenantGet("/api/organization/usage", "ORG_ADMIN", orgId)).contains("\"studentsAllowed\":30");

        // Restore SMALL as the default so the rest of the suite keeps its expected 50 allowance.
        Long smallId = jdbcTemplate.queryForObject("SELECT id FROM plan_bands WHERE code = 'SMALL'", Long.class);
        asPlatform("POST", "/api/platform/plans/bands/" + smallId + "/default").retrieve().toBodilessEntity();
    }

    @Test
    @Tag("tenant-isolation")
    void aTenantTokenCannotManagePlans() {
        HttpStatusCode status = rest().post().uri("/api/platform/plans/1/bands")
                .header(SecurityHeaders.USER_ROLE, "ORG_ADMIN").header(SecurityHeaders.USER_ID, "5")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"code\":\"SNEAKY\",\"maxActiveStudents\":10,\"monthlyPrice\":0,\"annualPrice\":0,\"currency\":\"DZD\"}")
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(status).isEqualTo(HttpStatus.FORBIDDEN);
    }

    // ---------------------------------------- annual interval + renewal invoicing (Phase G)

    @Test
    void invoicePriceFollowsTheBillingInterval() {
        Long orgId = provisionOrg("intervalco");
        asPlatform("POST", "/api/platform/plans/1/bands")
                .body("{\"code\":\"IVAL\",\"maxActiveStudents\":40,\"monthlyPrice\":1000.00,\"annualPrice\":10000.00,\"currency\":\"DZD\"}")
                .retrieve().toBodilessEntity();
        asPlatform("PUT", "/api/platform/organizations/" + orgId + "/subscription/band")
                .body("{\"bandCode\":\"IVAL\"}").retrieve().toBodilessEntity();

        // Default cadence is ANNUAL -> annual price.
        String annual = asPlatform("POST", "/api/platform/organizations/" + orgId + "/invoices")
                .body("{\"periodStart\":\"2027-01-01\",\"periodEnd\":\"2027-12-31\"}")
                .retrieve().body(String.class);
        assertThat(annual).contains("\"amount\":10000.00");

        // Switch to MONTHLY -> the next draft snapshots the monthly price.
        assertThat(asPlatform("PUT", "/api/platform/organizations/" + orgId + "/subscription/interval")
                .body("{\"interval\":\"MONTHLY\"}").retrieve().body(String.class))
                .contains("\"billingInterval\":\"MONTHLY\"");
        String monthly = asPlatform("POST", "/api/platform/organizations/" + orgId + "/invoices")
                .body("{\"periodStart\":\"2027-02-01\",\"periodEnd\":\"2027-02-28\"}")
                .retrieve().body(String.class);
        assertThat(monthly).contains("\"amount\":1000.00");
    }

    @Test
    void payingAnInvoiceRollsTheTermForwardAndActivates() {
        Long orgId = provisionOrg("rollco");
        String draft = asPlatform("POST", "/api/platform/organizations/" + orgId + "/invoices")
                .body("{\"periodStart\":\"2027-01-01\",\"periodEnd\":\"2027-12-31\"}")
                .retrieve().body(String.class);
        Long invoiceId = Long.valueOf(draft.replaceAll(".*\"id\":(\\d+).*", "$1"));
        asPlatform("POST", "/api/platform/organizations/" + orgId + "/invoices/" + invoiceId + "/issue")
                .retrieve().toBodilessEntity();
        asPlatform("POST", "/api/platform/organizations/" + orgId + "/invoices/" + invoiceId + "/pay")
                .retrieve().toBodilessEntity();

        // ACTIVE, and the subscription's term now mirrors the paid invoice.
        String sub = platformGet("/api/platform/organizations/" + orgId + "/subscription");
        assertThat(sub).contains("\"status\":\"ACTIVE\"")
                .contains("\"periodStart\":\"2027-01-01\"").contains("\"periodEnd\":\"2027-12-31\"");
    }

    @Test
    void theRenewalJobAutoDraftsAndIssuesTheNextTermExactlyOnce() {
        Long orgId = provisionOrg("renewco");
        // Activate with a term ending soon so it falls inside the renewal lead window.
        String draft = asPlatform("POST", "/api/platform/organizations/" + orgId + "/invoices")
                .body("{\"periodStart\":\"2026-09-01\",\"periodEnd\":\"2026-09-30\"}")
                .retrieve().body(String.class);
        Long invoiceId = Long.valueOf(draft.replaceAll(".*\"id\":(\\d+).*", "$1"));
        asPlatform("POST", "/api/platform/organizations/" + orgId + "/invoices/" + invoiceId + "/issue")
                .retrieve().toBodilessEntity();
        asPlatform("POST", "/api/platform/organizations/" + orgId + "/invoices/" + invoiceId + "/pay")
                .retrieve().toBodilessEntity();

        java.time.LocalDate today = java.time.LocalDate.of(2026, 9, 20); // within 14-day lead of 2026-09-30
        assertThat(renewalInvoiceJob.run(today)).isGreaterThanOrEqualTo(1);

        // A renewal invoice for the next term [2026-10-01 .. +1yr] was drafted AND issued.
        Integer issued = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM invoices WHERE organization_id = ? AND period_start = ? AND status = 'ISSUED'",
                Integer.class, orgId, java.sql.Date.valueOf(java.time.LocalDate.of(2026, 10, 1)));
        assertThat(issued).isEqualTo(1);

        // Re-running is a no-op for this tenant — the next term already has its invoice.
        Integer before = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM invoices WHERE organization_id = ?", Integer.class, orgId);
        renewalInvoiceJob.run(today);
        Integer after = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM invoices WHERE organization_id = ?", Integer.class, orgId);
        assertThat(after).isEqualTo(before);
    }

    @Test
    void orgOneGainsAnExplicitTermEndFromTheMigration() {
        // The seeded ACTIVE tenant now has an annual cadence and an explicit term end — zero behaviour change.
        String sub = platformGet("/api/platform/organizations/1/subscription");
        assertThat(sub).contains("\"status\":\"ACTIVE\"")
                .contains("\"billingInterval\":\"ANNUAL\"")
                .doesNotContain("\"periodEnd\":null");
    }

    // ---------------------------------------------------- auto-lock / dunning (Phase H)

    @Test
    void theDunningJobLocksAnOverdueActiveTenantAndPropagatesTheStatus() {
        Long orgId = provisionOrg("dunnedco");
        // Activate the tenant on a term that has already ended.
        String draft = asPlatform("POST", "/api/platform/organizations/" + orgId + "/invoices")
                .body("{\"periodStart\":\"2026-07-01\",\"periodEnd\":\"2026-07-31\"}")
                .retrieve().body(String.class);
        Long invoiceId = Long.valueOf(draft.replaceAll(".*\"id\":(\\d+).*", "$1"));
        asPlatform("POST", "/api/platform/organizations/" + orgId + "/invoices/" + invoiceId + "/issue")
                .retrieve().toBodilessEntity();
        asPlatform("POST", "/api/platform/organizations/" + orgId + "/invoices/" + invoiceId + "/pay")
                .retrieve().toBodilessEntity();
        assertThat(platformGet("/api/platform/organizations/" + orgId + "/subscription"))
                .contains("\"status\":\"ACTIVE\"");

        drainTap(); // clear registry noise so we can observe the dunning propagation

        // Term ended 2026-07-31; a sweep past it (grace 0) moves the tenant to PAST_DUE.
        assertThat(dunningJob.run(java.time.LocalDate.of(2026, 8, 15))).isGreaterThanOrEqualTo(1);

        // Commercial state and the mirrored org status are both PAST_DUE (data untouched).
        assertThat(platformGet("/api/platform/organizations/" + orgId + "/subscription"))
                .contains("\"status\":\"PAST_DUE\"");
        assertThat(platformGet("/api/platform/organizations/" + orgId)).contains("\"status\":\"PAST_DUE\"");

        // The lock was propagated to the registry replicas — this is exactly what the login gate reads.
        List<Object> seen = new ArrayList<>();
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            seen.addAll(drainTap());
            assertThat(seen).anySatisfy(m -> {
                assertThat(m).isInstanceOf(com.aulara.common.event.OrganizationUpdatedEvent.class);
                var e = (com.aulara.common.event.OrganizationUpdatedEvent) m;
                assertThat(e.organizationId()).isEqualTo(orgId);
                assertThat(e.status()).isEqualTo("PAST_DUE");
            });
        });
    }

    @Test
    void payingReactivatesALockedTenant() {
        Long orgId = provisionOrg("reactivateco");
        // Lock it: activate on a past term, then dun.
        String d1 = asPlatform("POST", "/api/platform/organizations/" + orgId + "/invoices")
                .body("{\"periodStart\":\"2026-06-01\",\"periodEnd\":\"2026-06-30\"}")
                .retrieve().body(String.class);
        Long i1 = Long.valueOf(d1.replaceAll(".*\"id\":(\\d+).*", "$1"));
        asPlatform("POST", "/api/platform/organizations/" + orgId + "/invoices/" + i1 + "/issue")
                .retrieve().toBodilessEntity();
        asPlatform("POST", "/api/platform/organizations/" + orgId + "/invoices/" + i1 + "/pay")
                .retrieve().toBodilessEntity();
        dunningJob.run(java.time.LocalDate.of(2026, 8, 15));
        assertThat(platformGet("/api/platform/organizations/" + orgId + "/subscription"))
                .contains("\"status\":\"PAST_DUE\"");

        // Settling a fresh invoice reactivates the tenant instantly (PAST_DUE -> ACTIVE, term rolled).
        String d2 = asPlatform("POST", "/api/platform/organizations/" + orgId + "/invoices")
                .body("{\"periodStart\":\"2026-08-01\",\"periodEnd\":\"2027-07-31\"}")
                .retrieve().body(String.class);
        Long i2 = Long.valueOf(d2.replaceAll(".*\"id\":(\\d+).*", "$1"));
        asPlatform("POST", "/api/platform/organizations/" + orgId + "/invoices/" + i2 + "/issue")
                .retrieve().toBodilessEntity();
        asPlatform("POST", "/api/platform/organizations/" + orgId + "/invoices/" + i2 + "/pay")
                .retrieve().toBodilessEntity();
        assertThat(platformGet("/api/platform/organizations/" + orgId + "/subscription"))
                .contains("\"status\":\"ACTIVE\"");
        assertThat(platformGet("/api/platform/organizations/" + orgId)).contains("\"status\":\"ACTIVE\"");
    }

    @Test
    void theTrialReminderJobEmitsAThresholdOnce() {
        Long orgId = provisionOrg("remindco"); // trial ends in 30 days by default
        Long subId = jdbcTemplate.queryForObject(
                "SELECT id FROM saas_subscriptions WHERE organization_id = ?", Long.class, orgId);

        drainSaas();
        // A run 7 days before the trial ends fires the T-7 reminder.
        java.time.LocalDate sevenBefore = java.time.LocalDate.now().plusDays(23);
        assertThat(trialReminderJob.run(sevenBefore)).isGreaterThanOrEqualTo(1);

        // It was recorded (idempotency ledger) and published to the owner audience as TRIAL_ENDING.
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM saas_trial_reminders WHERE subscription_id = ? AND threshold_days = 7",
                Integer.class, subId)).isEqualTo(1);

        List<Object> seen = new ArrayList<>();
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            seen.addAll(drainSaas());
            assertThat(seen).anySatisfy(m -> {
                assertThat(m).isInstanceOf(com.aulara.common.event.SaasBillingReminderEvent.class);
                var e = (com.aulara.common.event.SaasBillingReminderEvent) m;
                assertThat(e.organizationId()).isEqualTo(orgId);
                assertThat(e.kind()).isEqualTo("TRIAL_ENDING");
                assertThat(e.daysRemaining()).isEqualTo(7);
            });
        });

        // Re-running the same day adds nothing — each threshold fires once.
        trialReminderJob.run(sevenBefore);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM saas_trial_reminders WHERE subscription_id = ? AND threshold_days = 7",
                Integer.class, subId)).isEqualTo(1);
    }


    // ---------------------------------------------------- pricing & plans APIs (Phase I)

    @Test
    void publicPricingListsActiveBandsAnonymously() {
        // Create then retire a band; the public catalog shows active bands and hides the retired one.
        String created = asPlatform("POST", "/api/platform/plans/1/bands")
                .body("{\"code\":\"PUBHIDE\",\"maxActiveStudents\":15,\"monthlyPrice\":0,\"annualPrice\":0,\"currency\":\"DZD\"}")
                .retrieve().body(String.class);
        Long bandId = Long.valueOf(created.replaceAll(".*\"id\":(\\d+).*", "$1"));
        asPlatform("POST", "/api/platform/plans/bands/" + bandId + "/retire").retrieve().toBodilessEntity();

        // No auth headers — the pricing page is a public surface.
        String pricing = rest().get().uri("/api/public/pricing").retrieve().body(String.class);
        assertThat(pricing).contains("\"code\":\"SMALL\"").contains("\"code\":\"MEDIUM\"").contains("\"code\":\"LARGE\"");
        assertThat(pricing).doesNotContain("PUBHIDE");    // a retired band is withheld
        assertThat(pricing).doesNotContain("\"planId\""); // no internal ids on the public surface
    }

    @Test
    void tenantPlansShowsCurrentBandUsageAndTheUpgradeMenu() {
        Long orgId = provisionOrg("plansco"); // lands on SMALL (cap 50)
        String plans = tenantGet("/api/organization/plans", "ORG_ADMIN", orgId);
        assertThat(plans).contains("\"currentBandCode\":\"SMALL\"")
                .contains("\"studentsAllowed\":50")
                .contains("\"studentsUsed\":0")
                .contains("\"code\":\"MEDIUM\"").contains("\"code\":\"LARGE\""); // the menu to upgrade into
    }

    @Test
    void staffCannotSeeTenantPlans() {
        Long orgId = provisionOrg("plansstaffco");
        HttpStatusCode status = rest().get().uri("/api/organization/plans")
                .header(SecurityHeaders.USER_ROLE, "STAFF").header(SecurityHeaders.USER_ID, "5")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(status).isEqualTo(HttpStatus.FORBIDDEN);
    }

    // ---------------------------------------------------- special offers (Phase J)

    private Long onBandWithPrices(String slug, String bandCode) {
        Long orgId = provisionOrg(slug);
        asPlatform("POST", "/api/platform/plans/1/bands")
                .body("{\"code\":\"" + bandCode + "\",\"maxActiveStudents\":40,\"monthlyPrice\":1000.00,"
                        + "\"annualPrice\":10000.00,\"currency\":\"DZD\"}")
                .retrieve().toBodilessEntity();
        asPlatform("PUT", "/api/platform/organizations/" + orgId + "/subscription/band")
                .body("{\"bandCode\":\"" + bandCode + "\"}").retrieve().toBodilessEntity();
        return orgId;
    }

    @Test
    void aPercentageDiscountIsAppliedAndRecorded() {
        Long orgId = onBandWithPrices("discountco", "DISC");
        // Annual list 10000, 20% off -> net 8000, with the full breakdown recorded on the invoice.
        String invoice = asPlatform("POST", "/api/platform/organizations/" + orgId + "/invoices")
                .body("{\"periodStart\":\"2027-01-01\",\"periodEnd\":\"2027-12-31\","
                        + "\"discountPercent\":20,\"discountReason\":\"design partner\"}")
                .retrieve().body(String.class);
        assertThat(invoice).contains("\"listAmount\":10000.00")
                .contains("\"discountAmount\":2000.00")
                .contains("\"amount\":8000.00")
                .contains("\"discountReason\":\"design partner\"");
    }

    @Test
    void aDiscountWithoutAReasonIsRejected() {
        Long orgId = onBandWithPrices("discnoreasonco", "DISCNR");
        HttpStatusCode status = asPlatform("POST", "/api/platform/organizations/" + orgId + "/invoices")
                .body("{\"periodStart\":\"2027-01-01\",\"periodEnd\":\"2027-12-31\",\"discountPercent\":20}")
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(status).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void anIntroPriceIsUsedWhileInForceThenReverts() {
        Long orgId = onBandWithPrices("introco", "INTRO");

        // Intro price in force -> invoicing uses it, not the band price.
        String future = java.time.LocalDate.now().plusDays(30).toString();
        asPlatform("POST", "/api/platform/organizations/" + orgId + "/subscription/intro-price")
                .body("{\"price\":500.00,\"until\":\"" + future + "\",\"reason\":\"launch offer\"}")
                .retrieve().toBodilessEntity();
        assertThat(asPlatform("POST", "/api/platform/organizations/" + orgId + "/invoices")
                .body("{\"periodStart\":\"2027-01-01\",\"periodEnd\":\"2027-12-31\"}")
                .retrieve().body(String.class))
                .contains("\"listAmount\":500.00").contains("\"amount\":500.00");

        // Expired intro -> reverts to the band's annual price.
        String past = java.time.LocalDate.now().minusDays(1).toString();
        asPlatform("POST", "/api/platform/organizations/" + orgId + "/subscription/intro-price")
                .body("{\"price\":500.00,\"until\":\"" + past + "\",\"reason\":\"offer ended\"}")
                .retrieve().toBodilessEntity();
        assertThat(asPlatform("POST", "/api/platform/organizations/" + orgId + "/invoices")
                .body("{\"periodStart\":\"2028-01-01\",\"periodEnd\":\"2028-12-31\"}")
                .retrieve().body(String.class))
                .contains("\"amount\":10000.00");
    }

    @Test
    void anIntroPriceRequiresAReason() {
        Long orgId = provisionOrg("introreasonco");
        HttpStatusCode status = asPlatform("POST", "/api/platform/organizations/" + orgId + "/subscription/intro-price")
                .body("{\"price\":500.00,\"until\":\"2027-01-01\",\"reason\":\"\"}")
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(status).isEqualTo(HttpStatus.BAD_REQUEST);
    }


    // ------------------------------------------- tenant organization surface (Phase 17)

    private RestClient.RequestBodySpec asTenant(String method, String uri, String role, long orgId) {
        RestClient.RequestBodySpec spec = switch (method) {
            case "PATCH" -> rest().patch().uri(uri);
            case "PUT" -> rest().put().uri(uri);
            default -> rest().post().uri(uri);
        };
        return spec.header(SecurityHeaders.USER_ROLE, role)
                .header(SecurityHeaders.USER_ID, "5")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .contentType(MediaType.APPLICATION_JSON);
    }

    private String tenantGet(String uri, String role, long orgId) {
        return rest().get().uri(uri)
                .header(SecurityHeaders.USER_ROLE, role)
                .header(SecurityHeaders.USER_ID, "5")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .retrieve().body(String.class);
    }

    @Test
    void anOrgAdminManagesTheirOwnBranchesButStaffCannot() {
        Long orgId = provisionOrg("branchco");

        // Scenario I finally has an endpoint: an admin adds a branch to their own centre.
        String created = asTenant("POST", "/api/organization/branches", "ORG_ADMIN", orgId)
                .body("{\"name\":\"Downtown\",\"address\":\"10 Main St\"}")
                .retrieve().body(String.class);
        assertThat(created).contains("\"name\":\"Downtown\"").contains("\"active\":true");

        assertThat(tenantGet("/api/organization/branches", "ORG_ADMIN", orgId))
                .contains("Downtown").contains("Main"); // the default branch plus the new one

        // Staff run the school day; they do not reshape the organization.
        HttpStatusCode staffAttempt = asTenant("POST", "/api/organization/branches", "STAFF", orgId)
                .body("{\"name\":\"Unauthorized\"}")
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(staffAttempt).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void aTenantCannotReachAnotherCentresBranches() {
        Long orgA = provisionOrg("orgaco");
        String createdA = asTenant("POST", "/api/organization/branches", "ORG_ADMIN", orgA)
                .body("{\"name\":\"Only In A\"}")
                .retrieve().body(String.class);

        // Org B's admin, scoped by their own X-Org-Id, sees only their own centre — never org A's.
        Long orgB = provisionOrg("orgbco");
        assertThat(tenantGet("/api/organization/branches", "ORG_ADMIN", orgB)).doesNotContain("Only In A");
    }

    @Test
    void aTimezoneChangeIsAcceptedAndTheOwnerSeesTheirSubscription() {
        Long orgId = provisionOrg("settingsco");

        assertThat(asTenant("PATCH", "/api/organization", "ORG_ADMIN", orgId)
                .body("{\"timezone\":\"Africa/Casablanca\"}")
                .retrieve().body(String.class)).contains("Africa/Casablanca");

        // Only the owner sees the bill.
        assertThat(tenantGet("/api/organization/subscription", "OWNER", orgId)).contains("\"status\":\"TRIALING\"");
        HttpStatusCode adminAttempt = rest().get().uri("/api/organization/subscription")
                .header(SecurityHeaders.USER_ROLE, "ORG_ADMIN").header(SecurityHeaders.USER_ID, "5")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(adminAttempt).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    @Tag("tenant-isolation")
    void theOwnerSeesTheirIssuedInvoicesNeverDraftsNeverAnotherSchoolsAndNobodyElseSeesThem() {
        Long mine = provisionOrg("invoice-view-a");
        Long theirs = provisionOrg("invoice-view-b");

        // The operator's working draft: not the owner's business yet.
        asPlatform("POST", "/api/platform/organizations/" + mine + "/invoices")
                .body("{\"periodStart\":\"2026-01-01\",\"periodEnd\":\"2026-12-31\",\"notes\":\"working draft\"}")
                .retrieve().body(String.class);
        // An issued invoice is the owner's: it exists for them from the moment it is issued.
        String issuedJson = asPlatform("POST", "/api/platform/organizations/" + mine + "/invoices")
                .body("{\"periodStart\":\"2027-01-01\",\"periodEnd\":\"2027-12-31\",\"notes\":\"year two\"}")
                .retrieve().body(String.class);
        Long issuedId = Long.valueOf(issuedJson.replaceAll(".*\"id\":(\\d+).*", "$1"));
        asPlatform("POST", "/api/platform/organizations/" + mine + "/invoices/" + issuedId + "/issue")
                .retrieve().body(String.class);
        // Another school's issued invoice must never appear.
        String otherJson = asPlatform("POST", "/api/platform/organizations/" + theirs + "/invoices")
                .body("{\"periodStart\":\"2027-01-01\",\"periodEnd\":\"2027-12-31\",\"notes\":\"someone else\"}")
                .retrieve().body(String.class);
        Long otherId = Long.valueOf(otherJson.replaceAll(".*\"id\":(\\d+).*", "$1"));
        asPlatform("POST", "/api/platform/organizations/" + theirs + "/invoices/" + otherId + "/issue")
                .retrieve().body(String.class);

        String seen = tenantGet("/api/organization/invoices", "OWNER", mine);
        assertThat(seen).contains("\"id\":" + issuedId).contains("year two").contains("\"status\":\"ISSUED\"");
        assertThat(seen).as("drafts stay with the operator").doesNotContain("working draft").doesNotContain("DRAFT");
        assertThat(seen).as("never another school's").doesNotContain("someone else")
                .doesNotContain("\"id\":" + otherId);

        for (String role : new String[]{"ORG_ADMIN", "BRANCH_MANAGER", "STAFF", "TEACHER", "PARENT"}) {
            HttpStatusCode refused = rest().get().uri("/api/organization/invoices")
                    .header(SecurityHeaders.USER_ROLE, role).header(SecurityHeaders.USER_ID, "5")
                    .header(SecurityHeaders.ORG_ID, String.valueOf(mine))
                    .exchange((rq, rs) -> rs.getStatusCode());
            assertThat(refused).as("the bill is the owner's business: " + role).isEqualTo(HttpStatus.FORBIDDEN);
        }
    }

    @Test
    void theTenantUsageCarriesTheTeacherLimitOfTheBandAndDegradesWhenTheCountIsUnavailable() {
        Long orgId = provisionOrg("usage-teachers");

        String subscription = tenantGet("/api/organization/subscription", "OWNER", orgId);
        String bandTeachers = subscription.replaceAll(".*\"maxActiveTeachers\":(\\d+).*", "$1");
        assertThat(bandTeachers).matches("\\d+");

        String usage = tenantGet("/api/organization/usage", "ORG_ADMIN", orgId);
        assertThat(usage).contains("\"studentsUsed\":0").contains("\"teachersAllowed\":" + bandTeachers);
        // user-service is not running in this test, so the head count is unknown — reported as such, not as zero and
        // not as an error.
        assertThat(usage).contains("\"teachersUsed\":null");
    }

    // -------------------------------------------------------------- security

    @Test
    @Tag("tenant-isolation")
    void tenantTokenIsRejectedFromPlatformApi() {
        HttpStatusCode status = rest().post().uri("/api/platform/organizations")
                .header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")   // a tenant role, not PLATFORM_ADMIN
                .header(SecurityHeaders.USER_ID, "5")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new CreateOrganizationRequest("sneaky", "Sneaky", "UTC", null))
                .exchange((req, res) -> res.getStatusCode());
        assertThat(status).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void anonymousIsRejectedFromPlatformApi() {
        HttpStatusCode status = rest().get().uri("/api/platform/organizations")
                .exchange((req, res) -> res.getStatusCode());
        assertThat(status).isEqualTo(HttpStatus.FORBIDDEN);
    }

    /**
     * Decoupling guard: the platform operator's organization list is the authenticated
     * {@code GET /api/platform/organizations} and must never depend on {@code publicListed}. A
     * brand-new org is private by default, yet the operator sees it — while {@code /api/public/schools}
     * (opt-in discovery only) still hides it. This keeps the operator/auth surfaces off the public
     * directory and leaves {@code publicListed} governing public discovery alone.
     */
    @Test
    void platformOperatorListIsIndependentOfPublicListing() {
        OrganizationResponse created = asPlatformPost("/api/platform/organizations")
                .body(new CreateOrganizationRequest("decoupled-center", "Decoupled Center", "UTC", null))
                .retrieve().body(OrganizationResponse.class);
        assertThat(created.publicListed()).isFalse(); // private by default — never opted into the directory

        // The operator's authenticated list includes it regardless of public listing.
        assertThat(platformGet("/api/platform/organizations")).contains("decoupled-center");
        assertThat(platformGet("/api/platform/organizations/" + created.id())).contains("Decoupled Center");

        // Public discovery is unchanged: a non-listed org is absent from the directory and its slug 404s.
        assertThat(rest().get().uri("/api/public/schools").retrieve().body(String.class))
                .doesNotContain("decoupled-center");
        HttpStatusCode profile = rest().get().uri("/api/public/schools/decoupled-center")
                .exchange((req, res) -> res.getStatusCode());
        assertThat(profile).isEqualTo(HttpStatus.NOT_FOUND);
    }

    // ------------------------------------------------------------- validation

    @Test
    void invalidSlugIsBadRequest() {
        HttpStatusCode status = asPlatformPost("/api/platform/organizations")
                .body(new CreateOrganizationRequest("AB", "Too Short And Upper", "UTC", null))
                .exchange((req, res) -> res.getStatusCode());
        assertThat(status).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void reservedSlugIsBadRequest() {
        HttpStatusCode status = asPlatformPost("/api/platform/organizations")
                .body(new CreateOrganizationRequest("admin", "Reserved", "UTC", null))
                .exchange((req, res) -> res.getStatusCode());
        assertThat(status).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void invalidTimezoneIsBadRequest() {
        HttpStatusCode status = asPlatformPost("/api/platform/organizations")
                .body(new CreateOrganizationRequest("good-slug", "Bad TZ", "Mars/Phobos", null))
                .exchange((req, res) -> res.getStatusCode());
        assertThat(status).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void duplicateSlugIsConflict() {
        asPlatformPost("/api/platform/organizations")
                .body(new CreateOrganizationRequest("dup-center", "First", "UTC", null))
                .retrieve().body(OrganizationResponse.class);

        HttpStatusCode status = asPlatformPost("/api/platform/organizations")
                .body(new CreateOrganizationRequest("dup-center", "Second", "UTC", null))
                .exchange((req, res) -> res.getStatusCode());
        assertThat(status).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void unknownOrganizationIsNotFound() {
        HttpStatusCode status = rest().get().uri("/api/platform/organizations/999999")
                .header(SecurityHeaders.USER_ROLE, PlatformRole.PLATFORM_ADMIN)
                .exchange((req, res) -> res.getStatusCode());
        assertThat(status).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void openApiDocsAreServed() {
        String docs = rest().get().uri("/v3/api-docs").retrieve().body(String.class);
        assertThat(docs).contains("\"openapi\"").contains("\"paths\"");
    }

    // -------------------------------------------------------- platform login (mints PLATFORM_ADMIN)

    @Test
    void platformAdminLoginMintsPlatformAdminToken() {
        PlatformAuthResponse auth = rest().post().uri("/api/platform/login")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new PlatformLoginRequest("ops@aulara.test", "platform-secret-1"))
                .retrieve().body(PlatformAuthResponse.class);
        assertThat(auth.token()).isNotBlank();

        SecretKey key = Keys.hmacShaKeyFor(
                "aulara-dev-only-jwt-secret-change-me-in-production-0123456789abcdef".getBytes(StandardCharsets.UTF_8));
        var claims = Jwts.parser().verifyWith(key).build().parseSignedClaims(auth.token()).getPayload();
        assertThat(claims.get("role", String.class)).isEqualTo("PLATFORM_ADMIN");
        assertThat(claims.get("org", String.class)).isNull(); // platform tokens are org-less
        assertThat(claims.getSubject()).isEqualTo("ops@aulara.test");
    }

    @Test
    void platformLoginWithWrongPasswordIsUnauthorized() {
        HttpStatusCode status = rest().post().uri("/api/platform/login")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new PlatformLoginRequest("ops@aulara.test", "wrong-password"))
                .exchange((req, res) -> res.getStatusCode());
        assertThat(status).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void platformLoginIsExemptFromThePlatformGuard() {
        // No PLATFORM_ADMIN header, yet not 403: the login path is open, unlike the rest of /api/platform/**.
        HttpStatusCode status = rest().post().uri("/api/platform/login")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new PlatformLoginRequest("nobody@aulara.test", "nope"))
                .exchange((req, res) -> res.getStatusCode());
        assertThat(status).isNotEqualTo(HttpStatus.FORBIDDEN);
    }
}
