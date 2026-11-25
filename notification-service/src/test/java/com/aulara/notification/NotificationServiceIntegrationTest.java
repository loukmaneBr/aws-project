package com.aulara.notification;

import com.aulara.common.event.AttendanceMarkedEvent;
import com.aulara.common.event.ChangeRequestDecidedEvent;
import com.aulara.common.event.PaymentRecordedEvent;
import com.aulara.common.event.RenewalRequestedEvent;
import com.aulara.common.event.SessionCancelledEvent;
import com.aulara.common.event.SessionCreatedEvent;
import com.aulara.common.event.TeacherSubstitutedEvent;
import com.aulara.common.messaging.EventChannels;
import com.aulara.common.security.SecurityHeaders;
import com.aulara.notification.domain.Notification;
import com.aulara.notification.domain.enums.NotificationType;
import com.aulara.notification.domain.enums.RelatedEntityType;
import com.aulara.notification.dto.request.BroadcastRequest;
import com.aulara.notification.dto.request.UpdatePreferencesRequest;
import com.aulara.notification.repository.NotificationRepository;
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
import org.testcontainers.mongodb.MongoDBContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Full-flow test on real MongoDB + RabbitMQ (Testcontainers) with a stub user-service that
 * resolves the ADMIN audience to [1]. Events are published to the real exchange; assertions
 * await the persisted notification documents, then exercise the read/mark/broadcast/preference APIs.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"eureka.client.enabled=false"})
@Testcontainers
class NotificationServiceIntegrationTest {

    @Container
    static MongoDBContainer mongo = new MongoDBContainer("mongo:7");

    @Container
    static RabbitMQContainer rabbit = new RabbitMQContainer("rabbitmq:3-management-alpine")
            .withStartupTimeout(java.time.Duration.ofMinutes(4));

    static HttpServer stub;

    static {
        try {
            stub = HttpServer.create(new InetSocketAddress(0), 0);
            stub.createContext("/api/users/ids", exchange -> {
                String q = exchange.getRequestURI().getQuery();
                respond(exchange, 200, q != null && q.contains("ORG_ADMIN") ? "[1]" : "[]");
            });
            stub.start();
        } catch (IOException e) {
            throw new IllegalStateException("could not start stub", e);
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
        // Boot 4: the driver URI moved to spring.mongodb.uri (spring.data.mongodb.uri no longer binds).
        registry.add("spring.mongodb.uri", () -> mongo.getReplicaSetUrl("notification_db"));
        registry.add("spring.rabbitmq.host", rabbit::getHost);
        registry.add("spring.rabbitmq.port", rabbit::getAmqpPort);
        registry.add("spring.rabbitmq.username", rabbit::getAdminUsername);
        registry.add("spring.rabbitmq.password", rabbit::getAdminPassword);
        registry.add("spring.cloud.discovery.client.simple.instances.user-service[0].uri",
                () -> "http://localhost:" + stub.getAddress().getPort());
    }

    @Autowired
    private Environment environment;
    @Autowired
    private RabbitTemplate rabbitTemplate;
    @Autowired
    private NotificationRepository repository;
    @Autowired
    private org.springframework.data.mongodb.core.MongoTemplate mongoTemplate;

    private RestClient rest() {
        return RestClient.builder()
                .baseUrl("http://localhost:" + environment.getProperty("local.server.port"))
                .requestFactory(new JdkClientHttpRequestFactory())
                .build();
    }

    private void publish(String routingKey, Object event) {
        rabbitTemplate.convertAndSend(EventChannels.EXCHANGE, routingKey, event);
    }

    private String listFor(String userId, String query) {
        return rest().get().uri("/api/notifications" + query)
                .header(SecurityHeaders.USER_ID, userId).header(SecurityHeaders.USER_ROLE, "PARENT")
                .retrieve().body(String.class);
    }

    private void awaitNotification(Long recipientId, String titleFragment) {
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(repository.findByRecipientUserIdAndReadFalse(recipientId))
                        .anySatisfy(n -> assertThat(n.getTitle()).contains(titleFragment)));
    }

    // --------------------------------------------------------- retention (Phase 26)

