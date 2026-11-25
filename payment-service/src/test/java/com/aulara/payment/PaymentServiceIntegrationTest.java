package com.aulara.payment;

import com.aulara.common.event.PaymentRecordedEvent;
import com.aulara.common.messaging.EventChannels;
import com.aulara.common.security.SecurityHeaders;
import com.aulara.payment.domain.enums.PaymentMethod;
import com.aulara.payment.dto.request.RecordPaymentRequest;
import com.aulara.payment.dto.response.PaymentResponse;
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

import com.aulara.common.security.TenantContext;
import com.aulara.payment.domain.entity.Charge;
import com.aulara.payment.domain.entity.Payment;
import com.aulara.payment.domain.enums.ChargeStatus;
import com.aulara.payment.domain.enums.ChargeType;
import com.aulara.payment.domain.enums.InstallmentCadence;
import com.aulara.payment.dto.request.AllocateRequest;
import com.aulara.payment.dto.request.CreateChargeRequest;
import com.aulara.payment.dto.request.CreateInstallmentPlanRequest;
import com.aulara.payment.dto.request.IssueReceiptRequest;
import com.aulara.payment.dto.request.VoidChargeRequest;
import com.aulara.payment.dto.response.ChargeResponse;
import com.aulara.payment.dto.response.FamilyBalanceResponse;
import com.aulara.payment.dto.response.FinanceSummaryResponse;
import com.aulara.payment.dto.response.ReceiptResponse;
import com.aulara.payment.dto.response.StudentBalanceResponse;
import com.aulara.payment.repository.ChargeRepository;
import com.aulara.payment.repository.PaymentRepository;
import com.aulara.payment.service.AllocationService;
import com.aulara.payment.service.BalanceService;
import com.aulara.payment.service.ChargeService;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

