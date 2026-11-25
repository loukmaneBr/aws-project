package com.aulara.subscription;

import com.aulara.common.event.AttendanceMarkedEvent;
import com.aulara.common.event.RenewalDecidedEvent;
import com.aulara.common.event.RenewalRequestedEvent;
import com.aulara.common.event.SubscriptionExpiredEvent;
import com.aulara.common.messaging.EventChannels;
import com.aulara.common.security.SecurityHeaders;
import com.aulara.subscription.domain.enums.SubscriptionStatus;
import com.aulara.subscription.domain.enums.SubscriptionType;
import com.aulara.subscription.dto.request.ApprovePlanRequest;
import com.aulara.subscription.dto.request.CreateSubscriptionRequest;
import com.aulara.subscription.dto.request.PlanRequestCreateRequest;
import com.aulara.subscription.dto.response.EntitlementResponse;
import com.aulara.subscription.dto.response.RenewalRequestResponse;
import com.aulara.subscription.dto.response.SubscriptionResponse;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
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
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

/**
 * Full-flow test on real PostgreSQL + RabbitMQ (Testcontainers) with a stub user-service.
 * Stub users: 11/12 = PARENTs, 20 = minor STUDENT (guardian 11), 21..26 = adult STUDENTs.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"eureka.client.enabled=false", "spring.jpa.hibernate.ddl-auto=validate",
                // fast retry so the poison-message test exhausts attempts in ~0.2s, not the
                // production backoff schedule
                "spring.rabbitmq.listener.simple.retry.enabled=true",
                "spring.rabbitmq.listener.simple.retry.max-attempts=2",
                "spring.rabbitmq.listener.simple.retry.initial-interval=100",
                // Drain the outbox briskly so event-driven tests see delivery within their await window.
                "aulara.outbox.poll-interval-ms=400"})
@Testcontainers
class SubscriptionServiceIntegrationTest {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Container
    static RabbitMQContainer rabbit = new RabbitMQContainer("rabbitmq:3-management-alpine")
            .withStartupTimeout(java.time.Duration.ofMinutes(4));

    static HttpServer userServiceStub;

    static {
        try {
            userServiceStub = HttpServer.create(new InetSocketAddress(0), 0);
            userServiceStub.createContext("/api/users/", exchange -> {
                String path = exchange.getRequestURI().getPath();
                if (path.matches("/api/users/students/\\d+/parent")) {
                    long sid = Long.parseLong(path.split("/")[4]);
                    if (sid == 20) {
                        respond(exchange, 200, "{\"studentId\":20,\"recipientIds\":[11]}");
                    } else if (sid >= 21 && sid <= 30) {
                        respond(exchange, 200, "{\"studentId\":" + sid + ",\"recipientIds\":[" + sid + "]}");
                    } else {
                        respond(exchange, 404, "{\"status\":404,\"message\":\"Student not found\"}");
                    }
                    return;
                }
                String id = path.substring(path.lastIndexOf('/') + 1);
                switch (id) {
                    case "11", "12" -> respond(exchange, 200, user(Long.parseLong(id), "PARENT"));
                    case "20", "21", "22", "23", "24", "25", "26", "27", "28", "29", "30" ->
                            respond(exchange, 200, user(Long.parseLong(id), "STUDENT"));
                    default -> respond(exchange, 404, "{\"status\":404,\"message\":\"User not found\"}");
                }
            });
            userServiceStub.start();
        } catch (IOException e) {
            throw new IllegalStateException("could not start user-service stub", e);
        }
    }

    private static String user(long id, String role) {
        return "{\"id\":" + id + ",\"name\":\"User" + id + "\",\"email\":\"u" + id + "@aulara.test\","
                + "\"phone\":\"0600\",\"role\":\"" + role + "\",\"status\":\"ACTIVE\"}";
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
        userServiceStub.stop(0);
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
        registry.add("spring.cloud.discovery.client.simple.instances.user-service[0].uri",
                () -> "http://localhost:" + userServiceStub.getAddress().getPort());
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
    private com.aulara.subscription.repository.SubscriptionRepository subscriptions;

    private RestClient rest() {
        return RestClient.builder()
                .baseUrl("http://localhost:" + environment.getProperty("local.server.port"))
                .requestFactory(new JdkClientHttpRequestFactory())
                .build();
    }

    private CreateSubscriptionRequest planFor(Long studentId, int totalSessions) {
        return planFor(studentId, 1L, totalSessions);
    }

    private CreateSubscriptionRequest planFor(Long studentId, Long courseId, int totalSessions) {
        return new CreateSubscriptionRequest(studentId, courseId, SubscriptionType.PACK, totalSessions,
                LocalDate.now().minusDays(1), LocalDate.now().plusDays(60), new BigDecimal("150.00"));
    }

    private SubscriptionResponse createAsAdmin(CreateSubscriptionRequest request) {
        return rest().post().uri("/api/subscriptions")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .contentType(MediaType.APPLICATION_JSON).body(request)
                .retrieve().body(SubscriptionResponse.class);
    }

    private HttpStatusCode createStatus(CreateSubscriptionRequest request) {
        return rest().post().uri("/api/subscriptions")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .contentType(MediaType.APPLICATION_JSON).body(request)
                .exchange((req, res) -> res.getStatusCode());
    }

    private SubscriptionResponse getAsAdmin(Long id) {
        return rest().get().uri("/api/subscriptions/" + id)
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .retrieve().body(SubscriptionResponse.class);
    }

    private void publishAttendance(long sessionId, long studentId, String status) {
        publishAttendance(sessionId, null, studentId, status);
    }

    private void publishAttendance(long sessionId, Long courseId, long studentId, String status) {
        rabbitTemplate.convertAndSend(EventChannels.EXCHANGE, EventChannels.RK_ATTENDANCE_MARKED,
                new AttendanceMarkedEvent(sessionId, courseId, studentId, null, status));
    }

    // ------------------------------------------------------------ create & exclusivity

    @Test
    void exclusivityRejectsSecondLivePlan() {
        SubscriptionResponse first = createAsAdmin(planFor(21L, 10));
        assertThat(first.status()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(createStatus(planFor(21L, 10))).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void aPresentMarkDeductsOnlyThePlanForThatCourse() {
        // Phase B: student 29 holds a plan for course 770 and a separate one for course 771 — allowed,
        // because exclusivity is per (student, course), not per student.
        SubscriptionResponse planA = createAsAdmin(planFor(29L, 770L, 10));
        SubscriptionResponse planB = createAsAdmin(planFor(29L, 771L, 10));
        assertThat(planA.courseId()).isEqualTo(770L);

        // A PRESENT mark in course 770 depletes only plan A; plan B is untouched (no cross-course drain).
        publishAttendance(9700L, 770L, 29L, "PRESENT");
        await().atMost(java.time.Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(getAsAdmin(planA.id()).sessionsLeft()).isEqualTo(9));
        assertThat(getAsAdmin(planB.id()).sessionsLeft()).isEqualTo(10);
    }

    @Test
    @Tag("tenant-isolation")
    void subscriptionsAreIsolatedAcrossOrganizations() {
        SubscriptionResponse org2 = rest().post().uri("/api/subscriptions")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, "2")
                .contentType(MediaType.APPLICATION_JSON).body(planFor(25L, 10))
                .retrieve().body(SubscriptionResponse.class);

        // Org-1 admin cannot read an org-2 subscription -> 404 (existence not revealed).
        HttpStatusCode crossOrg = rest().get().uri("/api/subscriptions/" + org2.id())
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, "1")
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(crossOrg).isEqualTo(HttpStatus.NOT_FOUND);

        // The owning org can.
        HttpStatusCode owning = rest().get().uri("/api/subscriptions/" + org2.id())
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, "2")
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(owning).isEqualTo(HttpStatus.OK);
    }

    @Test
    void unknownStudentIsNotFound() {
        assertThat(createStatus(planFor(999L, 10))).isEqualTo(HttpStatus.NOT_FOUND);
    }

    // ------------------------------------------------------------ scoping

    @Test
    void currentPlanIsHeaderlessInternallyAndScopedWithIdentity() {
        createAsAdmin(planFor(22L, 10));

        // internal (no identity headers) — session-service's activity check
        SubscriptionResponse internal = rest().get().uri("/api/subscriptions/student/22")
                .retrieve().body(SubscriptionResponse.class);
        assertThat(internal.studentId()).isEqualTo(22L);

        // the student themselves
        HttpStatusCode self = rest().get().uri("/api/subscriptions/student/22")
                .header(SecurityHeaders.USER_ID, "22").header(SecurityHeaders.USER_ROLE, "STUDENT")
                .exchange((req, res) -> res.getStatusCode());
        assertThat(self).isEqualTo(HttpStatus.OK);

        // a different student -> 403
        HttpStatusCode other = rest().get().uri("/api/subscriptions/student/22")
                .header(SecurityHeaders.USER_ID, "23").header(SecurityHeaders.USER_ROLE, "STUDENT")
                .exchange((req, res) -> res.getStatusCode());
        assertThat(other).isEqualTo(HttpStatus.FORBIDDEN);

        // teachers have no business with subscriptions -> 403 (Step 17 negative pack)
        HttpStatusCode teacher = rest().get().uri("/api/subscriptions/student/22")
                .header(SecurityHeaders.USER_ID, "10").header(SecurityHeaders.USER_ROLE, "TEACHER")
                .exchange((req, res) -> res.getStatusCode());
        assertThat(teacher).isEqualTo(HttpStatus.FORBIDDEN);
    }

    // ------------------------------------------------------------ renewal

    @Test
    void staffWithoutManageSubscriptionsCannotCreateOrRenew() {
        // Flag-independent: with the model off create/renew are admin-only (requireAdmin); with it on a STAFF
        // still needs MANAGE_SUBSCRIPTIONS. Either way a plain front-desk account without it is refused.
        CreateSubscriptionRequest req = new CreateSubscriptionRequest(999L, 999L, SubscriptionType.PACK, 10,
                LocalDate.now().minusDays(1), LocalDate.now().plusDays(60), new BigDecimal("150.00"));
        HttpStatusCode create = rest().post().uri("/api/subscriptions")
                .header(SecurityHeaders.USER_ID, "9").header(SecurityHeaders.USER_ROLE, "STAFF")
                .contentType(MediaType.APPLICATION_JSON).body(req)
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(create).isEqualTo(HttpStatus.FORBIDDEN);

        HttpStatusCode renew = rest().post().uri("/api/subscriptions/1/renew")
                .header(SecurityHeaders.USER_ID, "9").header(SecurityHeaders.USER_ROLE, "STAFF")
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(renew).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void adminRenewCreatesNewRowAndRetiresOld() {
        SubscriptionResponse old = createAsAdmin(planFor(23L, 10));

        SubscriptionResponse renewed = rest().post().uri("/api/subscriptions/" + old.id() + "/renew")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .retrieve().body(SubscriptionResponse.class);

        assertThat(renewed.id()).isNotEqualTo(old.id());
        assertThat(renewed.studentId()).isEqualTo(23L);
        assertThat(renewed.usedSessions()).isZero();
        assertThat(getAsAdmin(old.id()).status()).isEqualTo(SubscriptionStatus.EXPIRED);
    }

    @Test
    void guardianRenewalIsApprovalGated() {
        SubscriptionResponse sub = createAsAdmin(planFor(20L, 10));

        // a non-guardian parent may not ask
        HttpStatusCode stranger = rest().post().uri("/api/subscriptions/" + sub.id() + "/renew")
                .header(SecurityHeaders.USER_ID, "12").header(SecurityHeaders.USER_ROLE, "PARENT")
                .exchange((req, res) -> res.getStatusCode());
        assertThat(stranger).isEqualTo(HttpStatus.FORBIDDEN);

        // the guardian's ask is accepted as a PENDING request
        RenewalRequestResponse pending = rest().post().uri("/api/subscriptions/" + sub.id() + "/renew")
                .header(SecurityHeaders.USER_ID, "11").header(SecurityHeaders.USER_ROLE, "PARENT")
                .retrieve().body(RenewalRequestResponse.class);
        assertThat(pending.status().name()).isEqualTo("PENDING");

        // duplicate pending ask -> 409
        HttpStatusCode dup = rest().post().uri("/api/subscriptions/" + sub.id() + "/renew")
                .header(SecurityHeaders.USER_ID, "11").header(SecurityHeaders.USER_ROLE, "PARENT")
                .exchange((req, res) -> res.getStatusCode());
        assertThat(dup).isEqualTo(HttpStatus.CONFLICT);

        // the ask was announced to the admins
        Object requested = rabbitTemplate.receiveAndConvert(EventChannels.Q_SUBSCRIPTION_RENEWAL_REQUESTED, 5000);
        assertThat(requested).isInstanceOf(RenewalRequestedEvent.class);

        // admin approves -> new subscription + decision event
        SubscriptionResponse renewed = rest().post().uri("/api/renewal-requests/" + pending.id() + "/approve")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .retrieve().body(SubscriptionResponse.class);
        assertThat(renewed.studentId()).isEqualTo(20L);

        Object decided = rabbitTemplate.receiveAndConvert(EventChannels.Q_SUBSCRIPTION_RENEWAL_DECIDED, 5000);
        assertThat(decided).isInstanceOf(RenewalDecidedEvent.class);
        assertThat(((RenewalDecidedEvent) decided).decision()).isEqualTo("APPROVED");
        assertThat(((RenewalDecidedEvent) decided).newSubscriptionId()).isEqualTo(renewed.id());
    }

    // ------------------------------------------------------------ first-plan request

    @Test
    void firstPlanRequestFlowsThroughAdminApprovalWithDetails() {
        // Adult student 22 holds no plan for course 900 and asks for one — an approval-gated FIRST-plan
        // request (202 PENDING, flagged firstPlan so the admin UI knows to collect terms).
        RenewalRequestResponse pending = rest().post().uri("/api/subscriptions/plan-requests")
                .header(SecurityHeaders.USER_ID, "22").header(SecurityHeaders.USER_ROLE, "STUDENT")
                .contentType(MediaType.APPLICATION_JSON).body(new PlanRequestCreateRequest(22L, 900L))
                .retrieve().body(RenewalRequestResponse.class);
        assertThat(pending.status().name()).isEqualTo("PENDING");
        assertThat(pending.firstPlan()).isTrue();
        assertThat(pending.subscriptionId()).isNull();
        assertThat(pending.courseId()).isEqualTo(900L);

        // A second pending ask for the same (student, course) is a duplicate -> 409.
        HttpStatusCode dup = rest().post().uri("/api/subscriptions/plan-requests")
                .header(SecurityHeaders.USER_ID, "22").header(SecurityHeaders.USER_ROLE, "STUDENT")
                .contentType(MediaType.APPLICATION_JSON).body(new PlanRequestCreateRequest(22L, 900L))
                .exchange((req, res) -> res.getStatusCode());
        assertThat(dup).isEqualTo(HttpStatus.CONFLICT);

        // The ask reached the admins.
        Object requested = rabbitTemplate.receiveAndConvert(EventChannels.Q_SUBSCRIPTION_RENEWAL_REQUESTED, 5000);
        assertThat(requested).isInstanceOf(RenewalRequestedEvent.class);

        // Approving a first-plan without terms is a 400 — there is nothing to clone.
        HttpStatusCode noBody = rest().post().uri("/api/renewal-requests/" + pending.id() + "/approve")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .exchange((req, res) -> res.getStatusCode());
        assertThat(noBody).isEqualTo(HttpStatus.BAD_REQUEST);

        // Admin approves WITH the plan terms -> a brand-new subscription for (22, 900).
        ApprovePlanRequest terms = new ApprovePlanRequest(SubscriptionType.PACK, 8,
                LocalDate.now().minusDays(1), LocalDate.now().plusDays(60), new BigDecimal("240.00"));
        SubscriptionResponse created = rest().post().uri("/api/renewal-requests/" + pending.id() + "/approve")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .contentType(MediaType.APPLICATION_JSON).body(terms)
                .retrieve().body(SubscriptionResponse.class);
        assertThat(created.studentId()).isEqualTo(22L);
        assertThat(created.courseId()).isEqualTo(900L);
        assertThat(created.type()).isEqualTo(SubscriptionType.PACK);
        assertThat(created.sessionsLeft()).isEqualTo(8);
        assertThat(getAsAdmin(created.id()).status()).isEqualTo(SubscriptionStatus.ACTIVE);

        // The decision was announced, carrying the new subscription's id.
        Object decided = rabbitTemplate.receiveAndConvert(EventChannels.Q_SUBSCRIPTION_RENEWAL_DECIDED, 5000);
        assertThat(decided).isInstanceOf(RenewalDecidedEvent.class);
        assertThat(((RenewalDecidedEvent) decided).decision()).isEqualTo("APPROVED");
        assertThat(((RenewalDecidedEvent) decided).newSubscriptionId()).isEqualTo(created.id());
    }

    @Test
    void firstPlanIsRejectedWhenACourseAlreadyHasALivePlan() {
        // Student 23 already holds a live plan for course 950 — the family should renew, not open a
        // first-plan ask, so the request is refused (409).
        createAsAdmin(planFor(23L, 950L, 5));

        HttpStatusCode conflict = rest().post().uri("/api/subscriptions/plan-requests")
                .header(SecurityHeaders.USER_ID, "23").header(SecurityHeaders.USER_ROLE, "STUDENT")
                .contentType(MediaType.APPLICATION_JSON).body(new PlanRequestCreateRequest(23L, 950L))
                .exchange((req, res) -> res.getStatusCode());
        assertThat(conflict).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void onlyTheStudentOrGuardianMayRequestAFirstPlan() {
        // Parent 12 is not student 20's guardian (11 is) -> 403.
        HttpStatusCode stranger = rest().post().uri("/api/subscriptions/plan-requests")
                .header(SecurityHeaders.USER_ID, "12").header(SecurityHeaders.USER_ROLE, "PARENT")
                .contentType(MediaType.APPLICATION_JSON).body(new PlanRequestCreateRequest(20L, 910L))
                .exchange((req, res) -> res.getStatusCode());
        assertThat(stranger).isEqualTo(HttpStatus.FORBIDDEN);

        // Teachers have no business opening plan requests -> 403.
        HttpStatusCode teacher = rest().post().uri("/api/subscriptions/plan-requests")
                .header(SecurityHeaders.USER_ID, "10").header(SecurityHeaders.USER_ROLE, "TEACHER")
                .contentType(MediaType.APPLICATION_JSON).body(new PlanRequestCreateRequest(20L, 910L))
                .exchange((req, res) -> res.getStatusCode());
        assertThat(teacher).isEqualTo(HttpStatus.FORBIDDEN);

        // The minor's guardian (11) may -> 202.
        HttpStatusCode guardian = rest().post().uri("/api/subscriptions/plan-requests")
                .header(SecurityHeaders.USER_ID, "11").header(SecurityHeaders.USER_ROLE, "PARENT")
                .contentType(MediaType.APPLICATION_JSON).body(new PlanRequestCreateRequest(20L, 910L))
                .exchange((req, res) -> res.getStatusCode());
        assertThat(guardian).isEqualTo(HttpStatus.ACCEPTED);

        // Drain the announcement the accepted ask emitted, keeping the shared queue clean for other tests.
        rabbitTemplate.receiveAndConvert(EventChannels.Q_SUBSCRIPTION_RENEWAL_REQUESTED, 5000);
    }

    // ------------------------------------------------------------ entitlement snapshot (D3)

    @Test
    void entitlementsSnapshotReflectsEachStudentsPlanForTheCourse() {
        // Phase C (D3): the batch behind a roster's badges. Course 990: student 24 holds a healthy plan
        // (ACTIVE), 25 a nearly-spent one (EXPIRING_SOON, 1 session <= threshold), 26 none (NONE).
        createAsAdmin(planFor(24L, 990L, 10));
        createAsAdmin(planFor(25L, 990L, 1));

        // course-service reads it headerless (service-to-service); the gateway would stamp an end user's identity.
        EntitlementResponse[] snapshot = rest().get()
                .uri("/api/subscriptions/entitlements?courseId=990&studentIds=24,25,26")
                .retrieve().body(EntitlementResponse[].class);
        HttpStatusCode viaGateway = rest().get()
                .uri("/api/subscriptions/entitlements?courseId=990&studentIds=24,25,26")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .exchange((req, res) -> res.getStatusCode());
        assertThat(viaGateway).isEqualTo(HttpStatus.FORBIDDEN); // no end user reads other families' plan status

        Map<Long, String> byStudent = Arrays.stream(snapshot)
                .collect(Collectors.toMap(EntitlementResponse::studentId, EntitlementResponse::status));
        assertThat(byStudent)
                .containsEntry(24L, "ACTIVE")
                .containsEntry(25L, "EXPIRING_SOON")
                .containsEntry(26L, "NONE");
    }

    // ------------------------------------------------------------ deduction (event-driven)

    @Test
    void presentDeductsOnceAbsentAndDuplicatesDoNot() {
        SubscriptionResponse sub = createAsAdmin(planFor(24L, 5));

        publishAttendance(9001, 24L, "PRESENT");
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(getAsAdmin(sub.id()).usedSessions()).isEqualTo(1));

        // redelivery of the same session/student must not double-deduct
        publishAttendance(9001, 24L, "PRESENT");
        // ABSENT is recorded upstream but never consumes
        publishAttendance(9002, 24L, "ABSENT");

        await().pollDelay(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(getAsAdmin(sub.id()).usedSessions()).isEqualTo(1));
    }

    @Test
    void aPresentMarkWithNoPlanFlagsTheAdmins() {
        // Phase C: student 26 is enrolled but has NO plan; a PRESENT mark must not be silent — the
        // consumer publishes attendance.unentitled (no deduction) so notification-service flags the admins.
        publishAttendance(9800L, 555L, 26L, "PRESENT");

        Object flagged = rabbitTemplate.receiveAndConvert(
                EventChannels.Q_UNENTITLED_ATTENDANCE_NOTIFICATION, 10000);
        assertThat(flagged).isInstanceOf(com.aulara.common.event.UnentitledAttendanceEvent.class);
        var evt = (com.aulara.common.event.UnentitledAttendanceEvent) flagged;
        assertThat(evt.studentId()).isEqualTo(26L);
        assertThat(evt.courseId()).isEqualTo(555L);
        assertThat(evt.reason()).isEqualTo("NO_PLAN");
    }

    private CreateSubscriptionRequest monthlyPlanFor(Long studentId, Long courseId) {
        return new CreateSubscriptionRequest(studentId, courseId, SubscriptionType.MONTHLY, null,
                LocalDate.now().minusDays(1), LocalDate.now().plusDays(30), new BigDecimal("200.00"));
    }

    @Test
    void aMonthlyPlanIsTimeBasedAndAttendanceDoesNotDecrementIt() {
        // Phase D: a MONTHLY plan covers unlimited sessions within its window — a PRESENT mark neither
        // decrements a counter nor flags the student unentitled.
        SubscriptionResponse plan = createAsAdmin(monthlyPlanFor(30L, 880L));
        assertThat(plan.status()).isEqualTo(SubscriptionStatus.ACTIVE);

        publishAttendance(9900L, 880L, 30L, "PRESENT");
        await().pollDelay(Duration.ofSeconds(3)).atMost(Duration.ofSeconds(8)).untilAsserted(() -> {
            SubscriptionResponse after = getAsAdmin(plan.id());
            assertThat(after.usedSessions()).isEqualTo(0);                    // not decremented
            assertThat(after.status()).isEqualTo(SubscriptionStatus.ACTIVE);  // still active by date
        });
    }

    @Test
    void exactMessageRedeliveryDeductsOnceViaTheInbox() {
        SubscriptionResponse sub = createAsAdmin(planFor(27L, 5));

        // The identical message — same eventId — delivered twice. Unlike the case above (a fresh
        // event per publish, caught by the domain guard), this is an exact broker redelivery, which
        // the message-identity inbox recognizes and skips.
        var event = new AttendanceMarkedEvent(9500L, 27L, null, "PRESENT");
        rabbitTemplate.convertAndSend(EventChannels.EXCHANGE, EventChannels.RK_ATTENDANCE_MARKED, event);
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(getAsAdmin(sub.id()).usedSessions()).isEqualTo(1));

        rabbitTemplate.convertAndSend(EventChannels.EXCHANGE, EventChannels.RK_ATTENDANCE_MARKED, event);
        await().pollDelay(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(getAsAdmin(sub.id()).usedSessions()).isEqualTo(1));
    }

    @Test
    void exhaustionFlipsToExpiredAndNotifies() {
        SubscriptionResponse sub = createAsAdmin(planFor(25L, 1)); // 1 session left -> EXPIRING_SOON

        publishAttendance(9101, 25L, "PRESENT");

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(getAsAdmin(sub.id()).status()).isEqualTo(SubscriptionStatus.EXPIRED));

        Object expired = rabbitTemplate.receiveAndConvert(EventChannels.Q_SUBSCRIPTION_EXPIRED, 5000);
        assertThat(expired).isInstanceOf(SubscriptionExpiredEvent.class);
        assertThat(((SubscriptionExpiredEvent) expired).subscriptionId()).isEqualTo(sub.id());
        assertThat(((SubscriptionExpiredEvent) expired).recipientIds()).containsExactly(25L);
    }

    // ------------------------------------------------------ attendance corrections (Phase 15)

    @Test
    void aCorrectedPresentRefundsExactlyOneSessionHoweverOftenItReplays() {
        SubscriptionResponse sub = createAsAdmin(planFor(29L, 5));

        publishAttendance(9600, 29L, "PRESENT");
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(getAsAdmin(sub.id()).usedSessions()).isEqualTo(1));

        // The mark was wrong: PRESENT -> ABSENT gives the session back.
        var correction = new com.aulara.common.event.AttendanceCorrectedEvent(
                java.util.UUID.randomUUID(), 9600L, 29L, "PRESENT", "ABSENT", 1L, java.util.List.of(29L));
        rabbitTemplate.convertAndSend(EventChannels.EXCHANGE, EventChannels.RK_ATTENDANCE_CORRECTED, correction);
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(getAsAdmin(sub.id()).usedSessions()).isZero());

        // Replaying the same correction must not refund a second session — that would be inventing
        // paid-for sessions out of a redelivery.
        rabbitTemplate.convertAndSend(EventChannels.EXCHANGE, EventChannels.RK_ATTENDANCE_CORRECTED, correction);
        await().pollDelay(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(getAsAdmin(sub.id()).usedSessions()).isZero());
    }

    @Test
    void aCorrectionToPresentDeductsASessionOnce() {
        SubscriptionResponse sub = createAsAdmin(planFor(30L, 5));

        publishAttendance(9700, 30L, "ABSENT"); // recorded, consumes nothing
        await().pollDelay(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(getAsAdmin(sub.id()).usedSessions()).isZero());

        var correction = new com.aulara.common.event.AttendanceCorrectedEvent(
                java.util.UUID.randomUUID(), 9700L, 30L, "ABSENT", "PRESENT", 1L, java.util.List.of(30L));
        rabbitTemplate.convertAndSend(EventChannels.EXCHANGE, EventChannels.RK_ATTENDANCE_CORRECTED, correction);
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(getAsAdmin(sub.id()).usedSessions()).isEqualTo(1));
    }

    @Test
    void aReCorrectionRefundsTheOriginalPackEvenAfterARenewal() {
        // L5: an ABSENT->PRESENT correction deducts from a pack and records WHICH one. If the student then
        // renews (old pack retired, new one created) and the mark is corrected back to ABSENT, the refund
        // must return to the ORIGINAL pack, not the student's now-latest (new) pack.
        SubscriptionResponse p1 = createAsAdmin(planFor(28L, 1557L, 5));

        publishAttendance(9710L, 28L, "ABSENT"); // recorded, consumes nothing (marker has no deductedFrom yet)
        await().pollDelay(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(getAsAdmin(p1.id()).usedSessions()).isZero());

        // Correct ABSENT -> PRESENT: deducts one from p1 (latest plan) AND records deductedFrom=p1.
        var deduct = new com.aulara.common.event.AttendanceCorrectedEvent(
                java.util.UUID.randomUUID(), 9710L, 28L, "ABSENT", "PRESENT", 1L, java.util.List.of(28L));
        rabbitTemplate.convertAndSend(EventChannels.EXCHANGE, EventChannels.RK_ATTENDANCE_CORRECTED, deduct);
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(getAsAdmin(p1.id()).usedSessions()).isEqualTo(1));

        // Renew: p1 is retired (EXPIRED), p2 created live.
        SubscriptionResponse p2 = rest().post().uri("/api/subscriptions/" + p1.id() + "/renew")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .retrieve().body(SubscriptionResponse.class);

        // Correct back PRESENT -> ABSENT: the refund must land on p1 (the pack that paid), not latest p2.
        var refund = new com.aulara.common.event.AttendanceCorrectedEvent(
                java.util.UUID.randomUUID(), 9710L, 28L, "PRESENT", "ABSENT", 1L, java.util.List.of(28L));
        rabbitTemplate.convertAndSend(EventChannels.EXCHANGE, EventChannels.RK_ATTENDANCE_CORRECTED, refund);
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(getAsAdmin(p1.id()).usedSessions()).isZero());
        assertThat(getAsAdmin(p2.id()).usedSessions()).as("the new pack was never touched").isZero();
    }

    // -------------------------------------------------- optimistic locking (Phase 13, Scenario K)

    @Test
    void concurrentSubscriptionEditsYieldOneWinnerAndOne409() {
        SubscriptionResponse sub = createAsAdmin(planFor(28L, 10));
        com.aulara.subscription.domain.entity.Subscription stale =
                subscriptions.findById(sub.id()).orElseThrow(); // read at version 0

        // A second writer commits first, bumping the row's version behind this stale copy's back.
        jdbcTemplate.update("UPDATE subscriptions SET version = version + 1 WHERE id = ?", sub.id());

        stale.consumeOneSession(); // the stale writer's change
        assertThatThrownBy(() -> subscriptions.saveAndFlush(stale))
                .isInstanceOf(org.springframework.dao.OptimisticLockingFailureException.class);
    }

    // ------------------------------------------------------- transactional outbox (Phase 12)

    @Test
    void aRolledBackChangeLeavesNoOutboxRowSoNothingIsPublished() {
        var event = new SubscriptionExpiredEvent(UUID.randomUUID(), Instant.now(), 1L, null, 1,
                99999L, 20L, List.of(20L));

        // The outbox append shares the domain transaction: when the transaction rolls back, the row
        // rolls back with it — the republisher never sees it, so no phantom event reaches the broker.
        assertThatThrownBy(() -> new org.springframework.transaction.support.TransactionTemplate(txManager)
                .executeWithoutResult(status -> {
                    outboxPublisher.publish(EventChannels.RK_SUBSCRIPTION_EXPIRED, event);
                    throw new IllegalStateException("domain change fails after the outbox append");
                })).isInstanceOf(IllegalStateException.class);

        Integer rows = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM outbox_events WHERE event_id = ?", Integer.class, event.eventId());
        assertThat(rows).isZero();
    }

    @Test
    void aCommittedEventIsDeliveredDurablyByTheRepublisher() {
        var event = new SubscriptionExpiredEvent(UUID.randomUUID(), Instant.now(), 1L, null, 1,
                88888L, 20L, List.of(20L));

        // Commit writes only the DB (the publisher holds no broker handle) — durable regardless of
        // broker availability. The republisher then delivers it and marks the row SENT only once the
        // broker confirms receipt.
        new org.springframework.transaction.support.TransactionTemplate(txManager)
                .executeWithoutResult(status -> outboxPublisher.publish(EventChannels.RK_SUBSCRIPTION_EXPIRED, event));

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM outbox_events WHERE event_id = ?", String.class, event.eventId()))
                .isEqualTo("SENT"));

        // Consume the delivered message so it does not pollute the shared expiry queue for other tests.
        rabbitTemplate.receiveAndConvert(EventChannels.Q_SUBSCRIPTION_EXPIRED, 3000);
    }

    // ------------------------------------------------------------ resilience (Step 15)

    @Test
    void poisonMessageParksInDeadLetterQueueInsteadOfLooping() {
        // A String cannot bind to the AttendanceMarkedEvent handler parameter: the listener fails,
        // retries exhaust, and the rejected message must dead-letter into the parking queue.
        rabbitTemplate.convertAndSend(EventChannels.EXCHANGE, EventChannels.RK_ATTENDANCE_MARKED,
                "poison-not-an-event");
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
                assertThat(rabbitTemplate.receive(com.aulara.common.messaging.EventTopology.DLQ, 500))
                        .as("poison message parked in DLQ").isNotNull());
    }

    // ------------------------------------------------------------ stats

    @Test
    void statsExposeKpiNumbers() {
        createAsAdmin(planFor(26L, 10));
        String stats = rest().get().uri("/api/subscriptions/stats")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .retrieve().body(String.class);
        assertThat(stats).contains("activeCount").contains("expiringSoonCount").contains("expiringSoon");
    }

    @Test
    void openApiDocsAreServed() {
        String docs = rest().get().uri("/v3/api-docs").retrieve().body(String.class);
        assertThat(docs).contains("\"openapi\"").contains("\"paths\"");
    }
}