    @Test
    void notificationsHaveARetentionTtlIndex() {
        boolean ttlPresent = mongoTemplate.indexOps(Notification.class).getIndexInfo().stream()
                .anyMatch(index -> "ttl_notifications_created_at".equals(index.getName())
                        && index.getExpireAfter().isPresent());
        assertThat(ttlPresent).as("TTL index on notifications.createdAt").isTrue();
    }

    // ------------------------------------------------------------ consumers

    @Test
    void absenceAlertsTheGuardiansOnly() {
        publish(EventChannels.RK_ATTENDANCE_MARKED, new AttendanceMarkedEvent(501L, 20L, List.of(111L), "ABSENT"));
        publish(EventChannels.RK_ATTENDANCE_MARKED, new AttendanceMarkedEvent(502L, 21L, List.of(112L), "PRESENT"));

        awaitNotification(111L, "Absence recorded");
        // PRESENT never notifies
        assertThat(repository.findByRecipientUserIdAndReadFalse(112L)).isEmpty();
    }

    @Test
    void sessionCreatedNotifiesTheTeacher() {
        publish(EventChannels.RK_SESSION_CREATED,
                new SessionCreatedEvent(601L, 100L, "English B2", 210L, LocalDateTime.now().plusDays(1)));
        awaitNotification(210L, "New session assigned");
    }

    @Test
    void cancellationFansOutToAllRecipients() {
        publish(EventChannels.RK_SESSION_CANCELLED, new SessionCancelledEvent(
                602L, 100L, "English B2", LocalDateTime.now().plusDays(2), List.of(121L, 122L, 123L)));
        awaitNotification(121L, "Session cancelled");
        awaitNotification(122L, "Session cancelled");
        awaitNotification(123L, "Session cancelled");
    }

    @Test
    void substitutionNotifiesTheRosterAndBothTeachers() {
        // recipientIds carry the fan-out: a roster member (651) plus the outgoing (652) and incoming (653).
        // Ids are unique to this test so they never inflate another test's unread-count assertion.
        publish(EventChannels.RK_TEACHER_SUBSTITUTED, new TeacherSubstitutedEvent(
                660L, 100L, "English B2", 652L, 653L, LocalDateTime.now().plusDays(3), List.of(651L, 652L, 653L)));
        awaitNotification(651L, "Teacher change");
        awaitNotification(652L, "Teacher change");
        awaitNotification(653L, "Teacher change");
    }

    @Test
    void changeRequestDecisionReachesTheTeacher() {
        publish(EventChannels.RK_CHANGE_REQUEST_DECIDED,
                new ChangeRequestDecidedEvent(9L, 603L, 100L, "English B2", 220L, "CANCEL", "REJECTED"));
        awaitNotification(220L, "Change request rejected");
    }

    @Test
    void renewalRequestGoesToTheAdminAudience() {
        publish(EventChannels.RK_SUBSCRIPTION_RENEWAL_REQUESTED, new RenewalRequestedEvent(5L, 900L, 20L, 130L));
        awaitNotification(1L, "Renewal requested"); // admin id resolved via the stub
    }

    @Test
    void paymentNotifiesPayerAndAdmins() {
        publish(EventChannels.RK_PAYMENT_RECORDED, new PaymentRecordedEvent(
                7L, 900L, 20L, new BigDecimal("150.00"), "CASH", LocalDate.now(), List.of(141L)));
        awaitNotification(141L, "Payment recorded");
        awaitNotification(1L, "Payment recorded");
    }

    @Test
    void exactMessageRedeliveryPostsTheBellOnce() {
        // The identical message — same eventId — delivered twice. The inbox skips the second, so the
        // recipient ends with exactly one bell row rather than a duplicate (Scenario L, closed).
        var event = new SessionCancelledEvent(
                607L, 100L, "Physics L3", LocalDateTime.now().plusDays(6), List.of(191L));
        publish(EventChannels.RK_SESSION_CANCELLED, event);
        awaitNotification(191L, "Session cancelled");
        publish(EventChannels.RK_SESSION_CANCELLED, event);

        await().pollDelay(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(repository.countByRecipientUserIdAndReadFalse(191L)).isEqualTo(1));
    }