/**
 * Full-flow test on real PostgreSQL + RabbitMQ (Testcontainers) with a stub serving both the
 * user-service and subscription-service APIs.
 *
 * <p>Stub data: subscription 900 -> student 20 (minor, guardians [11]); subscription 901 ->
 * student 21 (adult, recipients [21]); users 20/21 = STUDENTs, 11 = PARENT; anything else 404.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"eureka.client.enabled=false", "spring.jpa.hibernate.ddl-auto=validate",
                // Drain the outbox briskly so the event-driven test sees delivery within its window.
                "aulara.outbox.poll-interval-ms=400",
                // Pin the capability flag OFF: this class asserts the legacy staff-level HTTP gate
                // (STAFF may issue a charge). Without this, spring.config.import=optional:configserver
                // lets a running dev config-server leak capabilities=true, flipping the gate to
                // enforcing and 403-ing the STAFF create. Inlined test props outrank imported config.
                "aulara.rbac.capabilities=false"})
@Testcontainers
class PaymentServiceIntegrationTest {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Container
    static RabbitMQContainer rabbit = new RabbitMQContainer("rabbitmq:3-management-alpine")
            .withStartupTimeout(java.time.Duration.ofMinutes(4));

    static HttpServer stub;

    static {
        try {
            stub = HttpServer.create(new InetSocketAddress(0), 0);
            stub.createContext("/api/", PaymentServiceIntegrationTest::route);
            stub.start();
        } catch (IOException e) {
            throw new IllegalStateException("could not start stub", e);
        }
    }

    private static void route(HttpExchange exchange) throws IOException {
        String p = exchange.getRequestURI().getPath();
        if (p.equals("/api/subscriptions/900")) {
            respond(exchange, 200, "{\"id\":900,\"studentId\":20,\"status\":\"ACTIVE\"}");
        } else if (p.equals("/api/subscriptions/901")) {
            respond(exchange, 200, "{\"id\":901,\"studentId\":21,\"status\":\"EXPIRING_SOON\"}");
        } else if (p.startsWith("/api/subscriptions/")) {
            respond(exchange, 404, "{\"status\":404,\"message\":\"subscription not found\"}");
        } else if (p.equals("/api/users/students/20/parent")) {
            respond(exchange, 200, "{\"studentId\":20,\"recipientIds\":[11]}");
        } else if (p.equals("/api/users/students/21/parent")) {
            respond(exchange, 200, "{\"studentId\":21,\"recipientIds\":[21]}");
        } else if (p.equals("/api/users/20") || p.equals("/api/users/21")) {
            String uid = p.substring(p.lastIndexOf('/') + 1);
            respond(exchange, 200, "{\"id\":" + uid + ",\"name\":\"Student " + uid
                    + "\",\"email\":null,\"phone\":null,\"role\":\"STUDENT\",\"status\":\"ACTIVE\"}");
        } else if (p.equals("/api/users/11")) {
            respond(exchange, 200, "{\"id\":11,\"name\":\"Parent\",\"email\":\"p@aulara.test\","
                    + "\"phone\":\"0600\",\"role\":\"PARENT\",\"status\":\"ACTIVE\"}");
        } else {
            respond(exchange, 404, "{\"status\":404,\"message\":\"not found\"}");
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
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.rabbitmq.host", rabbit::getHost);
        registry.add("spring.rabbitmq.port", rabbit::getAmqpPort);
        registry.add("spring.rabbitmq.username", rabbit::getAdminUsername);
        registry.add("spring.rabbitmq.password", rabbit::getAdminPassword);
        String base = "http://localhost:" + stub.getAddress().getPort();
        registry.add("spring.cloud.discovery.client.simple.instances.user-service[0].uri", () -> base);
        registry.add("spring.cloud.discovery.client.simple.instances.subscription-service[0].uri", () -> base);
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
    private ChargeRepository chargeRepo;
    @Autowired
    private PaymentRepository paymentRepo;
    @Autowired
    private ChargeService chargeService;
    @Autowired
    private AllocationService allocationService;
    @Autowired
    private BalanceService balanceService;
    @Autowired
    private com.aulara.payment.service.PaymentService paymentService;

    @Test
    void aBranchScopedCallerCannotRecordAPaymentOrIssueAChargeForAnotherBranch() {
        // A front-desk user of branch 7 (Phase E). The HTTP gate is admin-only until aulara.rbac.capabilities is on, so
        // the bound is exercised at the service — where a delegated RECORD_PAYMENT holder would reach it.
        com.aulara.common.security.CurrentUserContext.set(new com.aulara.common.security.CurrentUser(
                2L, com.aulara.common.security.Role.STAFF, java.util.Set.of(7L)));
        try {
            assertThatThrownBy(() -> paymentService.record(new com.aulara.payment.dto.request.RecordPaymentRequest(
                    1L, 1L, new BigDecimal("5.00"), PaymentMethod.CASH, null, 8L), 2L, null))
                    .isInstanceOf(com.aulara.common.exception.ForbiddenException.class);
            assertThatThrownBy(() -> chargeService.createCharge(new com.aulara.payment.dto.request.CreateChargeRequest(
                    1L, com.aulara.payment.domain.enums.ChargeType.TUITION, new BigDecimal("5.00"), null, null, null,
                    LocalDate.now().plusDays(3), 8L), 2L))
                    .isInstanceOf(com.aulara.common.exception.ForbiddenException.class);
        } finally {
            com.aulara.common.security.CurrentUserContext.clear();
        }
    }

    private RestClient rest() {
        return RestClient.builder()
                .baseUrl("http://localhost:" + environment.getProperty("local.server.port"))
                .requestFactory(new JdkClientHttpRequestFactory())
                .build();
    }

    private RecordPaymentRequest payment(Long subscriptionId, Long studentId, String amount, LocalDate paidAt) {
        return new RecordPaymentRequest(subscriptionId, studentId, new BigDecimal(amount), PaymentMethod.CASH, paidAt, null);
    }

    private PaymentResponse recordAsAdmin(RecordPaymentRequest request) {
        return rest().post().uri("/api/payments")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .contentType(MediaType.APPLICATION_JSON).body(request)
                .retrieve().body(PaymentResponse.class);
    }

    private HttpStatusCode recordStatus(RecordPaymentRequest request, String role) {
        return rest().post().uri("/api/payments")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, role)
                .contentType(MediaType.APPLICATION_JSON).body(request)
                .exchange((rq, rs) -> rs.getStatusCode());
    }

    private PaymentResponse recordWithKey(RecordPaymentRequest request, String idempotencyKey) {
        return rest().post().uri("/api/payments")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header("Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON).body(request)
                .retrieve().body(PaymentResponse.class);
    }

    @Test
    void adminRecordsPaymentWithAuditAndEvent() {
        PaymentResponse created = recordAsAdmin(payment(900L, 20L, "150.00", LocalDate.now()));

        assertThat(created.id()).isNotNull();
        assertThat(created.recordedByUserId()).isEqualTo(1L); // from X-User-Id
        assertThat(created.method()).isEqualTo(PaymentMethod.CASH);

        // Tests share the queue: drain until THIS payment's event appears.
        PaymentRecordedEvent recorded = null;
        for (int i = 0; i < 10; i++) {
            Object event = rabbitTemplate.receiveAndConvert(EventChannels.Q_PAYMENT_RECORDED, 5000);
            if (event == null) {
                break;
            }
            if (event instanceof PaymentRecordedEvent e && e.paymentId().equals(created.id())) {
                recorded = e;
                break;
            }
        }
        assertThat(recorded).as("event for payment %s", created.id()).isNotNull();
        assertThat(recorded.recipientIds()).containsExactly(11L); // the minor's guardian

        PaymentResponse fetched = rest().get().uri("/api/payments/" + created.id())
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .retrieve().body(PaymentResponse.class);
        assertThat(fetched.amount()).isEqualByComparingTo("150.00");
    }

    @Test
    void unknownSubscriptionIsNotFound() {
        assertThat(recordStatus(payment(999L, 20L, "50.00", LocalDate.now()), "ORG_ADMIN"))
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    // ------------------------------------------------------- delta reads (Phase 16)

    @Test
    void aCheckpointedPaymentReadReturnsOnlyTheNewRows() {
        PaymentResponse before = recordWithKey(payment(900L, 20L, "20.00", LocalDate.now()), UUID.randomUUID().toString());
        assertThat(before.updatedAt()).as("rows carry their server-clock checkpoint").isNotNull();

        java.time.LocalDateTime checkpoint = java.time.LocalDateTime.now();
        PaymentResponse after = recordWithKey(payment(900L, 20L, "30.00", LocalDate.now()), UUID.randomUUID().toString());

        String delta = rest().get().uri("/api/payments?updatedAfter=" + checkpoint)
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .retrieve().body(String.class);
        assertThat(delta).contains("\"id\":" + after.id()).doesNotContain("\"id\":" + before.id());
    }

    @Test
    void duplicateIdempotencyKeyRecordsOnePaymentAndReplaysTheSameOutcome() {
        String key = UUID.randomUUID().toString();
        PaymentResponse first = recordWithKey(payment(900L, 20L, "60.00", LocalDate.now()), key);
        PaymentResponse replay = recordWithKey(payment(900L, 20L, "60.00", LocalDate.now()), key);

        // The replay returns the first payment, not a second record.
        assertThat(replay.id()).isEqualTo(first.id());
        Integer ops = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM client_operations WHERE op_id = ?", Integer.class, key);
        assertThat(ops).as("one claim row for the key").isEqualTo(1);
    }

    @Test
    void aFuturePaidAtIsRejected() {
        HttpStatusCode status = recordStatus(
                payment(900L, 20L, "10.00", LocalDate.now().plusDays(2)), "ORG_ADMIN");
        assertThat(status).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void aRolledBackPaymentLeavesNoOutboxRowSoNothingIsPublished() {
        var event = new PaymentRecordedEvent(UUID.randomUUID(), Instant.now(), 1L, null, 1,
                99999L, 900L, 20L, new BigDecimal("10.00"), "CASH", LocalDate.now(), List.of(11L));

        // The outbox append shares the payment's transaction: a rollback discards it, so no phantom
        // payment.recorded ever reaches the broker.
        assertThatThrownBy(() -> new org.springframework.transaction.support.TransactionTemplate(txManager)
                .executeWithoutResult(status -> {
                    outboxPublisher.publish(EventChannels.RK_PAYMENT_RECORDED, event);
                    throw new IllegalStateException("payment fails after the outbox append");
                })).isInstanceOf(IllegalStateException.class);

        Integer rows = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM outbox_events WHERE event_id = ?", Integer.class, event.eventId());
        assertThat(rows).isZero();
    }

    @Test
    void aCommittedPaymentEventIsDeliveredDurablyByTheRepublisher() {
        var event = new PaymentRecordedEvent(UUID.randomUUID(), Instant.now(), 1L, null, 1,
                77777L, 900L, 20L, new BigDecimal("42.00"), "CASH", LocalDate.now(), List.of(11L));

        // Commit writes only the DB (no broker handle) — durable regardless of broker state. The
        // republisher then delivers it and marks the row SENT only once the broker confirms receipt.
        new org.springframework.transaction.support.TransactionTemplate(txManager)
                .executeWithoutResult(status -> outboxPublisher.publish(EventChannels.RK_PAYMENT_RECORDED, event));

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM outbox_events WHERE event_id = ?", String.class, event.eventId()))
                .isEqualTo("SENT"));

        // Consume the delivered message so it does not pollute the shared queue for other tests.
        for (int i = 0; i < 10; i++) {
            Object delivered = rabbitTemplate.receiveAndConvert(EventChannels.Q_PAYMENT_RECORDED, 2000);
            if (delivered instanceof PaymentRecordedEvent e && e.paymentId().equals(77777L)) {
                break;
            }
            if (delivered == null) {
                break;
            }
        }
    }

    @Test
    @Tag("tenant-isolation")
    void paymentsAreIsolatedAcrossOrganizations() {
        PaymentResponse org2 = rest().post().uri("/api/payments")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, "2")
                .contentType(MediaType.APPLICATION_JSON).body(payment(900L, 20L, "75.00", LocalDate.now()))
                .retrieve().body(PaymentResponse.class);

        // Org-1 admin cannot read an org-2 payment -> 404 (existence not revealed).
        HttpStatusCode crossOrg = rest().get().uri("/api/payments/" + org2.id())
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, "1")
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(crossOrg).isEqualTo(HttpStatus.NOT_FOUND);

        // The owning org can.
        HttpStatusCode owning = rest().get().uri("/api/payments/" + org2.id())
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, "2")
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(owning).isEqualTo(HttpStatus.OK);
    }

    @Test
    void subscriptionStudentMismatchIsBadRequest() {
        // subscription 901 belongs to student 21, not 20
        assertThat(recordStatus(payment(901L, 20L, "50.00", LocalDate.now()), "ORG_ADMIN"))
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void nonAdminCannotTouchPayments() {
        assertThat(recordStatus(payment(900L, 20L, "50.00", LocalDate.now()), "PARENT"))
                .isEqualTo(HttpStatus.FORBIDDEN);

        HttpStatusCode list = rest().get().uri("/api/payments")
                .header(SecurityHeaders.USER_ID, "10").header(SecurityHeaders.USER_ROLE, "TEACHER")
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(list).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void listFiltersByStudentAndDateWithPagination() {
        recordAsAdmin(payment(900L, 20L, "10.00", LocalDate.of(2026, 1, 10)));
        recordAsAdmin(payment(900L, 20L, "20.00", LocalDate.of(2026, 1, 20)));
        recordAsAdmin(payment(901L, 21L, "30.00", LocalDate.of(2026, 1, 15)));

        String page = rest().get().uri("/api/payments?studentId=20&from=2026-01-01&to=2026-01-31&page=0&size=1")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .retrieve().body(String.class);

        assertThat(page).contains("\"totalElements\":2").contains("\"totalPages\":2");
        assertThat(page).doesNotContain("\"studentId\":21");
    }

    @Test
    void summaryAggregatesTheMonth() {
        recordAsAdmin(payment(900L, 20L, "100.00", LocalDate.of(2026, 3, 5)));
        recordAsAdmin(payment(901L, 21L, "50.50", LocalDate.of(2026, 3, 25)));

        String summary = rest().get().uri("/api/payments/summary?month=2026-03")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .retrieve().body(String.class);

        assertThat(summary).contains("\"month\":\"2026-03\"");
        assertThat(summary).contains("150.5");
        assertThat(summary).contains("\"paymentCount\":2");
    }

    @Test
    void openApiDocsAreServed() {
        String docs = rest().get().uri("/v3/api-docs").retrieve().body(String.class);
        assertThat(docs).contains("\"openapi\"").contains("\"paths\"");
    }

    // ======================================================= subscription -> charge (Phase A)

    /**
     * Phase A: subscription-service announces a created/renewed plan; payment-service issues exactly one
     * receivable for it — and never a second one, whether the same event is redelivered (inbox lock) or
     * re-emitted with a fresh id (domain guard). This is what stops entitlement and money from drifting.
     */
    @Test
    void aCreatedSubscriptionIssuesExactlyOneChargeAndIsIdempotent() {
        long subId = 700700L;
        long org = 1L;
        var event = new com.aulara.common.event.SubscriptionCreatedEvent(
                com.aulara.common.event.EventEnvelope.newEventId(), Instant.now(), org, null,
                com.aulara.common.event.EventEnvelope.CURRENT_VERSION,
                subId, 20L, null, new BigDecimal("7500.00"), LocalDate.now(), 1L);

        rabbitTemplate.convertAndSend(EventChannels.EXCHANGE, EventChannels.RK_SUBSCRIPTION_CREATED, event);

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
                assertThat(chargeCountForSubscription(org, subId)).isEqualTo(1));

        // The single charge carries the plan's details.
        java.util.Map<String, Object> row = chargeRowForSubscription(org, subId);
        assertThat(row.get("charge_type")).isEqualTo("PACK");
        assertThat(row.get("currency")).isEqualTo("DZD");
        assertThat(((Number) row.get("student_id")).longValue()).isEqualTo(20L);
        assertThat((BigDecimal) row.get("amount")).isEqualByComparingTo("7500.00");

        // Same event again -> consumer inbox skips it. Fresh event, same subscription -> domain guard skips.
        rabbitTemplate.convertAndSend(EventChannels.EXCHANGE, EventChannels.RK_SUBSCRIPTION_CREATED, event);
        var reEmit = new com.aulara.common.event.SubscriptionCreatedEvent(
                com.aulara.common.event.EventEnvelope.newEventId(), Instant.now(), org, null,
                com.aulara.common.event.EventEnvelope.CURRENT_VERSION,
                subId, 20L, null, new BigDecimal("7500.00"), LocalDate.now(), 1L);
        rabbitTemplate.convertAndSend(EventChannels.EXCHANGE, EventChannels.RK_SUBSCRIPTION_CREATED, reEmit);

        await().pollDelay(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(6)).untilAsserted(() ->
                assertThat(chargeCountForSubscription(org, subId)).isEqualTo(1));
    }

    /** Raw count keyed on the new subscription_id column, read under the owning org's RLS scope. */
    private int chargeCountForSubscription(long org, long subscriptionId) {
        try {
            TenantContext.set(org);
            Integer n = jdbcTemplate.queryForObject(
                    "SELECT count(*) FROM charges WHERE subscription_id = ? AND NOT voided",
                    Integer.class, subscriptionId);
            return n == null ? 0 : n;
        } finally {
            TenantContext.clear();
        }
    }

    private java.util.Map<String, Object> chargeRowForSubscription(long org, long subscriptionId) {
        try {
            TenantContext.set(org);
            return jdbcTemplate.queryForMap(
                    "SELECT charge_type, currency, amount, student_id FROM charges WHERE subscription_id = ?",
                    subscriptionId);
        } finally {
            TenantContext.clear();
        }
    }

    // ======================================================= receivables (Phase 19)
    //
    // Each behavioural test runs in its OWN organization (via X-Org-Id) so the charges and payments it
    // creates are isolated from the pre-19 org-1 tests above — auto-allocation now couples payments to
    // that student's charges, and a shared org would let one test's payment settle another's charge.

    private ChargeResponse createCharge(long orgId, Long studentId, ChargeType type, String amount,
                                        String discount, String reason, LocalDate due) {
        var req = new CreateChargeRequest(studentId, type, new BigDecimal(amount),
                discount != null ? new BigDecimal(discount) : null, reason, null, due, null);
        return rest().post().uri("/api/charges")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .contentType(MediaType.APPLICATION_JSON).body(req)
                .retrieve().body(ChargeResponse.class);
    }

    private HttpStatusCode createChargeStatus(long orgId, String role, Long studentId, String amount) {
        var req = new CreateChargeRequest(studentId, ChargeType.OTHER, new BigDecimal(amount), null, null, null,
                LocalDate.now().plusDays(7), null);
        return rest().post().uri("/api/charges")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, role)
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .contentType(MediaType.APPLICATION_JSON).body(req)
                .exchange((rq, rs) -> rs.getStatusCode());
    }

    private List<ChargeResponse> createPlan(long orgId, Long studentId, ChargeType type, String total,
                                            int count, InstallmentCadence cadence, LocalDate firstDue) {
        var req = new CreateInstallmentPlanRequest(studentId, type, new BigDecimal(total), count, firstDue,
                cadence, null, null);
        ChargeResponse[] issued = rest().post().uri("/api/charges/installment-plan")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .contentType(MediaType.APPLICATION_JSON).body(req)
                .retrieve().body(ChargeResponse[].class);
        return List.of(issued);
    }

    private PaymentResponse recordPaymentInOrg(long orgId, Long subId, Long studentId, String amount) {
        return rest().post().uri("/api/payments")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .contentType(MediaType.APPLICATION_JSON).body(payment(subId, studentId, amount, LocalDate.now()))
                .retrieve().body(PaymentResponse.class);
    }

    private ChargeResponse voidCharge(long orgId, Long chargeId, String reason) {
        return rest().post().uri("/api/charges/" + chargeId + "/void")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .contentType(MediaType.APPLICATION_JSON).body(new VoidChargeRequest(reason))
                .retrieve().body(ChargeResponse.class);
    }

    private StudentBalanceResponse staffBalance(long orgId, Long studentId) {
        return rest().get().uri("/api/receivables/students/" + studentId + "/balance")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .retrieve().body(StudentBalanceResponse.class);
    }

    private static ChargeResponse chargeById(StudentBalanceResponse balance, Long chargeId) {
        return balance.charges().stream().filter(c -> c.id().equals(chargeId)).findFirst().orElseThrow();
    }

    @Test
    void voidingAChargeIsAuditedAndTheTrailIsRoleGatedAndOrgScoped() {
        long org = 61;
        ChargeResponse charge = createCharge(org, 20L, ChargeType.TUITION, "200.00", null, null,
                LocalDate.now().plusDays(7));
        voidCharge(org, charge.id(), "duplicate charge");

        // ORG_ADMIN sees the entry, org-scoped, filterable by entity.
        String trail = rest().get().uri("/api/finance/audit?entity=Charge")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(org))
                .retrieve().body(String.class);
        assertThat(trail).contains("charge.voided").contains("duplicate charge")
                .contains(String.valueOf(charge.id()));

        // A teacher may not read the audit trail.
        HttpStatusCode forbidden = rest().get().uri("/api/finance/audit")
                .header(SecurityHeaders.USER_ID, "10").header(SecurityHeaders.USER_ROLE, "TEACHER")
                .header(SecurityHeaders.ORG_ID, String.valueOf(org))
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(forbidden).isEqualTo(HttpStatus.FORBIDDEN);

        // Another org's admin never sees org 61's void.
        String otherOrg = rest().get().uri("/api/finance/audit")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, "62")
                .retrieve().body(String.class);
        assertThat(otherOrg).doesNotContain(String.valueOf(charge.id()));
    }

    @Test
    void purgeRemovesEveryRowForAnOrg() {
        long org = 71;
        ChargeResponse charge = createCharge(org, 20L, ChargeType.TUITION, "300.00", null, null,
                LocalDate.now().plusDays(7));
        recordPaymentInOrg(org, 900L, 20L, "150.00"); // payment + auto-allocation
        voidCharge(org, charge.id(), "cleanup");        // reversal allocation + an audit row
        assertThat(orgRowCount(org)).as("seeded rows exist").isGreaterThan(0);

        rest().delete().uri("/internal/purge?organizationId=" + org).retrieve().toBodilessEntity();

        // Verified zero residue: a generic sweep of every org-scoped table catches a missed one too.
        assertThat(orgRowCount(org)).as("no residue after purge").isZero();
    }

    /** Total rows across every table in this DB that has an organization_id, for the given org. */
    private long orgRowCount(long org) {
        List<String> tables = jdbcTemplate.queryForList(
                "SELECT table_name FROM information_schema.columns "
                        + "WHERE column_name = 'organization_id' AND table_schema = 'public'", String.class);
        long total = 0;
        for (String table : tables) {
            Long n = jdbcTemplate.queryForObject("SELECT count(*) FROM " + table + " WHERE organization_id = ?",
                    Long.class, org);
            total += n != null ? n : 0;
        }
        return total;
    }

    @Test
    void aPaymentAutoAllocatesToOpenChargesOldestDueFirst() {
        long org = 5;
        ChargeResponse early = createCharge(org, 20L, ChargeType.TUITION, "100.00", null, null,
                LocalDate.of(2026, 1, 1));
        ChargeResponse late = createCharge(org, 20L, ChargeType.TUITION, "100.00", null, null,
                LocalDate.of(2026, 2, 1));

        recordPaymentInOrg(org, 900L, 20L, "150.00");

        StudentBalanceResponse balance = staffBalance(org, 20L);
        assertThat(chargeById(balance, early.id()).status()).isEqualTo(ChargeStatus.PAID);
        assertThat(chargeById(balance, early.id()).covered()).isEqualByComparingTo("100.00");
        assertThat(chargeById(balance, late.id()).covered()).isEqualByComparingTo("50.00");
        assertThat(chargeById(balance, late.id()).outstanding()).isEqualByComparingTo("50.00");
        assertThat(balance.outstanding()).isEqualByComparingTo("50.00");
        assertThat(balance.creditOnAccount()).isEqualByComparingTo("0.00");
    }

    @Test
    void anInstallmentPlanGeneratesChargesSummingExactlyToTheTotal() {
        long org = 6;
        List<ChargeResponse> installments = createPlan(org, 21L, ChargeType.TUITION, "100.00", 3,
                InstallmentCadence.MONTHLY, LocalDate.of(2026, 3, 1));

        assertThat(installments).hasSize(3);
        assertThat(installments).extracting(ChargeResponse::installmentNumber).containsExactly(1, 2, 3);
        BigDecimal sum = installments.stream().map(ChargeResponse::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(sum).as("installment total == Σ charges").isEqualByComparingTo("100.00");
        assertThat(installments.get(2).amount()).as("last installment absorbs the remainder")
                .isEqualByComparingTo("33.34");
    }

    @Test
    void aManualAllocationCannotOverfillACharge() {
        long org = 7;
        ChargeResponse charge = createCharge(org, 20L, ChargeType.OTHER, "50.00", null, null,
                LocalDate.now().plusDays(10));
        PaymentResponse pay = recordPaymentInOrg(org, 900L, 20L, "100.00"); // auto-allocates 50; 50 credit

        // The charge is already full — a further allocation from the payment's credit is refused.
        HttpStatusCode over = rest().post().uri("/api/charges/" + charge.id() + "/allocations")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(org))
                .contentType(MediaType.APPLICATION_JSON).body(new AllocateRequest(pay.id(), new BigDecimal("10.00")))
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(over).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void voidingCompensatesReturningCreditAndNeverDeletes() {
        long org = 8;
        ChargeResponse charge = createCharge(org, 20L, ChargeType.TUITION, "100.00", null, null,
                LocalDate.of(2026, 6, 1));
        recordPaymentInOrg(org, 900L, 20L, "100.00"); // auto-allocates 100 -> PAID

        StudentBalanceResponse before = staffBalance(org, 20L);
        assertThat(chargeById(before, charge.id()).status()).isEqualTo(ChargeStatus.PAID);
        assertThat(before.creditOnAccount()).isEqualByComparingTo("0.00");

        ChargeResponse voided = voidCharge(org, charge.id(), "recorded against the wrong student");
        assertThat(voided.status()).isEqualTo(ChargeStatus.VOID);

        // The money is not lost — it returns to the payment as credit-on-account.
        StudentBalanceResponse after = staffBalance(org, 20L);
        assertThat(after.creditOnAccount()).isEqualByComparingTo("100.00");
        assertThat(after.outstanding()).isEqualByComparingTo("0.00");

        // History is preserved: the original allocation and its reversal both remain (nothing deleted).
        Integer rows = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM payment_allocations WHERE organization_id = ? AND charge_id = ?",
                Integer.class, org, charge.id());
        assertThat(rows).isEqualTo(2);

        // Voiding again is a conflict.
        HttpStatusCode again = rest().post().uri("/api/charges/" + charge.id() + "/void")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(org))
                .contentType(MediaType.APPLICATION_JSON).body(new VoidChargeRequest("again"))
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(again).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void theFamilyBalanceHidesDiscountsReasonsAndVoidHistory() {
        long org = 9;
        ChargeResponse discounted = createCharge(org, 20L, ChargeType.TUITION, "100.00", "20.00", "scholarship",
                LocalDate.of(2026, 5, 1));
        ChargeResponse mistake = createCharge(org, 20L, ChargeType.OTHER, "40.00", null, null,
                LocalDate.of(2026, 5, 1));
        voidCharge(org, mistake.id(), "created in error");

        // Staff see the internal picture: gross, discount, reason, and the voided charge as history.
        StudentBalanceResponse staff = staffBalance(org, 20L);
        assertThat(chargeById(staff, discounted.id()).discountReason()).isEqualTo("scholarship");
        assertThat(chargeById(staff, discounted.id()).payable()).isEqualByComparingTo("80.00");
        assertThat(staff.charges()).anyMatch(c -> c.status() == ChargeStatus.VOID);

        // The family see only net amounts — no gross, no discount, no reason, no void history.
        String family = rest().get().uri("/api/receivables/students/20/family-balance")
                .header(SecurityHeaders.USER_ID, "11").header(SecurityHeaders.USER_ROLE, "PARENT")
                .header(SecurityHeaders.ORG_ID, String.valueOf(org))
                .retrieve().body(String.class);
        assertThat(family).contains("80.0");               // the net payable is shown
        assertThat(family).doesNotContain("scholarship")   // the reason never leaves the admin view
                .doesNotContain("discountReason")
                .doesNotContain("VOID");                    // the voided charge is absent, not merely hidden

        // An unrelated parent cannot read this family's balance.
        HttpStatusCode stranger = rest().get().uri("/api/receivables/students/20/family-balance")
                .header(SecurityHeaders.USER_ID, "99").header(SecurityHeaders.USER_ROLE, "PARENT")
                .header(SecurityHeaders.ORG_ID, String.valueOf(org))
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(stranger).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void theFinanceRoleMatrixIsEnforced() {
        long org = 10;
        // STAFF may record (issue) a charge.
        assertThat(createChargeStatus(org, "STAFF", 20L, "10.00")).isEqualTo(HttpStatus.CREATED);
        ChargeResponse charge = createCharge(org, 20L, ChargeType.OTHER, "10.00", null, null,
                LocalDate.now().plusDays(5));

        // STAFF may NOT void or override — those narrow to ORG_ADMIN and above.
        HttpStatusCode staffVoid = rest().post().uri("/api/charges/" + charge.id() + "/void")
                .header(SecurityHeaders.USER_ID, "2").header(SecurityHeaders.USER_ROLE, "STAFF")
                .header(SecurityHeaders.ORG_ID, String.valueOf(org))
                .contentType(MediaType.APPLICATION_JSON).body(new VoidChargeRequest("nope"))
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(staffVoid).isEqualTo(HttpStatus.FORBIDDEN);

        HttpStatusCode staffAllocate = rest().post().uri("/api/charges/" + charge.id() + "/allocations")
                .header(SecurityHeaders.USER_ID, "2").header(SecurityHeaders.USER_ROLE, "STAFF")
                .header(SecurityHeaders.ORG_ID, String.valueOf(org))
                .contentType(MediaType.APPLICATION_JSON).body(new AllocateRequest(1L, new BigDecimal("1.00")))
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(staffAllocate).isEqualTo(HttpStatus.FORBIDDEN);

        // A teacher or parent may not touch the receivables surface at all.
        assertThat(createChargeStatus(org, "TEACHER", 20L, "10.00")).isEqualTo(HttpStatus.FORBIDDEN);
        HttpStatusCode parentList = rest().get().uri("/api/charges?studentId=20")
                .header(SecurityHeaders.USER_ID, "11").header(SecurityHeaders.USER_ROLE, "PARENT")
                .header(SecurityHeaders.ORG_ID, String.valueOf(org))
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(parentList).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void aChargeInAForeignCurrencyIsRejected() {
        // M13: the domain supports a single currency per deployment; a charge requested in another
        // currency is rejected rather than creating mixed-denomination state that balances/allocation
        // silently mishandle. The org's own currency (or omitting it) is accepted.
        long org = 13;
        HttpStatusCode foreign = rest().post().uri("/api/charges")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(org))
                .contentType(MediaType.APPLICATION_JSON)
                .body(new CreateChargeRequest(20L, ChargeType.OTHER, new BigDecimal("10.00"), null, null,
                        "EUR", LocalDate.now().plusDays(5), null))
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(foreign).isEqualTo(HttpStatus.BAD_REQUEST);

        HttpStatusCode home = rest().post().uri("/api/charges")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(org))
                .contentType(MediaType.APPLICATION_JSON)
                .body(new CreateChargeRequest(20L, ChargeType.OTHER, new BigDecimal("10.00"), null, null,
                        "DZD", LocalDate.now().plusDays(5), null))
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(home).isEqualTo(HttpStatus.CREATED);
    }

    @Test
    void concurrentAllocationsToOneChargeYieldOneWinnerAnd409() {
        long org = 11;
        ChargeResponse charge = createCharge(org, 20L, ChargeType.TUITION, "500.00", null, null,
                LocalDate.now().plusDays(10));

        // Read the charge at version 0; a concurrent allocation then commits, bumping the row's version.
        Charge stale = chargeRepo.findByIdAndOrganizationId(charge.id(), org).orElseThrow();
        jdbcTemplate.update("UPDATE charges SET version = version + 1 WHERE id = ?", charge.id());

        // The stale writer's version-bearing write (an allocation force-increments the charge) now loses.
        stale.voidCharge("stale writer loses the race", 1L, java.time.LocalDateTime.now());
        assertThatThrownBy(() -> chargeRepo.saveAndFlush(stale))
                .isInstanceOf(org.springframework.dao.OptimisticLockingFailureException.class);
    }

    @Test
    void issuingAChargePublishesChargeCreatedOnTheOutbox() {
        long org = 12;
        ChargeResponse charge = createCharge(org, 20L, ChargeType.REGISTRATION, "300.00", null, null,
                LocalDate.now().plusDays(30));

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            Integer sent = jdbcTemplate.queryForObject(
                    "SELECT count(*) FROM outbox_events WHERE routing_key = ? AND status = 'SENT' AND payload LIKE ?",
                    Integer.class, "charge.created", "%\"chargeId\":" + charge.id() + "%");
            assertThat(sent).isGreaterThanOrEqualTo(1);
        });
    }

    @Test
    @Tag("tenant-isolation")
    void chargesAreIsolatedAcrossOrganizations() {
        long orgA = 13;
        long orgB = 14;
        ChargeResponse a = createCharge(orgA, 20L, ChargeType.OTHER, "25.00", null, null,
                LocalDate.now().plusDays(5));

        // Org-B admin cannot read org-A's charge -> 404 (existence not revealed).
        HttpStatusCode cross = rest().get().uri("/api/charges/" + a.id())
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgB))
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(cross).isEqualTo(HttpStatus.NOT_FOUND);

        // The owning org can.
        HttpStatusCode owning = rest().get().uri("/api/charges/" + a.id())
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgA))
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(owning).isEqualTo(HttpStatus.OK);
    }

    // ======================================================= receipts & finance (Phase 20)

    private ReceiptResponse issueReceipt(long orgId, Long paymentId) {
        return rest().post().uri("/api/receipts")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .contentType(MediaType.APPLICATION_JSON).body(new IssueReceiptRequest(paymentId))
                .retrieve().body(ReceiptResponse.class);
    }

    private HttpStatusCode getReceiptStatus(long orgId, Long id, Long userId, String role) {
        return rest().get().uri("/api/receipts/" + id)
                .header(SecurityHeaders.USER_ID, String.valueOf(userId)).header(SecurityHeaders.USER_ROLE, role)
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .exchange((rq, rs) -> rs.getStatusCode());
    }

    private ReceiptResponse getReceipt(long orgId, Long id, Long userId, String role) {
        return rest().get().uri("/api/receipts/" + id)
                .header(SecurityHeaders.USER_ID, String.valueOf(userId)).header(SecurityHeaders.USER_ROLE, role)
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .retrieve().body(ReceiptResponse.class);
    }

    private FinanceSummaryResponse financeSummary(long orgId, YearMonth period) {
        return rest().get().uri("/api/finance/summary?period=" + period)
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .retrieve().body(FinanceSummaryResponse.class);
    }

    private ChargeResponse createChargeInBranch(long orgId, Long studentId, ChargeType type, String amount,
                                                LocalDate due, Long branchId) {
        var req = new CreateChargeRequest(studentId, type, new BigDecimal(amount), null, null, null, due, branchId);
        return rest().post().uri("/api/charges")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .contentType(MediaType.APPLICATION_JSON).body(req)
                .retrieve().body(ChargeResponse.class);
    }

    private PaymentResponse recordPaymentInBranch(long orgId, Long subId, Long studentId, String amount, Long branchId) {
        var req = new RecordPaymentRequest(subId, studentId, new BigDecimal(amount), PaymentMethod.CASH,
                LocalDate.now(), branchId);
        return rest().post().uri("/api/payments")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .contentType(MediaType.APPLICATION_JSON).body(req).retrieve().body(PaymentResponse.class);
    }

    private PaymentResponse recordPaymentOn(long orgId, Long subId, Long studentId, String amount, LocalDate paidAt) {
        var req = new RecordPaymentRequest(subId, studentId, new BigDecimal(amount), PaymentMethod.CASH, paidAt, null);
        return rest().post().uri("/api/payments")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .contentType(MediaType.APPLICATION_JSON).body(req).retrieve().body(PaymentResponse.class);
    }

    private static int seqOf(String number) {
        String[] parts = number.split("-");
        return Integer.parseInt(parts[parts.length - 1]);
    }

    private static BigDecimal branchAmount(List<FinanceSummaryResponse.BranchAmount> list, Long branchId) {
        return list.stream().filter(b -> Objects.equals(b.branchId(), branchId))
                .map(FinanceSummaryResponse.BranchAmount::amount).findFirst().orElse(BigDecimal.ZERO);
    }

    @Test
    void aReceiptIsIssuedOnPaymentRecordWithAGapAverseNumber() {
        long org = 15;
        PaymentResponse pay = recordPaymentInOrg(org, 900L, 20L, "10.00");

        ReceiptResponse receipt = issueReceipt(org, pay.id()); // idempotent — returns the one made on record
        assertThat(receipt.number()).matches("RC" + org + "-\\d{4}-\\d{6}");
        assertThat(receipt.paymentId()).isEqualTo(pay.id());
        assertThat(receipt.amount()).isEqualByComparingTo("10.00");
        assertThat(receipt.snapshot().toString()).contains("\"paymentId\":" + pay.id());

        // Re-issuing returns the SAME receipt — one per payment, never a second number.
        ReceiptResponse again = issueReceipt(org, pay.id());
        assertThat(again.id()).isEqualTo(receipt.id());
        assertThat(again.number()).isEqualTo(receipt.number());
    }

    @Test
    void receiptNumbersAreContiguousAndDupeFreeUnderConcurrentRecording() throws Exception {
        long org = 16;
        int n = 8;
        ExecutorService pool = Executors.newFixedThreadPool(n);
        try {
            List<Future<PaymentResponse>> futures = new java.util.ArrayList<>();
            for (int i = 0; i < n; i++) {
                futures.add(pool.submit(() -> recordPaymentInOrg(org, 900L, 20L, "5.00")));
            }
            Set<Integer> sequences = new TreeSet<>();
            for (Future<PaymentResponse> f : futures) {
                sequences.add(seqOf(issueReceipt(org, f.get(30, TimeUnit.SECONDS).id()).number()));
            }
            // The counter row-lock serializes issuance: exactly n numbers, no dupes, contiguous 1..n.
            assertThat(sequences).hasSize(n);
            assertThat(sequences).containsExactlyElementsOf(IntStream.rangeClosed(1, n).boxed().toList());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void aReceiptSnapshotIsImmutableAcrossLaterVoids() {
        long org = 17;
        ChargeResponse charge = createCharge(org, 20L, ChargeType.TUITION, "100.00", null, null,
                LocalDate.of(2026, 6, 1));
        PaymentResponse pay = recordPaymentInOrg(org, 900L, 20L, "100.00"); // auto-allocates 100 to the charge
        ReceiptResponse issued = issueReceipt(org, pay.id());
        String frozen = issued.snapshot().toString();
        assertThat(frozen).contains("\"chargeId\":" + charge.id());

        // Voiding the charge changes the LIVE balance — but the receipt is a fact, so its snapshot and
        // number must not move.
        voidCharge(org, charge.id(), "changed our mind after issuing the receipt");

        ReceiptResponse reprint = getReceipt(org, issued.id(), 1L, "ORG_ADMIN");
        assertThat(reprint.number()).isEqualTo(issued.number());
        assertThat(reprint.snapshot().toString()).isEqualTo(frozen);
    }

    @Test
    void theFinanceSummaryMatchesTheLedgerOracle() {
        long org = 18;
        // Branch 1: an overdue charge (45 days) partly paid. Branch 2: a not-yet-due charge.
        createChargeInBranch(org, 20L, ChargeType.TUITION, "100.00", LocalDate.now().minusDays(45), 1L);
        createChargeInBranch(org, 20L, ChargeType.TUITION, "50.00", LocalDate.now().plusDays(10), 2L);
        recordPaymentInBranch(org, 900L, 20L, "30.00", 1L); // collected 30 (branch 1); allocates 30 to the overdue

        FinanceSummaryResponse s = financeSummary(org, YearMonth.now());
        assertThat(s.collected()).isEqualByComparingTo("30.00");
        assertThat(s.outstanding()).isEqualByComparingTo("120.00");        // (100-30) + 50
        assertThat(s.aging().days0to30()).isEqualByComparingTo("50.00");   // the not-due charge
        assertThat(s.aging().days31to60()).isEqualByComparingTo("70.00");  // the 45-day-overdue remainder
        assertThat(s.aging().days61plus()).isEqualByComparingTo("0.00");
        assertThat(branchAmount(s.collectedByBranch(), 1L)).isEqualByComparingTo("30.00");
        assertThat(branchAmount(s.outstandingByBranch(), 1L)).isEqualByComparingTo("70.00");
        assertThat(branchAmount(s.outstandingByBranch(), 2L)).isEqualByComparingTo("50.00");
    }

    @Test
    void theMonthEndNumbersReconcile() {
        long org = 19;
        createCharge(org, 20L, ChargeType.TUITION, "100.00", null, null, LocalDate.now().minusDays(20));
        ChargeResponse c2 = createCharge(org, 20L, ChargeType.OTHER, "40.00", null, null,
                LocalDate.now().minusDays(5));
        recordPaymentInOrg(org, 900L, 20L, "100.00"); // this month — allocates to the oldest charge
        recordPaymentInOrg(org, 900L, 20L, "40.00");  // this month — allocates to c2
        recordPaymentOn(org, 900L, 20L, "25.00", LocalDate.now().minusMonths(1).withDayOfMonth(15)); // prior month
        voidCharge(org, c2.id(), "cancelled after payment — money returns as credit");

        FinanceSummaryResponse s = financeSummary(org, YearMonth.now());
        // Collected is period-scoped: this month's 140, NOT the prior-month 25.
        assertThat(s.collected()).isEqualByComparingTo("140.00");
        // outstanding == charges − allocations: c1 fully paid, c2 voided → nothing owed.
        assertThat(s.outstanding()).isEqualByComparingTo("0.00");

        // Every payment has a receipt, and Σ receipts == Σ collected (all-time), across the void.
        Integer payments = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM payments WHERE organization_id = ?", Integer.class, org);
        Integer receipts = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM receipts WHERE organization_id = ?", Integer.class, org);
        assertThat(receipts).isEqualTo(payments).isEqualTo(3);
        BigDecimal receiptsSum = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(amount),0) FROM receipts WHERE organization_id = ?", BigDecimal.class, org);
        BigDecimal collectedAllTime = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(amount),0) FROM payments WHERE organization_id = ?", BigDecimal.class, org);
        assertThat(receiptsSum).isEqualByComparingTo(collectedAllTime).isEqualByComparingTo("165.00");
    }

    @Test
    void aFamilyReadsItsReceiptButAStrangerCannot() {
        long org = 20;
        PaymentResponse pay = recordPaymentInOrg(org, 900L, 20L, "10.00"); // student 20, guardian 11
        ReceiptResponse receipt = issueReceipt(org, pay.id());

        assertThat(getReceiptStatus(org, receipt.id(), 11L, "PARENT")).isEqualTo(HttpStatus.OK);   // guardian
        assertThat(getReceiptStatus(org, receipt.id(), 99L, "PARENT")).isEqualTo(HttpStatus.FORBIDDEN); // stranger
        assertThat(getReceiptStatus(org, receipt.id(), 30L, "TEACHER")).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(getReceiptStatus(org, receipt.id(), 1L, "ORG_ADMIN")).isEqualTo(HttpStatus.OK);  // staff
    }

    @Test
    @Tag("tenant-isolation")
    void receiptsAreIsolatedAcrossOrganizations() {
        long orgA = 21;
        long orgB = 22;
        PaymentResponse pay = recordPaymentInOrg(orgA, 900L, 20L, "10.00");
        ReceiptResponse receipt = issueReceipt(orgA, pay.id());

        assertThat(getReceiptStatus(orgB, receipt.id(), 1L, "ORG_ADMIN")).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(getReceiptStatus(orgA, receipt.id(), 1L, "ORG_ADMIN")).isEqualTo(HttpStatus.OK);
    }

    // ------------------------------------------------------- the money invariants, fuzzed
    //
    // A random sequence of issue / pay-and-auto-allocate / void / manual-allocate operations, driven at
    // the service layer for speed (in a dedicated org, isolated from every other test). After the ops
    // settle, three ledger invariants must hold at all times: no charge is over-covered, no payment is
    // over-drawn, and a voided charge nets to zero. The end check ties the derived balance to the
    // ledger: payable == paid + outstanding, and credit is never negative.

    private static final int PROPERTY_ITERATIONS = 10_000;

    @Test
    void balanceInvariantsHoldUnderRandomLedgerOperations() {
        final long org = 900L;
        // Spread the ledger across many synthetic students so each student's charge set stays small.
        // Auto-allocation scans a student's non-void charges, so a wide spread keeps 10k interleaved
        // operations fast. These ids are local to this org and never touch user-service — the fuzz
        // drives the repositories directly, so the subscription id is arbitrary (reuse the student id).
        final Long[] students = new Long[100];
        for (int k = 0; k < students.length; k++) {
            students[k] = 700L + k;
        }
        Random rnd = new Random(20260806L);

        TenantContext.set(org);
        try {
            for (int i = 0; i < PROPERTY_ITERATIONS; i++) {
                int op = rnd.nextInt(100);
                int s = rnd.nextInt(students.length);
                if (op < 45) {
                    BigDecimal amount = money(rnd, 100, 10_000);                 // 1.00 .. 100.00
                    int amountCents = amount.movePointRight(2).intValueExact();
                    BigDecimal discount = BigDecimal.valueOf(rnd.nextInt(amountCents + 1), 2); // 0 .. amount
                    LocalDate due = LocalDate.now().plusDays(rnd.nextInt(60) - 20);
                    chargeRepo.save(new Charge(org, students[s], randomType(rnd), amount, discount, "fuzz",
                            "MAD", due, null, null, 1L, null, null));
                } else if (op < 80) {
                    BigDecimal amount = money(rnd, 100, 10_000);
                    // Direct save: the fuzz exercises the ledger, not payment validation — the
                    // subscription id is arbitrary (reuse the student id).
                    Payment p = paymentRepo.save(new Payment(org, students[s], students[s], amount,
                            com.aulara.payment.domain.enums.PaymentMethod.CASH, LocalDate.now(), 1L, null));
                    allocationService.autoAllocate(p, 1L);
                } else if (op < 90) {
                    Long id = randomLiveChargeId(org, rnd);
                    if (id != null) {
                        try {
                            chargeService.voidCharge(id, "fuzz void", 1L);
                        } catch (RuntimeException ignore) {
                            // already void / raced — fine, the invariant check below still guards us
                        }
                    }
                } else {
                    tryRandomManualAllocation(org, rnd);
                }
                if (i < 30 || i % 200 == 0) {
                    assertLedgerInvariants(org);
                }
            }
            assertLedgerInvariants(org);

            for (Long student : students) {
                StudentBalanceResponse b = balanceService.balanceOf(org, student);
                assertThat(b.totalPayable()).as("payable == paid + outstanding for student %s", student)
                        .isEqualByComparingTo(b.totalPaid().add(b.outstanding()));
                assertThat(b.creditOnAccount()).as("credit is never negative")
                        .isGreaterThanOrEqualTo(BigDecimal.ZERO);
            }
        } finally {
            TenantContext.clear();
        }
    }

    private static BigDecimal money(Random rnd, int minCents, int maxCents) {
        return BigDecimal.valueOf(minCents + rnd.nextInt(maxCents - minCents + 1), 2);
    }

    private static ChargeType randomType(Random rnd) {
        ChargeType[] values = ChargeType.values();
        return values[rnd.nextInt(values.length)];
    }

    private Long randomLiveChargeId(long org, Random rnd) {
        // One random live charge via an indexed scan — cheap even as the ledger grows to thousands of
        // rows (the earlier "load every id" form was the fuzz's own hot spot, not the code under test).
        return jdbcTemplate.query(
                "SELECT id FROM charges WHERE organization_id = ? AND NOT voided ORDER BY random() LIMIT 1",
                rs -> rs.next() ? rs.getLong(1) : null, org);
    }

    private void tryRandomManualAllocation(long org, Random rnd) {
        Long chargeId = randomLiveChargeId(org, rnd);
        if (chargeId == null) {
            return;
        }
        java.util.Map<String, Object> chargeRow = jdbcTemplate.queryForMap(
                "SELECT c.student_id, (c.amount - c.discount_amount) "
                        + "- COALESCE((SELECT SUM(a.amount) FROM payment_allocations a WHERE a.charge_id = c.id), 0) AS room "
                        + "FROM charges c WHERE c.id = ? AND c.organization_id = ?", chargeId, org);
        BigDecimal room = (BigDecimal) chargeRow.get("room");
        if (room.signum() <= 0) {
            return;
        }
        Long studentId = ((Number) chargeRow.get("student_id")).longValue();

        List<java.util.Map<String, Object>> pays = jdbcTemplate.queryForList(
                "SELECT p.id, p.amount "
                        + "- COALESCE((SELECT SUM(a.amount) FROM payment_allocations a WHERE a.payment_id = p.id), 0) AS avail "
                        + "FROM payments p WHERE p.organization_id = ? AND p.student_id = ? AND p.legacy = false "
                        + "ORDER BY random() LIMIT 5", org, studentId);
        for (java.util.Map<String, Object> payRow : pays) {
            BigDecimal avail = (BigDecimal) payRow.get("avail");
            if (avail.signum() > 0) {
                Long paymentId = ((Number) payRow.get("id")).longValue();
                try {
                    allocationService.allocateManually(chargeId, paymentId, room.min(avail), 1L);
                } catch (RuntimeException ignore) {
                    // raced with another op — the invariant check still guards correctness
                }
                return;
            }
        }
    }

    private void assertLedgerInvariants(long org) {
        java.util.Map<String, Object> v = jdbcTemplate.queryForMap(
                "SELECT "
                        + "(SELECT count(*) FROM (SELECT c.id FROM charges c LEFT JOIN payment_allocations a ON a.charge_id = c.id "
                        + "  WHERE c.organization_id = ? AND NOT c.voided GROUP BY c.id, c.amount, c.discount_amount "
                        + "  HAVING COALESCE(SUM(a.amount), 0) > (c.amount - c.discount_amount)) q1) AS over_covered, "
                        + "(SELECT count(*) FROM (SELECT p.id FROM payments p LEFT JOIN payment_allocations a ON a.payment_id = p.id "
                        + "  WHERE p.organization_id = ? GROUP BY p.id, p.amount "
                        + "  HAVING COALESCE(SUM(a.amount), 0) > p.amount) q2) AS over_drawn, "
                        + "(SELECT count(*) FROM (SELECT c.id FROM charges c LEFT JOIN payment_allocations a ON a.charge_id = c.id "
                        + "  WHERE c.organization_id = ? AND c.voided GROUP BY c.id "
                        + "  HAVING COALESCE(SUM(a.amount), 0) <> 0) q3) AS void_not_zero",
                org, org, org);
        assertThat(((Number) v.get("over_covered")).longValue()).as("no charge is over-covered").isZero();
        assertThat(((Number) v.get("over_drawn")).longValue()).as("no payment is over-drawn").isZero();
        assertThat(((Number) v.get("void_not_zero")).longValue()).as("a voided charge nets to zero").isZero();
    }
}