    @Test
    void aCorrectedAttendanceNotifiesTheFamilyWithoutLeakingTheInternalReason() {
        publish(EventChannels.RK_ATTENDANCE_CORRECTED, new com.aulara.common.event.AttendanceCorrectedEvent(
                java.util.UUID.randomUUID(), 620L, 30L, "PRESENT", "ABSENT", 1L, List.of(199L)));

        awaitNotification(199L, "Attendance updated");

        // The correction's reason is internal audit detail: it is not on the event, so it cannot
        // reach a guardian-facing message.
        assertThat(repository.findByRecipientUserIdAndReadFalse(199L))
                .anySatisfy(n -> assertThat(n.getMessage()).contains("absent").doesNotContain("wrong student"));
    }

    // ------------------------------------------------------------- read API

    @Test
    void readApiIsSelfScopedWithUnreadCountAndMarking() {
        publish(EventChannels.RK_SESSION_CANCELLED, new SessionCancelledEvent(
                604L, 100L, "Maths L1", LocalDateTime.now().plusDays(3), List.of(151L)));
        awaitNotification(151L, "Session cancelled");

        String unread = rest().get().uri("/api/notifications/unread-count")
                .header(SecurityHeaders.USER_ID, "151").header(SecurityHeaders.USER_ROLE, "PARENT")
                .retrieve().body(String.class);
        assertThat(unread).contains("\"unread\":1");

        String page = listFor("151", "?unread=true");
        assertThat(page).contains("Session cancelled").contains("\"totalElements\":1");
        String id = page.replaceAll(".*\"id\":\"([a-f0-9]+)\".*", "$1");

        // another user cannot mark it
        HttpStatusCode stranger = rest().post().uri("/api/notifications/" + id + "/read")
                .header(SecurityHeaders.USER_ID, "999").header(SecurityHeaders.USER_ROLE, "PARENT")
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(stranger).isEqualTo(HttpStatus.FORBIDDEN);

        // the owner can
        rest().post().uri("/api/notifications/" + id + "/read")
                .header(SecurityHeaders.USER_ID, "151").header(SecurityHeaders.USER_ROLE, "PARENT")
                .retrieve().toBodilessEntity();
        assertThat(rest().get().uri("/api/notifications/unread-count")
                .header(SecurityHeaders.USER_ID, "151").header(SecurityHeaders.USER_ROLE, "PARENT")
                .retrieve().body(String.class)).contains("\"unread\":0");
    }

    @Test
    @Tag("tenant-isolation")
    void bellReadsAreTenantScopedAndCrossTenantIsInvisible() {
        // Same recipient id, two organizations: the org predicate — not the user id — must decide.
        repository.save(new Notification(1L, 700L, NotificationType.INFO,
                "Org one bulletin", "for the first center", RelatedEntityType.BROADCAST, null));
        Notification orgTwo = repository.save(new Notification(2L, 700L, NotificationType.INFO,
                "Org two bulletin", "for the second center", RelatedEntityType.BROADCAST, null));

        String seenByOrgOne = rest().get().uri("/api/notifications")
                .header(SecurityHeaders.USER_ID, "700").header(SecurityHeaders.USER_ROLE, "PARENT")
                .header(SecurityHeaders.ORG_ID, "1").retrieve().body(String.class);
        assertThat(seenByOrgOne).contains("Org one bulletin").doesNotContain("Org two bulletin");

        String seenByOrgTwo = rest().get().uri("/api/notifications")
                .header(SecurityHeaders.USER_ID, "700").header(SecurityHeaders.USER_ROLE, "PARENT")
                .header(SecurityHeaders.ORG_ID, "2").retrieve().body(String.class);
        assertThat(seenByOrgTwo).contains("Org two bulletin").doesNotContain("Org one bulletin");

        // The org-two record is invisible to an org-one caller — a 404, never a leak or a 403.
        HttpStatusCode crossTenant = rest().post().uri("/api/notifications/" + orgTwo.getId() + "/read")
                .header(SecurityHeaders.USER_ID, "700").header(SecurityHeaders.USER_ROLE, "PARENT")
                .header(SecurityHeaders.ORG_ID, "1").exchange((rq, rs) -> rs.getStatusCode());
        assertThat(crossTenant).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void markAllReadClearsTheBadge() {
        publish(EventChannels.RK_SESSION_CANCELLED, new SessionCancelledEvent(
                605L, 100L, "Chem L2", LocalDateTime.now().plusDays(4), List.of(161L)));
        publish(EventChannels.RK_SESSION_CANCELLED, new SessionCancelledEvent(
                606L, 100L, "Chem L2", LocalDateTime.now().plusDays(5), List.of(161L)));
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(repository.countByRecipientUserIdAndReadFalse(161L)).isEqualTo(2));

        String result = rest().post().uri("/api/notifications/read-all")
                .header(SecurityHeaders.USER_ID, "161").header(SecurityHeaders.USER_ROLE, "PARENT")
                .retrieve().body(String.class);
        assertThat(result).contains("\"updated\":2");
        assertThat(repository.countByRecipientUserIdAndReadFalse(161L)).isZero();
    }

    // ------------------------------------------------------- delta reads (Phase 16)

    @Test
    void theBellDeltaReportsRowsThatBecameReadNotJustNewOnes() {
        publish(EventChannels.RK_SESSION_CANCELLED, new SessionCancelledEvent(
                630L, 100L, "Delta L1", LocalDateTime.now().plusDays(8), List.of(210L)));
        awaitNotification(210L, "Session cancelled");

        java.time.LocalDateTime checkpoint = java.time.LocalDateTime.now();
        String quiet = rest().get().uri("/api/notifications?updatedAfter=" + checkpoint)
                .header(SecurityHeaders.USER_ID, "210").header(SecurityHeaders.USER_ROLE, "PARENT")
                .retrieve().body(String.class);
        assertThat(quiet).contains("\"totalElements\":0");

        // Marking it read is a CHANGE, and a sync client must learn about it — so the delta reports
        // the row even though nothing new arrived.
        rest().post().uri("/api/notifications/read-all")
                .header(SecurityHeaders.USER_ID, "210").header(SecurityHeaders.USER_ROLE, "PARENT")
                .retrieve().toBodilessEntity();

        String afterRead = rest().get().uri("/api/notifications?updatedAfter=" + checkpoint)
                .header(SecurityHeaders.USER_ID, "210").header(SecurityHeaders.USER_ROLE, "PARENT")
                .retrieve().body(String.class);
        assertThat(afterRead).contains("Session cancelled").contains("\"read\":true");
    }

    // ------------------------------------------------------------ broadcast & prefs

    @Test
    void adminBroadcastReachesResolvedAudience() {
        String result = rest().post().uri("/api/notifications/broadcast")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new BroadcastRequest(null, List.of(com.aulara.common.security.Role.ORG_ADMIN),
                        List.of(171L, 172L), null, "Center closed Friday", "The center is closed this Friday."))
                .retrieve().body(String.class);
        assertThat(result).contains("\"recipients\":3"); // admins [1] + explicit [171, 172]
        awaitNotification(171L, "Center closed");
        awaitNotification(1L, "Center closed");

        HttpStatusCode nonAdmin = rest().post().uri("/api/notifications/broadcast")
                .header(SecurityHeaders.USER_ID, "9").header(SecurityHeaders.USER_ROLE, "TEACHER")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new BroadcastRequest(Boolean.TRUE, null, null, null, "x", "y"))
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(nonAdmin).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void preferencesDefaultOnAndUpdatePartially() {
        String defaults = rest().get().uri("/api/notifications/preferences")
                .header(SecurityHeaders.USER_ID, "181").header(SecurityHeaders.USER_ROLE, "TEACHER")
                .retrieve().body(String.class);
        assertThat(defaults).contains("\"pushEnabled\":true").contains("\"emailEnabled\":true");

        String updated = rest().put().uri("/api/notifications/preferences")
                .header(SecurityHeaders.USER_ID, "181").header(SecurityHeaders.USER_ROLE, "TEACHER")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new UpdatePreferencesRequest(null, false, null, null))
                .retrieve().body(String.class);
        assertThat(updated).contains("\"pushEnabled\":false").contains("\"emailEnabled\":true");
    }

    @Test
    void openApiDocsAreServed() {
        String docs = rest().get().uri("/v3/api-docs").retrieve().body(String.class);
        assertThat(docs).contains("\"openapi\"").contains("\"paths\"");
    }
}
