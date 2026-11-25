package com.aulara.session;

import com.aulara.common.event.AttendanceMarkedEvent;
import com.aulara.common.event.ChangeRequestDecidedEvent;
import com.aulara.common.event.OrganizationCreatedEvent;
import com.aulara.common.event.SessionCancelledEvent;
import com.aulara.common.event.SessionCreatedEvent;
import com.aulara.common.event.SessionRescheduledEvent;
import com.aulara.common.messaging.EventChannels;
import com.aulara.common.security.SecurityHeaders;
import com.aulara.session.domain.enums.AttendanceStatus;
import com.aulara.session.domain.enums.ChangeRequestType;
import com.aulara.session.domain.enums.SessionStatus;
import com.aulara.session.domain.entity.BranchRef;
import com.aulara.session.domain.entity.GenerationLedger;
import com.aulara.session.domain.entity.Session;
import com.aulara.session.domain.enums.GenerationOutcome;
import com.aulara.session.dto.request.CreateChangeRequestRequest;
import com.aulara.session.dto.request.CreateHolidayRequest;
import com.aulara.session.dto.request.CreateRoomRequest;
import com.aulara.session.dto.request.CreateSessionRequest;
import com.aulara.session.dto.request.CreateTemplateRequest;
import com.aulara.session.dto.request.MarkAttendanceRequest;
import com.aulara.session.dto.request.RescheduleRequest;
import com.aulara.session.dto.request.SubstituteRequest;
import com.aulara.session.dto.request.UpdateRoomRequest;
import com.aulara.session.dto.request.UpdateTemplateRequest;
import com.aulara.session.dto.response.AttendanceView;
import com.aulara.session.dto.response.AvailabilityResponse;
import com.aulara.session.dto.response.ChangeRequestResponse;
import com.aulara.session.dto.response.GenerationLedgerResponse;
import com.aulara.session.dto.response.GenerationRunSummary;
import com.aulara.session.dto.response.HolidayResponse;
import com.aulara.session.dto.response.RoomResponse;
import com.aulara.session.dto.response.ScheduleConflictResponse;
import com.aulara.session.dto.response.SessionResponse;
import com.aulara.session.dto.response.TeacherLoadResponse;
import com.aulara.session.dto.response.TemplateResponse;
import com.aulara.session.repository.BranchRefRepository;
import com.aulara.session.repository.GenerationLedgerRepository;
import com.aulara.session.repository.OrganizationRefRepository;
import com.aulara.session.repository.SessionRepository;
import com.aulara.session.service.HolidayService;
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
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Full-flow test on real PostgreSQL + RabbitMQ (Testcontainers) with stubbed course- and
 * user-services (one embedded HttpServer serving both APIs, resolved via Spring Cloud simple
 * discovery). Both service ids point at the same stub.
 *
 * <p>Stub data:
 * course 100 -> teacher 10, name "English B2", roster [20, 21];
 * student 20 -> recipients [11] (minor, guardian 11), enrolled in [100];
 * student 21 -> recipients [21] (adult), enrolled in [100];
 * parent 11 -> children [20]; student 22 -> enrolled in [] (nothing).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"eureka.client.enabled=false", "spring.jpa.hibernate.ddl-auto=validate",
                // Phase C: exercise strict entitlement mode here; production defaults to allow-and-flag (D2).
                "aulara.attendance.enforce-entitlement=true",
                // Phase L: exercise availability enforcement (a teacher with no windows stays unconstrained).
                "aulara.scheduling.enforce-availability=true"})
@Testcontainers
class SessionServiceIntegrationTest {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Container
    static RabbitMQContainer rabbit = new RabbitMQContainer("rabbitmq:3-management-alpine")
            .withStartupTimeout(java.time.Duration.ofMinutes(4));

    static HttpServer stub;

    static {
        try {
            stub = HttpServer.create(new InetSocketAddress(0), 0);
            stub.createContext("/api/", SessionServiceIntegrationTest::route);
            stub.start();
        } catch (IOException e) {
            throw new IllegalStateException("could not start stub", e);
        }
    }

    private static void route(HttpExchange exchange) throws IOException {
        String p = exchange.getRequestURI().getPath();
        // The ids the tests pass as the session's/template's first arg are GROUP ids now. Group 100 runs
        // course 100 (teacher 10, branch 7); group 101 runs course 101 (teacher 11, branch 7) — a second
        // group in the same branch with a DIFFERENT teacher, so a room conflict can be tested without a
        // teacher conflict firing first (Phase 21). Each group's roster is [20, 21].
        if (p.equals("/api/groups/100")) {
            respond(exchange, 200, "{\"id\":100,\"courseId\":100,\"name\":\"English B2\",\"teacherId\":10,"
                    + "\"capacity\":12,\"branchId\":7,\"status\":\"ACTIVE\",\"enrolledCount\":2}");
        } else if (p.equals("/api/groups/101")) {
            respond(exchange, 200, "{\"id\":101,\"courseId\":101,\"name\":\"Physics\",\"teacherId\":11,"
                    + "\"capacity\":10,\"branchId\":7,\"status\":\"ACTIVE\",\"enrolledCount\":0}");
        } else if (p.equals("/api/groups/100/roster-ids") || p.equals("/api/groups/101/roster-ids")) {
            respond(exchange, 200, "[20,21]");
        } else if (p.equals("/api/courses/100")) {
            respond(exchange, 200, "{\"id\":100,\"name\":\"English B2\",\"branchId\":7,\"status\":\"ACTIVE\","
                    + "\"enrolledCount\":2}");
        } else if (p.equals("/api/courses/101")) {
            respond(exchange, 200, "{\"id\":101,\"name\":\"Physics\",\"branchId\":7,\"status\":\"ACTIVE\","
                    + "\"enrolledCount\":0}");
        } else if (p.equals("/api/students/20/group-ids") || p.equals("/api/students/21/group-ids")) {
            respond(exchange, 200, "[100]");
        } else if (p.matches("/api/students/\\d+/group-ids")) {
            respond(exchange, 200, "[]");
        } else if (p.equals("/api/users/students/20/parent")) {
            respond(exchange, 200, "{\"studentId\":20,\"recipientIds\":[11]}");
        } else if (p.equals("/api/users/students/21/parent")) {
            respond(exchange, 200, "{\"studentId\":21,\"recipientIds\":[21]}");
        } else if (p.equals("/api/users/students/recipients")) {
            // H2 batch recipients: ids=20&ids=21... -> same per-student mapping as .../parent above
            // (student 20 is a minor with guardian 11; others are adults and are their own recipient).
            StringBuilder arr = new StringBuilder("[");
            boolean first = true;
            for (Long id : idsParam(exchange)) {
                arr.append(first ? "" : ",").append("{\"studentId\":").append(id)
                        .append(",\"recipientIds\":").append(id == 20L ? "[11]" : "[" + id + "]").append("}");
                first = false;
            }
            respond(exchange, 200, arr.append(']').toString());
        } else if (p.equals("/api/users/names")) {
            // H2 batch names: ids=20&ids=21... -> {"20":"User 20",...} (same naming as GET /api/users/{id}).
            StringBuilder obj = new StringBuilder("{");
            boolean first = true;
            for (Long id : idsParam(exchange)) {
                obj.append(first ? "" : ",").append('"').append(id).append("\":\"User ").append(id).append('"');
                first = false;
            }
            respond(exchange, 200, obj.append('}').toString());
        } else if (p.equals("/api/users/parents/11/children")) {
            respond(exchange, 200, "[{\"studentId\":20,\"name\":\"Kid Twenty\",\"type\":\"MINOR\"}]");
        } else if (p.matches("/api/users/parents/\\d+/children")) {
            respond(exchange, 200, "[]");
        } else if (p.equals("/api/subscriptions/student/20")) {
            respond(exchange, 200, "{\"id\":900,\"studentId\":20,\"sessionsLeft\":5,\"status\":\"ACTIVE\"}");
        } else if (p.equals("/api/subscriptions/student/21")) {
            respond(exchange, 200, "{\"id\":901,\"studentId\":21,\"sessionsLeft\":0,\"status\":\"EXPIRED\"}");
        } else if (p.matches("/api/subscriptions/student/\\d+")) {
            respond(exchange, 404, "{\"status\":404,\"message\":\"no subscription\"}");
        } else if (p.matches("/api/users/\\d+")) {
            String uid = p.substring(p.lastIndexOf('/') + 1);
            respond(exchange, 200, "{\"id\":" + uid + ",\"name\":\"User " + uid + "\",\"email\":\"u" + uid
                    + "@aulara.test\",\"phone\":\"0600\",\"role\":\"STUDENT\",\"status\":\"ACTIVE\"}");
        } else if (p.startsWith("/api/groups/")) {
            respond(exchange, 404, "{\"status\":404,\"message\":\"group not found\"}");
        } else if (p.startsWith("/api/courses/")) {
            respond(exchange, 404, "{\"status\":404,\"message\":\"course not found\"}");
        } else {
            respond(exchange, 200, "[]");
        }
    }

    /** Parses a repeated-or-comma {@code ids} query param into longs (for the H2 batch endpoints). */
    private static java.util.List<Long> idsParam(HttpExchange exchange) {
        java.util.List<Long> ids = new java.util.ArrayList<>();
        String query = exchange.getRequestURI().getQuery();
        if (query != null) {
            for (String pair : query.split("&")) {
                int eq = pair.indexOf('=');
                if (eq > 0 && pair.substring(0, eq).equals("ids")) {
                    for (String one : pair.substring(eq + 1).split(",")) {
                        try {
                            ids.add(Long.valueOf(one.trim()));
                        } catch (NumberFormatException ignored) {
                            // skip a malformed id
                        }
                    }
                }
            }
        }
        return ids;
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
        registry.add("spring.cloud.discovery.client.simple.instances.course-service[0].uri", () -> base);
        registry.add("spring.cloud.discovery.client.simple.instances.user-service[0].uri", () -> base);
        registry.add("spring.cloud.discovery.client.simple.instances.subscription-service[0].uri", () -> base);
    }

    @Autowired
    private Environment environment;
    @Autowired
    private RabbitTemplate rabbitTemplate;
    @Autowired
    private OrganizationRefRepository organizationRefs;
    @Autowired
    private BranchRefRepository branchRefs;
    @Autowired
    private HolidayService holidayService;
    @Autowired
    private GenerationLedgerRepository ledgerRepo;
    @Autowired
    private SessionRepository sessionRepo;

    private RestClient rest() {
        return RestClient.builder()
                .baseUrl("http://localhost:" + environment.getProperty("local.server.port"))
                .requestFactory(new JdkClientHttpRequestFactory())
                .build();
    }

    private SessionResponse createSession(LocalDateTime start) {
        return rest().post().uri("/api/sessions")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new CreateSessionRequest(100L, start, start.plusHours(1), null, null))
                .retrieve().body(SessionResponse.class);
    }

    private SessionResponse createSessionInOrg(long orgId, LocalDateTime start) {
        return rest().post().uri("/api/sessions")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .contentType(MediaType.APPLICATION_JSON)
                .body(new CreateSessionRequest(100L, start, start.plusHours(1), null, null))
                .retrieve().body(SessionResponse.class);
    }

    private void seedOrgAndWait(long id, String slug, String timezone) throws InterruptedException {
        rabbitTemplate.convertAndSend(EventChannels.EXCHANGE, EventChannels.RK_ORGANIZATION_CREATED,
                new OrganizationCreatedEvent(id, slug, slug, timezone, "ACTIVE"));
        for (int i = 0; i < 50; i++) {
            if (organizationRefs.findById(id).isPresent()) {
                return;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("organization ref " + id + " was not consumed into the read-model");
    }

    private SessionResponse getAs(Long id, String userId, String role) {
        return rest().get().uri("/api/sessions/" + id)
                .header(SecurityHeaders.USER_ID, userId).header(SecurityHeaders.USER_ROLE, role)
                .retrieve().body(SessionResponse.class);
    }

    // ------------------------------------------------ teacher availability & load (Phase L)

    @Test
    void teacherAvailabilityCrudReplacesTheWholeSet() {
        AvailabilityResponse[] set = rest().put().uri("/api/sessions/teachers/777/availability")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"slots\":[{\"dayOfWeek\":2,\"startTime\":\"08:00:00\",\"endTime\":\"10:00:00\"},"
                        + "{\"dayOfWeek\":4,\"startTime\":\"13:00:00\",\"endTime\":\"17:00:00\"}]}")
                .retrieve().body(AvailabilityResponse[].class);
        assertThat(set).hasSize(2);

        AvailabilityResponse[] read = rest().get().uri("/api/sessions/teachers/777/availability")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .retrieve().body(AvailabilityResponse[].class);
        assertThat(read).extracting(AvailabilityResponse::dayOfWeek).containsExactlyInAnyOrder(2, 4);

        // Replacing with a single window clears the previous two.
        rest().put().uri("/api/sessions/teachers/777/availability")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"slots\":[{\"dayOfWeek\":1,\"startTime\":\"09:00:00\",\"endTime\":\"12:00:00\"}]}")
                .retrieve().toBodilessEntity();
        AvailabilityResponse[] afterReplace = rest().get().uri("/api/sessions/teachers/777/availability")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .retrieve().body(AvailabilityResponse[].class);
        assertThat(afterReplace).hasSize(1);
    }

    @Test
    void aSessionOutsideTeacherAvailabilityIsRejectedWhenEnforced() {
        // Teacher 10 (course 100) works Mondays 09:00-12:00.
        rest().put().uri("/api/sessions/teachers/10/availability")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"slots\":[{\"dayOfWeek\":1,\"startTime\":\"09:00:00\",\"endTime\":\"12:00:00\"}]}")
                .retrieve().toBodilessEntity();
        try {
            LocalDate monday = LocalDate.now().plusMonths(6)
                    .with(java.time.temporal.TemporalAdjusters.next(java.time.DayOfWeek.MONDAY));
            // Within the window -> created.
            SessionResponse within = createSession(monday.atTime(10, 0));
            assertThat(within.id()).isNotNull();
            // Outside the window (14:00) -> rejected.
            HttpStatusCode outside = rest().post().uri("/api/sessions")
                    .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new CreateSessionRequest(100L, monday.atTime(14, 0), monday.atTime(15, 0), null, null))
                    .exchange((rq, rs) -> rs.getStatusCode());
            assertThat(outside).isEqualTo(HttpStatus.CONFLICT);
        } finally {
            // Clear it so the rest of the suite sees teacher 10 as unconstrained again.
            rest().put().uri("/api/sessions/teachers/10/availability")
                    .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body("{\"slots\":[]}")
                    .retrieve().toBodilessEntity();
        }
    }

    @Test
    void teacherLoadAggregatesSessionsInAWindow() {
        LocalDateTime base = LocalDate.now().plusYears(2).atTime(9, 0);
        createSession(base);                          // 09:00-10:00
        createSession(base.plusDays(1).withHour(11)); // next day 11:00-12:00

        LocalDateTime from = base.minusDays(1);
        LocalDateTime to = base.plusDays(3);
        TeacherLoadResponse[] load = rest().get()
                .uri(b -> b.path("/api/sessions/teachers/load")
                        .queryParam("from", from.toString()).queryParam("to", to.toString()).build())
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .retrieve().body(TeacherLoadResponse[].class);

        TeacherLoadResponse teacher10 = java.util.Arrays.stream(load)
                .filter(t -> t.teacherUserId().equals(10L)).findFirst().orElseThrow();
        assertThat(teacher10.sessionCount()).isGreaterThanOrEqualTo(2);
        assertThat(teacher10.totalMinutes()).isGreaterThanOrEqualTo(120);
    }

    private HttpStatusCode getStatus(Long id, String userId, String role) {
        return rest().get().uri("/api/sessions/" + id)
                .header(SecurityHeaders.USER_ID, userId).header(SecurityHeaders.USER_ROLE, role)
                .exchange((req, res) -> res.getStatusCode());
    }

    // --------------------------------------------------------------- create

    @Test
    void adminCreatesSessionWithAutoAssignedTeacherAndEvent() {
        SessionResponse created = createSession(LocalDateTime.now().plusDays(1).withHour(10));
        assertThat(created.teacherId()).isEqualTo(10L); // auto-assigned from the course
        assertThat(created.status()).isEqualTo(SessionStatus.PLANNED);
        assertThat(created.courseName()).isEqualTo("English B2");

        Object event = rabbitTemplate.receiveAndConvert(EventChannels.Q_SESSION_CREATED, 5000);
        assertThat(event).isInstanceOf(SessionCreatedEvent.class);
        assertThat(((SessionCreatedEvent) event).teacherId()).isEqualTo(10L);
    }

    @Test
    void createWithUnknownCourseIsNotFound() {
        HttpStatusCode status = rest().post().uri("/api/sessions")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new CreateSessionRequest(999L, LocalDateTime.now().plusDays(1), null, null, null))
                .exchange((req, res) -> res.getStatusCode());
        assertThat(status).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void nonAdminCannotCreate() {
        HttpStatusCode status = rest().post().uri("/api/sessions")
                .header(SecurityHeaders.USER_ID, "10").header(SecurityHeaders.USER_ROLE, "TEACHER")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new CreateSessionRequest(100L, LocalDateTime.now().plusDays(1), null, null, null))
                .exchange((req, res) -> res.getStatusCode());
        assertThat(status).isEqualTo(HttpStatus.FORBIDDEN);
    }

    // --------------------------------------------------------------- scoping

    @Test
    void sessionVisibilityIsRoleScoped() {
        SessionResponse s = createSession(LocalDateTime.now().plusDays(2).withHour(9));

        assertThat(getStatus(s.id(), "1", "ORG_ADMIN")).isEqualTo(HttpStatus.OK);
        assertThat(getStatus(s.id(), "10", "TEACHER")).isEqualTo(HttpStatus.OK);   // owns the course
        assertThat(getStatus(s.id(), "77", "TEACHER")).isEqualTo(HttpStatus.FORBIDDEN); // other teacher
        assertThat(getStatus(s.id(), "20", "STUDENT")).isEqualTo(HttpStatus.OK);   // enrolled
        assertThat(getStatus(s.id(), "22", "STUDENT")).isEqualTo(HttpStatus.FORBIDDEN); // not enrolled
        assertThat(getStatus(s.id(), "11", "PARENT")).isEqualTo(HttpStatus.OK);    // guardian of enrolled child
        assertThat(getStatus(s.id(), "12", "PARENT")).isEqualTo(HttpStatus.FORBIDDEN); // no children
    }

    @Test
    void listIsScopedPerRole() {
        createSession(LocalDateTime.now().plusDays(3).withHour(11));

        SessionResponse[] adminAll = rest().get().uri("/api/sessions?scope=upcoming")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .retrieve().body(SessionResponse[].class);
        assertThat(adminAll).isNotEmpty();

        SessionResponse[] teacherOwn = rest().get().uri("/api/sessions?scope=upcoming")
                .header(SecurityHeaders.USER_ID, "10").header(SecurityHeaders.USER_ROLE, "TEACHER")
                .retrieve().body(SessionResponse[].class);
        assertThat(teacherOwn).allSatisfy(s -> assertThat(s.teacherId()).isEqualTo(10L));

        SessionResponse[] otherTeacher = rest().get().uri("/api/sessions?scope=upcoming")
                .header(SecurityHeaders.USER_ID, "77").header(SecurityHeaders.USER_ROLE, "TEACHER")
                .retrieve().body(SessionResponse[].class);
        assertThat(otherTeacher).isEmpty();

        SessionResponse[] strangerStudent = rest().get().uri("/api/sessions?scope=upcoming")
                .header(SecurityHeaders.USER_ID, "22").header(SecurityHeaders.USER_ROLE, "STUDENT")
                .retrieve().body(SessionResponse[].class);
        assertThat(strangerStudent).isEmpty();
    }

    // -------------------------------------------------------- cancel & reschedule

    @Test
    void cancelMarksCancelledAndFansOutToRosterPlusTeacher() {
        SessionResponse s = createSession(LocalDateTime.now().plusDays(4).withHour(14));
        rabbitTemplate.receiveAndConvert(EventChannels.Q_SESSION_CREATED, 5000); // drain

        SessionResponse cancelled = rest().post().uri("/api/sessions/" + s.id() + "/cancel")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .retrieve().body(SessionResponse.class);
        assertThat(cancelled.status()).isEqualTo(SessionStatus.CANCELLED);

        Object event = rabbitTemplate.receiveAndConvert(EventChannels.Q_SESSION_CANCELLED, 5000);
        assertThat(event).isInstanceOf(SessionCancelledEvent.class);
        // recipients: student 20's guardian (11), adult student 21 (self), + teacher 10
        assertThat(((SessionCancelledEvent) event).recipientIds()).containsExactlyInAnyOrder(11L, 21L, 10L);

        // cannot cancel a non-planned session
        HttpStatusCode again = rest().post().uri("/api/sessions/" + s.id() + "/cancel")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .exchange((req, res) -> res.getStatusCode());
        assertThat(again).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void rescheduleSupersedesOldWithNewPlannedRow() {
        SessionResponse original = createSession(LocalDateTime.now().plusDays(5).withHour(9));
        rabbitTemplate.receiveAndConvert(EventChannels.Q_SESSION_CREATED, 5000); // drain

        LocalDateTime newStart = LocalDateTime.now().plusDays(6).withHour(9).withMinute(0).withSecond(0).withNano(0);
        SessionResponse replacement = rest().post().uri("/api/sessions/" + original.id() + "/reschedule")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new RescheduleRequest(newStart, null, null))
                .retrieve().body(SessionResponse.class);

        assertThat(replacement.id()).isNotEqualTo(original.id());
        assertThat(replacement.status()).isEqualTo(SessionStatus.PLANNED);

        // old row is terminal and points at the replacement
        SessionResponse oldReloaded = getAs(original.id(), "1", "ORG_ADMIN");
        assertThat(oldReloaded.status()).isEqualTo(SessionStatus.RESCHEDULED);
        assertThat(oldReloaded.supersededBySessionId()).isEqualTo(replacement.id());

        // Shared queue: other tests also reschedule, so drain until THIS reschedule's event appears.
        SessionRescheduledEvent rescheduled = null;
        for (int i = 0; i < 10; i++) {
            Object e = rabbitTemplate.receiveAndConvert(EventChannels.Q_SESSION_RESCHEDULED, 5000);
            if (e instanceof SessionRescheduledEvent sre && sre.newSessionId().equals(replacement.id())) {
                rescheduled = sre;
                break;
            }
            if (e == null) {
                break;
            }
        }
        assertThat(rescheduled).as("reschedule event for session %s", replacement.id()).isNotNull();
    }

    @Test
    void rescheduleToAPastStartIsRejected() {
        // L7: a reschedule (incl. the change-request approval path, which replays a stored start through
        // SessionService.reschedule) may not land before org-now.
        SessionResponse s = createSession(LocalDateTime.now().plusDays(5).withHour(9));
        HttpStatusCode status = rest().post().uri("/api/sessions/" + s.id() + "/reschedule")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new RescheduleRequest(LocalDateTime.now().minusDays(1).withHour(9), null, null))
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(status).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    // ============================ Step 12: attendance ============================

    private MarkAttendanceRequest mark(Long studentId, AttendanceStatus status) {
        return new MarkAttendanceRequest(List.of(new MarkAttendanceRequest.Mark(studentId, status)));
    }

    private AttendanceView markAs(Long sessionId, String userId, MarkAttendanceRequest req) {
        return rest().put().uri("/api/sessions/" + sessionId + "/attendance")
                .header(SecurityHeaders.USER_ID, userId).header(SecurityHeaders.USER_ROLE, "TEACHER")
                .contentType(MediaType.APPLICATION_JSON).body(req)
                .retrieve().body(AttendanceView.class);
    }

    private HttpStatusCode markStatus(Long sessionId, String userId, MarkAttendanceRequest req) {
        return rest().put().uri("/api/sessions/" + sessionId + "/attendance")
                .header(SecurityHeaders.USER_ID, userId).header(SecurityHeaders.USER_ROLE, "TEACHER")
                .contentType(MediaType.APPLICATION_JSON).body(req)
                .exchange((rq, rs) -> rs.getStatusCode());
    }

    @Test
    void attendanceViewListsRosterWithNames() {
        SessionResponse s = createSession(LocalDateTime.now().minusHours(1));
        AttendanceView view = rest().get().uri("/api/sessions/" + s.id() + "/attendance")
                .header(SecurityHeaders.USER_ID, "10").header(SecurityHeaders.USER_ROLE, "TEACHER")
                .retrieve().body(AttendanceView.class);
        assertThat(view.totalStudents()).isEqualTo(2); // roster [20, 21]
        assertThat(view.markedCount()).isZero();
        assertThat(view.entries()).extracting(AttendanceView.Entry::studentId).containsExactlyInAnyOrder(20L, 21L);
    }

    @Test
    void markingRequiresOwningTeacherRosterAndLiveSubscription() {
        SessionResponse s = createSession(LocalDateTime.now().minusHours(1));

        AttendanceView v = markAs(s.id(), "10", mark(20L, AttendanceStatus.PRESENT)); // student 20 = ACTIVE plan
        assertThat(v.markedCount()).isEqualTo(1);

        // student 21 has an EXPIRED plan -> attendance blocked (403)
        assertThat(markStatus(s.id(), "10", mark(21L, AttendanceStatus.PRESENT))).isEqualTo(HttpStatus.FORBIDDEN);
        // student 99 not on the roster -> 400
        assertThat(markStatus(s.id(), "10", mark(99L, AttendanceStatus.PRESENT))).isEqualTo(HttpStatus.BAD_REQUEST);
        // a non-owning teacher -> 403
        assertThat(markStatus(s.id(), "77", mark(20L, AttendanceStatus.PRESENT))).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void markingBeforeStartIsRejected() {
        SessionResponse future = createSession(LocalDateTime.now().plusDays(1).withHour(16));
        assertThat(markStatus(future.id(), "10", mark(20L, AttendanceStatus.PRESENT))).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void partialSubmitCompletesSessionEmitsEventsAndLocksRecords() {
        SessionResponse s = createSession(LocalDateTime.now().minusHours(1));
        rabbitTemplate.receiveAndConvert(EventChannels.Q_SESSION_CREATED, 5000); // drain

        markAs(s.id(), "10", mark(20L, AttendanceStatus.PRESENT)); // only student 20; 21 left unmarked

        AttendanceView submitted = rest().post().uri("/api/sessions/" + s.id() + "/attendance/submit")
                .header(SecurityHeaders.USER_ID, "10").header(SecurityHeaders.USER_ROLE, "TEACHER")
                .retrieve().body(AttendanceView.class);
        assertThat(submitted.sessionStatus()).isEqualTo(SessionStatus.COMPLETED);

        Object event = rabbitTemplate.receiveAndConvert(EventChannels.Q_ATTENDANCE_MARKED, 5000);
        assertThat(event).isInstanceOf(AttendanceMarkedEvent.class);
        assertThat(((AttendanceMarkedEvent) event).studentId()).isEqualTo(20L);
        assertThat(((AttendanceMarkedEvent) event).status()).isEqualTo("PRESENT");
        assertThat(((AttendanceMarkedEvent) event).recipientIds()).containsExactly(11L);

        // records are read-only once the session is completed
        assertThat(markStatus(s.id(), "10", mark(20L, AttendanceStatus.ABSENT))).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void aReplayedSubmitWithTheSameKeyReturnsTheFinalizedViewNotA409() {
        SessionResponse s = createSession(LocalDateTime.now().minusHours(1));
        rabbitTemplate.receiveAndConvert(EventChannels.Q_SESSION_CREATED, 5000); // drain
        markAs(s.id(), "10", mark(20L, AttendanceStatus.PRESENT));

        String key = UUID.randomUUID().toString();
        AttendanceView first = rest().post().uri("/api/sessions/" + s.id() + "/attendance/submit")
                .header(SecurityHeaders.USER_ID, "10").header(SecurityHeaders.USER_ROLE, "TEACHER")
                .header("Idempotency-Key", key)
                .retrieve().body(AttendanceView.class);
        assertThat(first.sessionStatus()).isEqualTo(SessionStatus.COMPLETED);
        assertThat(rabbitTemplate.receiveAndConvert(EventChannels.Q_ATTENDANCE_MARKED, 5000))
                .isInstanceOf(AttendanceMarkedEvent.class); // one event from the first submit

        // Replay with the same key: the finalized view, no 409, and no second event fired.
        AttendanceView replay = rest().post().uri("/api/sessions/" + s.id() + "/attendance/submit")
                .header(SecurityHeaders.USER_ID, "10").header(SecurityHeaders.USER_ROLE, "TEACHER")
                .header("Idempotency-Key", key)
                .retrieve().body(AttendanceView.class);
        assertThat(replay.sessionStatus()).isEqualTo(SessionStatus.COMPLETED);
        assertThat(rabbitTemplate.receiveAndConvert(EventChannels.Q_ATTENDANCE_MARKED, 2000))
                .as("no second event on an idempotent replay").isNull();

        // Without the key, a re-submit is the legacy conflict (the session is already COMPLETED).
        HttpStatusCode legacy = rest().post().uri("/api/sessions/" + s.id() + "/attendance/submit")
                .header(SecurityHeaders.USER_ID, "10").header(SecurityHeaders.USER_ROLE, "TEACHER")
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(legacy).isEqualTo(HttpStatus.CONFLICT);
    }


    // ------------------------------------------------- delta reads & sync (Phase 16)

    private List<SessionResponse> listSince(String userId, String role, java.time.LocalDateTime checkpoint) {
        String uri = "/api/sessions" + (checkpoint == null ? "" : "?updatedAfter=" + checkpoint);
        return java.util.Arrays.asList(rest().get().uri(uri)
                .header(SecurityHeaders.USER_ID, userId).header(SecurityHeaders.USER_ROLE, role)
                .retrieve().body(SessionResponse[].class));
    }

    @Test
    void aCheckpointedReadReturnsOnlyWhatChangedSinceIt() {
        SessionResponse before = createSession(LocalDateTime.now().plusDays(20).withHour(9));
        assertThat(before.updatedAt()).as("rows carry their server-clock checkpoint").isNotNull();

        // Everything written so far is behind this checkpoint.
        java.time.LocalDateTime checkpoint = java.time.LocalDateTime.now();
        assertThat(listSince("1", "ORG_ADMIN", checkpoint))
                .as("nothing has changed since the checkpoint").isEmpty();

        SessionResponse after = createSession(LocalDateTime.now().plusDays(21).withHour(9));

        List<SessionResponse> delta = listSince("1", "ORG_ADMIN", checkpoint);
        assertThat(delta).extracting(SessionResponse::id).contains(after.id()).doesNotContain(before.id());
    }

    @Test
    void aRowUpdatedAfterTheCheckpointReappearsInTheDelta() {
        SessionResponse s = createSession(LocalDateTime.now().plusDays(22).withHour(9));
        java.time.LocalDateTime checkpoint = java.time.LocalDateTime.now();
        assertThat(listSince("1", "ORG_ADMIN", checkpoint)).extracting(SessionResponse::id).doesNotContain(s.id());

        // Cancelling is an ordinary update — no tombstones exist by design, so the client learns about
        // the change through the same delta stream.
        rest().post().uri("/api/sessions/" + s.id() + "/cancel")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .retrieve().toBodilessEntity();

        assertThat(listSince("1", "ORG_ADMIN", checkpoint)).extracting(SessionResponse::id).contains(s.id());
    }

    @Test
    void aQueuedMarkOlderThanTheWindowIsRefusedAsOpExpired() {
        SessionResponse s = createSession(LocalDateTime.now().minusHours(2));

        // A client that was offline for a fortnight replays a mark from before the correction window.
        MarkAttendanceRequest stale = new MarkAttendanceRequest(List.of(
                new MarkAttendanceRequest.Mark(20L, AttendanceStatus.PRESENT, LocalDateTime.now().minusDays(14))));
        String body = rest().put().uri("/api/sessions/" + s.id() + "/attendance")
                .header(SecurityHeaders.USER_ID, "10").header(SecurityHeaders.USER_ROLE, "TEACHER")
                .contentType(MediaType.APPLICATION_JSON).body(stale)
                .exchange((rq, rs) -> {
                    assertThat(rs.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    return new String(rs.getBody().readAllBytes(), StandardCharsets.UTF_8);
                });
        // The machine-readable code is what lets the client park it for staff instead of retrying.
        assertThat(body).contains("op_expired");

        // A mark from within the window replays normally.
        MarkAttendanceRequest recent = new MarkAttendanceRequest(List.of(
                new MarkAttendanceRequest.Mark(20L, AttendanceStatus.PRESENT, LocalDateTime.now().minusHours(3))));
        assertThat(markStatus(s.id(), "10", recent)).isEqualTo(HttpStatus.OK);
    }

    // ------------------------------------------------- attendance corrections (Phase 15)

    private org.springframework.http.ResponseEntity<String> correct(
            Long sessionId, String userId, String role, Long studentId,
            AttendanceStatus newStatus, java.util.UUID correctionId) {
        return rest().post().uri("/api/sessions/" + sessionId + "/attendance/corrections")
                .header(SecurityHeaders.USER_ID, userId).header(SecurityHeaders.USER_ROLE, role)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new com.aulara.session.dto.request.CorrectAttendanceRequest(
                        studentId, newStatus, "marked the wrong student", correctionId))
                .exchange((rq, rs) -> org.springframework.http.ResponseEntity
                        .status(rs.getStatusCode())
                        .body(rs.getStatusCode().is2xxSuccessful()
                                ? new String(rs.getBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)
                                : ""));
    }

    @Test
    void adminCorrectsASubmittedMarkAndReadsShowTheEffectiveStatus() {
        SessionResponse s = createSession(LocalDateTime.now().minusHours(1));
        markAs(s.id(), "10", mark(20L, AttendanceStatus.PRESENT));
        rest().post().uri("/api/sessions/" + s.id() + "/attendance/submit")
                .header(SecurityHeaders.USER_ID, "10").header(SecurityHeaders.USER_ROLE, "TEACHER")
                .retrieve().toBodilessEntity();
        rabbitTemplate.receiveAndConvert(EventChannels.Q_ATTENDANCE_MARKED, 5000); // drain: shared queue

        var response = correct(s.id(), "1", "ORG_ADMIN", 20L, AttendanceStatus.ABSENT, java.util.UUID.randomUUID());
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("\"oldStatus\":\"PRESENT\"").contains("\"newStatus\":\"ABSENT\"");

        // The original record is untouched, but every read reports the corrected status.
        AttendanceView view = rest().get().uri("/api/sessions/" + s.id() + "/attendance")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .retrieve().body(AttendanceView.class);
        assertThat(view.entries()).anySatisfy(e -> {
            assertThat(e.studentId()).isEqualTo(20L);
            assertThat(e.status()).isEqualTo(AttendanceStatus.ABSENT);
        });
    }

    @Test
    void replayingACorrectionIdReturnsTheOriginalCorrection() {
        SessionResponse s = createSession(LocalDateTime.now().minusHours(1));
        markAs(s.id(), "10", mark(20L, AttendanceStatus.PRESENT));
        rest().post().uri("/api/sessions/" + s.id() + "/attendance/submit")
                .header(SecurityHeaders.USER_ID, "10").header(SecurityHeaders.USER_ROLE, "TEACHER")
                .retrieve().toBodilessEntity();
        rabbitTemplate.receiveAndConvert(EventChannels.Q_ATTENDANCE_MARKED, 5000); // drain: shared queue

        java.util.UUID correctionId = java.util.UUID.randomUUID();
        var first = correct(s.id(), "1", "ORG_ADMIN", 20L, AttendanceStatus.LATE, correctionId);
        var replay = correct(s.id(), "1", "ORG_ADMIN", 20L, AttendanceStatus.LATE, correctionId);

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(replay.getStatusCode()).isEqualTo(HttpStatus.OK);
        // The same stored correction comes back, so no second pack delta is ever emitted for it.
        // (Compared field-wise: the first response carries nanosecond precision while the replay is
        // read back from Postgres at microsecond precision — same instant, different rendering.)
        assertThat(replay.getBody())
                .contains("\"correctionId\":\"" + correctionId + "\"")
                .contains("\"oldStatus\":\"PRESENT\"")
                .contains("\"newStatus\":\"LATE\"");
        assertThat(first.getBody()).contains("\"correctionId\":\"" + correctionId + "\"");
    }

    @Test
    void teachersCannotCorrectSubmittedAttendance() {
        SessionResponse s = createSession(LocalDateTime.now().minusHours(1));
        markAs(s.id(), "10", mark(20L, AttendanceStatus.PRESENT));
        rest().post().uri("/api/sessions/" + s.id() + "/attendance/submit")
                .header(SecurityHeaders.USER_ID, "10").header(SecurityHeaders.USER_ROLE, "TEACHER")
                .retrieve().toBodilessEntity();
        rabbitTemplate.receiveAndConvert(EventChannels.Q_ATTENDANCE_MARKED, 5000); // drain: shared queue

        // The post-submit lock still binds the teacher: they must route through a change request.
        var response = correct(s.id(), "10", "TEACHER", 20L, AttendanceStatus.ABSENT, java.util.UUID.randomUUID());
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void aSessionOlderThanTheWindowCanNoLongerBeCorrected() {
        SessionResponse old = createSession(LocalDateTime.now().minusDays(10));
        markAs(old.id(), "10", mark(20L, AttendanceStatus.PRESENT));
        rest().post().uri("/api/sessions/" + old.id() + "/attendance/submit")
                .header(SecurityHeaders.USER_ID, "10").header(SecurityHeaders.USER_ROLE, "TEACHER")
                .retrieve().toBodilessEntity();
        rabbitTemplate.receiveAndConvert(EventChannels.Q_ATTENDANCE_MARKED, 5000); // drain: shared queue

        var response = correct(old.id(), "1", "ORG_ADMIN", 20L, AttendanceStatus.ABSENT, java.util.UUID.randomUUID());
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void attendanceSummaryIsScoped() {
        SessionResponse s = createSession(LocalDateTime.now().minusHours(1));
        markAs(s.id(), "10", mark(20L, AttendanceStatus.PRESENT));

        String summary = rest().get().uri("/api/attendance/students/20/summary")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .retrieve().body(String.class);
        assertThat(summary).contains("attendanceRate").contains("\"present\"");

        HttpStatusCode other = rest().get().uri("/api/attendance/students/20/summary")
                .header(SecurityHeaders.USER_ID, "21").header(SecurityHeaders.USER_ROLE, "STUDENT")
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(other).isEqualTo(HttpStatus.FORBIDDEN);
    }

    // ========================= Step 12: change requests =========================

    private ChangeRequestResponse fileCancelRequest(Long sessionId, String userId) {
        return rest().post().uri("/api/sessions/" + sessionId + "/change-requests")
                .header(SecurityHeaders.USER_ID, userId).header(SecurityHeaders.USER_ROLE, "TEACHER")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new CreateChangeRequestRequest(ChangeRequestType.CANCEL, null, null, "Sick"))
                .retrieve().body(ChangeRequestResponse.class);
    }

    /**
     * Returns the decision event for <em>this</em> request, draining past any other decisions already
     * on the shared queue. Single-receiving and assuming our own event is first is the fragility that
     * bit Phase 21 (reschedule) — Phase 23's substitution approvals publish here too.
     */
    private ChangeRequestDecidedEvent awaitDecided(Long changeRequestId) {
        for (int i = 0; i < 20; i++) {
            Object e = rabbitTemplate.receiveAndConvert(EventChannels.Q_CHANGE_REQUEST_DECIDED, 5000);
            if (e instanceof ChangeRequestDecidedEvent d && changeRequestId.equals(d.changeRequestId())) {
                return d;
            }
            if (e == null) {
                break;
            }
        }
        throw new AssertionError("no ChangeRequestDecidedEvent for request " + changeRequestId);
    }

    @Test
    void teacherFilesRequestAndAdminApprovalAppliesTheChange() {
        SessionResponse s = createSession(LocalDateTime.now().plusDays(2).withHour(16));
        rabbitTemplate.receiveAndConvert(EventChannels.Q_SESSION_CREATED, 5000); // drain

        // RESCHEDULE without a proposed time -> 400
        HttpStatusCode bad = rest().post().uri("/api/sessions/" + s.id() + "/change-requests")
                .header(SecurityHeaders.USER_ID, "10").header(SecurityHeaders.USER_ROLE, "TEACHER")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new CreateChangeRequestRequest(ChangeRequestType.RESCHEDULE, null, null, "please"))
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(bad).isEqualTo(HttpStatus.BAD_REQUEST);

        // a non-owning teacher cannot file
        HttpStatusCode notOwner = rest().post().uri("/api/sessions/" + s.id() + "/change-requests")
                .header(SecurityHeaders.USER_ID, "77").header(SecurityHeaders.USER_ROLE, "TEACHER")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new CreateChangeRequestRequest(ChangeRequestType.CANCEL, null, null, null))
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(notOwner).isEqualTo(HttpStatus.FORBIDDEN);

        ChangeRequestResponse cr = fileCancelRequest(s.id(), "10");
        assertThat(cr.status().name()).isEqualTo("PENDING");

        ChangeRequestResponse[] queue = rest().get().uri("/api/change-requests?status=PENDING")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .retrieve().body(ChangeRequestResponse[].class);
        assertThat(queue).extracting(ChangeRequestResponse::id).contains(cr.id());

        // approve -> session CANCELLED via the same domain logic; both events fire
        rest().post().uri("/api/change-requests/" + cr.id() + "/approve")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .retrieve().toBodilessEntity();
        assertThat(getAs(s.id(), "1", "ORG_ADMIN").status()).isEqualTo(SessionStatus.CANCELLED);

        assertThat(rabbitTemplate.receiveAndConvert(EventChannels.Q_SESSION_CANCELLED, 5000))
                .isInstanceOf(SessionCancelledEvent.class);
        ChangeRequestDecidedEvent decided = awaitDecided(cr.id());
        assertThat(decided.decision()).isEqualTo("APPROVED");
        assertThat(decided.requestedByTeacherId()).isEqualTo(10L);

        // deciding again -> 409
        HttpStatusCode again = rest().post().uri("/api/change-requests/" + cr.id() + "/approve")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(again).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void rejectLeavesSessionPlanned() {
        SessionResponse s = createSession(LocalDateTime.now().plusDays(3).withHour(16));
        rabbitTemplate.receiveAndConvert(EventChannels.Q_SESSION_CREATED, 5000);

        ChangeRequestResponse cr = fileCancelRequest(s.id(), "10");
        rest().post().uri("/api/change-requests/" + cr.id() + "/reject")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .retrieve().toBodilessEntity();

        assertThat(getAs(s.id(), "1", "ORG_ADMIN").status()).isEqualTo(SessionStatus.PLANNED);
        assertThat(awaitDecided(cr.id()).decision()).isEqualTo("REJECTED");
    }

    @Test
    void attendanceHistoryListsOutcomesAndIsScoped() {
        SessionResponse s = createSession(LocalDateTime.now().minusHours(1));
        markAs(s.id(), "10", mark(20L, AttendanceStatus.LATE));

        // the student themselves
        String history = rest().get().uri("/api/attendance/students/20")
                .header(SecurityHeaders.USER_ID, "20").header(SecurityHeaders.USER_ROLE, "STUDENT")
                .retrieve().body(String.class);
        assertThat(history).contains("\"sessionId\":" + s.id()).contains("\"status\":\"LATE\"");

        // another student -> 403
        HttpStatusCode other = rest().get().uri("/api/attendance/students/20")
                .header(SecurityHeaders.USER_ID, "21").header(SecurityHeaders.USER_ROLE, "STUDENT")
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(other).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void teacherWeekStatIsOwnScoped() {
        // Wednesday noon of the current week — always inside the Monday..Sunday window.
        LocalDateTime midWeek = java.time.LocalDate.now()
                .with(java.time.DayOfWeek.MONDAY).atTime(12, 0).plusDays(2);
        createSession(midWeek);

        String mine = rest().get().uri("/api/sessions/my-stats")
                .header(SecurityHeaders.USER_ID, "10").header(SecurityHeaders.USER_ROLE, "TEACHER")
                .retrieve().body(String.class);
        assertThat(mine).matches(".*\"sessionsThisWeek\":[1-9]\\d*.*");

        String otherTeacher = rest().get().uri("/api/sessions/my-stats")
                .header(SecurityHeaders.USER_ID, "77").header(SecurityHeaders.USER_ROLE, "TEACHER")
                .retrieve().body(String.class);
        assertThat(otherTeacher).contains("\"sessionsThisWeek\":0");
    }

    @Test
    void statsReportSessionsTodayAndPendingRequests() {
        String stats = rest().get().uri("/api/sessions/stats")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .retrieve().body(String.class);
        assertThat(stats).contains("sessionsToday").contains("pendingChangeRequests");
    }

    @Test
    void adminOnlySurfacesRejectNonAdmins() {
        // Step 17 negative pack: the review queue and admin stats are ADMIN-only.
        HttpStatusCode queueAsTeacher = rest().get().uri("/api/change-requests?status=PENDING")
                .header(SecurityHeaders.USER_ID, "10").header(SecurityHeaders.USER_ROLE, "TEACHER")
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(queueAsTeacher).isEqualTo(HttpStatus.FORBIDDEN);

        HttpStatusCode statsAsParent = rest().get().uri("/api/sessions/stats")
                .header(SecurityHeaders.USER_ID, "11").header(SecurityHeaders.USER_ROLE, "PARENT")
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(statsAsParent).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void openApiDocsAreServed() {
        String docs = rest().get().uri("/v3/api-docs").retrieve().body(String.class);
        assertThat(docs).contains("\"openapi\"").contains("\"paths\"");
    }

    // ------------------------------------------------------------ tenancy (Phase 07)

    @Test
    @Tag("tenant-isolation")
    void sessionsAreIsolatedAcrossOrganizations() {
        SessionResponse org2 = createSessionInOrg(2, LocalDateTime.now().plusDays(1).withHour(10));

        // Org-1 admin cannot read an org-2 session -> 404 (existence not revealed).
        HttpStatusCode crossOrg = rest().get().uri("/api/sessions/" + org2.id())
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, "1")
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(crossOrg).isEqualTo(HttpStatus.NOT_FOUND);

        // The owning org can.
        HttpStatusCode owning = rest().get().uri("/api/sessions/" + org2.id())
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, "2")
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(owning).isEqualTo(HttpStatus.OK);
    }

    @Test
    void sessionScopesUseTheOrganizationTimezone() throws InterruptedException {
        // Org 6 lives at UTC+14; "today" for it is computed in that zone, not the host's.
        seedOrgAndWait(6, "kiribati-org", "Pacific/Kiritimati");
        LocalDateTime noonTodayInKiritimati = LocalDate.now(ZoneId.of("Pacific/Kiritimati")).atTime(12, 0);
        SessionResponse s = createSessionInOrg(6, noonTodayInKiritimati);

        SessionResponse[] today = rest().get().uri("/api/sessions?scope=today")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, "6")
                .retrieve().body(SessionResponse[].class);
        assertThat(today).extracting(SessionResponse::id).contains(s.id());
    }

    // ======================================================= rooms, holidays & conflicts (Phase 21)
    //
    // Conflict tests run in org 1 (course 100 -> teacher 10 / branch 7; course 101 -> teacher 11 /
    // branch 7) at far-future days (40+), distinct from every other test's times, so they never collide
    // with the fixtures above. Ended sessions never conflict, so the past-session fixtures are untouched.

    private static LocalDateTime day(int daysFromNow, int hour) {
        return LocalDate.now().plusDays(daysFromNow).atTime(hour, 0);
    }

    private void seedBranch(long branchId, long orgId) {
        branchRefs.save(new BranchRef(branchId, orgId, "Branch " + branchId, true));
    }

    private SessionResponse createOk(long orgId, Long courseId, LocalDateTime start, LocalDateTime end, Long roomId) {
        return rest().post().uri("/api/sessions")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .contentType(MediaType.APPLICATION_JSON).body(new CreateSessionRequest(courseId, start, end, roomId, null))
                .retrieve().body(SessionResponse.class);
    }

    private HttpStatusCode createStatus(long orgId, Long courseId, LocalDateTime start, LocalDateTime end,
                                        Long roomId, String role) {
        return rest().post().uri("/api/sessions")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, role)
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .contentType(MediaType.APPLICATION_JSON).body(new CreateSessionRequest(courseId, start, end, roomId, null))
                .exchange((rq, rs) -> rs.getStatusCode());
    }

    private ScheduleConflictResponse conflictOnCreate(long orgId, Long courseId, LocalDateTime start,
                                                      LocalDateTime end, Long roomId) {
        return rest().post().uri("/api/sessions")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .contentType(MediaType.APPLICATION_JSON).body(new CreateSessionRequest(courseId, start, end, roomId, null))
                .exchange((rq, rs) -> {
                    assertThat(rs.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    return rs.bodyTo(ScheduleConflictResponse.class);
                });
    }

    private HttpStatusCode rescheduleStatus(long orgId, Long sessionId, LocalDateTime newStart,
                                            LocalDateTime newEnd, Long newRoomId) {
        return rest().post().uri("/api/sessions/" + sessionId + "/reschedule")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .contentType(MediaType.APPLICATION_JSON).body(new RescheduleRequest(newStart, newEnd, newRoomId))
                .exchange((rq, rs) -> rs.getStatusCode());
    }

    private RoomResponse createRoom(long orgId, Long branchId, String name) {
        return rest().post().uri("/api/rooms")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .contentType(MediaType.APPLICATION_JSON).body(new CreateRoomRequest(branchId, name))
                .retrieve().body(RoomResponse.class);
    }

    private HttpStatusCode createRoomStatus(long orgId, Long branchId, String name, String role) {
        return rest().post().uri("/api/rooms")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, role)
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .contentType(MediaType.APPLICATION_JSON).body(new CreateRoomRequest(branchId, name))
                .exchange((rq, rs) -> rs.getStatusCode());
    }

    private HttpStatusCode getRoomStatus(long orgId, Long id, String role) {
        return rest().get().uri("/api/rooms/" + id)
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, role)
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .exchange((rq, rs) -> rs.getStatusCode());
    }

    private HolidayResponse createHoliday(long orgId, LocalDate date, String label) {
        return rest().post().uri("/api/holidays")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .contentType(MediaType.APPLICATION_JSON).body(new CreateHolidayRequest(date, label))
                .retrieve().body(HolidayResponse.class);
    }

    private HttpStatusCode createHolidayStatus(long orgId, LocalDate date, String label, String role) {
        return rest().post().uri("/api/holidays")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, role)
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .contentType(MediaType.APPLICATION_JSON).body(new CreateHolidayRequest(date, label))
                .exchange((rq, rs) -> rs.getStatusCode());
    }

    @Test
    void teacherDoubleBookingIsBlockedWithAnActionable409() {
        long org = 1;
        LocalDateTime start = day(40, 10);
        createOk(org, 100L, start, start.plusHours(1), null);

        ScheduleConflictResponse conflict = conflictOnCreate(org, 100L,
                start.plusMinutes(30), start.plusHours(1).plusMinutes(30), null);
        assertThat(conflict.code()).isEqualTo("schedule_conflict");
        assertThat(conflict.resource()).isEqualTo("TEACHER");
        assertThat(conflict.resourceId()).isEqualTo(10L);
        assertThat(conflict.conflictingSessionId()).isNotNull();
        assertThat(conflict.message()).contains("Teacher 10").contains("already booked");
    }

    @Test
    void roomDoubleBookingIsBlockedEvenWithADifferentTeacher() {
        long org = 1;
        seedBranch(7, org);
        RoomResponse room = createRoom(org, 7L, "RoomConflict41");
        LocalDateTime start = day(41, 10);
        createOk(org, 100L, start, start.plusHours(1), room.id()); // teacher 10 in the room

        // course 101 is teacher 11 (no teacher clash) but the same room is taken -> ROOM conflict.
        ScheduleConflictResponse conflict = conflictOnCreate(org, 101L, start, start.plusHours(1), room.id());
        assertThat(conflict.resource()).isEqualTo("ROOM");
        assertThat(conflict.resourceId()).isEqualTo(room.id());
        assertThat(conflict.message()).contains("already booked");
    }

    @Test
    void theOverlapMatrixBlocksOverlapsButAllowsTouchingEndpoints() {
        long org = 1;
        LocalDateTime ten = day(43, 10); // base 10:00–11:00
        createOk(org, 100L, ten, ten.plusHours(1), null);

        // Overlaps are refused (checked against the single base session).
        assertThat(createStatus(org, 100L, ten, ten.plusHours(1), null, "ORG_ADMIN")).isEqualTo(HttpStatus.CONFLICT);
        assertThat(createStatus(org, 100L, ten.plusMinutes(15), ten.plusMinutes(45), null, "ORG_ADMIN"))
                .isEqualTo(HttpStatus.CONFLICT); // contained
        assertThat(createStatus(org, 100L, ten.minusMinutes(30), ten.plusMinutes(30), null, "ORG_ADMIN"))
                .isEqualTo(HttpStatus.CONFLICT); // overlaps the start
        assertThat(createStatus(org, 100L, ten.plusMinutes(30), ten.plusHours(1).plusMinutes(30), null, "ORG_ADMIN"))
                .isEqualTo(HttpStatus.CONFLICT); // overlaps the end

        // Touching endpoints do not conflict — back-to-back sessions are fine.
        assertThat(createStatus(org, 100L, ten.minusHours(1), ten, null, "ORG_ADMIN")).isEqualTo(HttpStatus.CREATED);
        assertThat(createStatus(org, 100L, ten.plusHours(1), ten.plusHours(2), null, "ORG_ADMIN"))
                .isEqualTo(HttpStatus.CREATED);
    }

    @Test
    void aCancelledSessionFreesItsSlot() {
        long org = 1;
        LocalDateTime start = day(44, 10);
        SessionResponse s = createOk(org, 100L, start, start.plusHours(1), null);

        rest().post().uri("/api/sessions/" + s.id() + "/cancel")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(org)).retrieve().toBodilessEntity();

        // The cancelled session no longer holds the slot.
        assertThat(createStatus(org, 100L, start, start.plusHours(1), null, "ORG_ADMIN")).isEqualTo(HttpStatus.CREATED);
    }

    @Test
    void rescheduleIsConflictChecked() {
        long org = 1;
        LocalDateTime nine = day(45, 9);
        LocalDateTime afternoon = day(45, 14);
        SessionResponse a = createOk(org, 100L, nine, nine.plusHours(1), null);
        SessionResponse b = createOk(org, 100L, afternoon, afternoon.plusHours(1), null);

        // Rescheduling B onto A's slot double-books the teacher -> 409.
        assertThat(rescheduleStatus(org, b.id(), nine, nine.plusHours(1), null)).isEqualTo(HttpStatus.CONFLICT);
        // A free slot is fine (200) — and B never conflicts with its own row being superseded.
        LocalDateTime evening = day(45, 16);
        assertThat(rescheduleStatus(org, b.id(), evening, evening.plusHours(1), null)).isEqualTo(HttpStatus.OK);
        assertThat(a.id()).isNotNull();
    }

    @Test
    void aRoomInADifferentBranchIsRejected() {
        long org = 1;
        seedBranch(8, org);
        RoomResponse annexRoom = createRoom(org, 8L, "Annex46");
        LocalDateTime start = day(46, 10);
        // course 100 is in branch 7; a branch-8 room does not belong to the session's branch -> 400.
        assertThat(createStatus(org, 100L, start, start.plusHours(1), annexRoom.id(), "ORG_ADMIN"))
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void roomsCrudEnforcesUniqueNamePerBranchAndRole() {
        long org = 30;
        seedBranch(30, org);
        RoomResponse room = createRoom(org, 30L, "Studio");
        assertThat(room.active()).isTrue();

        // Duplicate name in the same branch -> 409; unknown branch -> 400; staff cannot mutate -> 403.
        assertThat(createRoomStatus(org, 30L, "Studio", "ORG_ADMIN")).isEqualTo(HttpStatus.CONFLICT);
        assertThat(createRoomStatus(org, 999L, "Nowhere", "ORG_ADMIN")).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(createRoomStatus(org, 30L, "Another", "STAFF")).isEqualTo(HttpStatus.FORBIDDEN);

        RoomResponse deactivated = rest().put().uri("/api/rooms/" + room.id())
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(org))
                .contentType(MediaType.APPLICATION_JSON).body(new UpdateRoomRequest("Studio", false))
                .retrieve().body(RoomResponse.class);
        assertThat(deactivated.active()).isFalse();

        RoomResponse[] list = rest().get().uri("/api/rooms?branchId=30")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "STAFF")
                .header(SecurityHeaders.ORG_ID, String.valueOf(org))
                .retrieve().body(RoomResponse[].class);
        assertThat(list).extracting(RoomResponse::id).contains(room.id());
    }

    @Test
    void holidaysCrudAndTheIsHolidayHelper() {
        long org = 31;
        LocalDate date = LocalDate.now().plusDays(100);
        HolidayResponse holiday = createHoliday(org, date, "Founders Day");
        assertThat(holiday.date()).isEqualTo(date);

        assertThat(createHolidayStatus(org, date, "Duplicate", "ORG_ADMIN")).isEqualTo(HttpStatus.CONFLICT);
        assertThat(createHolidayStatus(org, date.plusDays(1), "By staff", "STAFF")).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(holidayService.isHoliday(org, date)).isTrue(); // the generator's helper (Phase 22)

        rest().delete().uri("/api/holidays/" + holiday.id())
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(org)).retrieve().toBodilessEntity();
        assertThat(holidayService.isHoliday(org, date)).isFalse();
    }

    @Test
    @Tag("tenant-isolation")
    void roomsAreIsolatedAcrossOrganizations() {
        long orgA = 41;
        long orgB = 42;
        seedBranch(41, orgA);
        RoomResponse room = createRoom(orgA, 41L, "Iso Room");

        assertThat(getRoomStatus(orgB, room.id(), "ORG_ADMIN")).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(getRoomStatus(orgA, room.id(), "ORG_ADMIN")).isEqualTo(HttpStatus.OK);
    }

    // ======================================================= schedule templates & the generator (Phase 22)
    //
    // Each test runs in its own org (course 100 -> teacher 10 / branch 7) with a tight active window that
    // yields exactly one occurrence, at 07:00 — an hour no other test uses — so footprints stay small and
    // nothing collides with the fixtures above.

    private TemplateResponse createTemplate(long orgId, java.time.DayOfWeek weekday, java.time.LocalTime start,
                                            int durationMinutes, LocalDate activeFrom, LocalDate activeUntil) {
        var req = new CreateTemplateRequest(100L, null, null, weekday, start, durationMinutes, activeFrom, activeUntil);
        return rest().post().uri("/api/schedule-templates")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .contentType(MediaType.APPLICATION_JSON).body(req).retrieve().body(TemplateResponse.class);
    }

    private TemplateResponse updateTemplate(long orgId, Long id, UpdateTemplateRequest req) {
        return rest().put().uri("/api/schedule-templates/" + id)
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .contentType(MediaType.APPLICATION_JSON).body(req).retrieve().body(TemplateResponse.class);
    }

    private GenerationRunSummary triggerGeneration(long orgId) {
        return rest().post().uri("/api/generation/trigger")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .retrieve().body(GenerationRunSummary.class);
    }

    private GenerationLedgerResponse[] ledgerOf(long orgId, Long templateId) {
        return rest().get().uri("/api/generation/ledger?templateId=" + templateId)
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .retrieve().body(GenerationLedgerResponse[].class);
    }

    private SessionResponse sessionInOrg(long orgId, Long id) {
        return rest().get().uri("/api/sessions/" + id)
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .retrieve().body(SessionResponse.class);
    }

    /** The single occurrence a tight one-week active window produces: three days out. */
    private static LocalDate soleOccurrence() {
        return LocalDate.now().plusDays(3);
    }

    @Autowired
    private com.aulara.session.service.SessionService sessionService;

    @Test
    void aBranchScopedCallerCannotScheduleAnotherBranchsCourse() {
        // Course 100 is in branch 7. The HTTP gate is admin-only until aulara.rbac.capabilities is on, so the bound is
        // exercised at the service — where a delegated MANAGE_SESSIONS holder would reach it.
        LocalDateTime start = LocalDate.now().plusYears(3).atTime(5, 0);
        com.aulara.common.security.TenantContext.set(72L);
        try {
            com.aulara.common.security.CurrentUserContext.set(new com.aulara.common.security.CurrentUser(
                    2L, com.aulara.common.security.Role.BRANCH_MANAGER, java.util.Set.of(8L)));
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> sessionService.create(
                            new CreateSessionRequest(100L, start, null, null, null)))
                    .isInstanceOf(com.aulara.common.exception.ResourceNotFoundException.class);

            com.aulara.common.security.CurrentUserContext.set(new com.aulara.common.security.CurrentUser(
                    2L, com.aulara.common.security.Role.BRANCH_MANAGER, java.util.Set.of(7L)));
            assertThat(sessionService.create(new CreateSessionRequest(100L, start, null, null, null))).isNotNull();
        } finally {
            com.aulara.common.security.CurrentUserContext.clear();
            com.aulara.common.security.TenantContext.clear();
        }
    }

    /** A schedule-template call as a branch manager assigned to {@code branches} (Phase E branch confinement). */
    private HttpStatusCode templateStatusAsManager(String method, String uri, String branches, Object body, long orgId) {
        var request = rest().method(org.springframework.http.HttpMethod.valueOf(method)).uri(uri)
                .header(SecurityHeaders.USER_ID, "2").header(SecurityHeaders.USER_ROLE, "BRANCH_MANAGER")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .header(SecurityHeaders.USER_BRANCHES, branches);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).body(body);
        }
        return request.exchange((rq, rs) -> rs.getStatusCode());
    }

    @Test
    void aBranchScopedManagerSeesOnlyTheirBranchTemplatesAndWritesAreCapabilityGated() {
        long org = 70; // course 100 belongs to branch 7 (fixture)
        TemplateResponse t = createTemplate(org, java.time.DayOfWeek.MONDAY, java.time.LocalTime.of(6, 0), 60,
                LocalDate.now().plusDays(1), LocalDate.now().plusDays(2));
        var create = new CreateTemplateRequest(100L, null, null, java.time.DayOfWeek.TUESDAY, java.time.LocalTime.of(6, 0),
                60, LocalDate.now().plusDays(1), LocalDate.now().plusDays(2));

        // Reads are branch-confined: a manager of branch 8 cannot see branch 7's template; a manager of branch 7 can.
        assertThat(templateStatusAsManager("GET", "/api/schedule-templates/" + t.id(), "8", null, org)).isEqualTo(HttpStatus.NOT_FOUND);
        TemplateResponse[] outsideList = rest().get().uri("/api/schedule-templates")
                .header(SecurityHeaders.USER_ID, "2").header(SecurityHeaders.USER_ROLE, "BRANCH_MANAGER")
                .header(SecurityHeaders.ORG_ID, String.valueOf(org)).header(SecurityHeaders.USER_BRANCHES, "8")
                .retrieve().body(TemplateResponse[].class);
        assertThat(outsideList).extracting(TemplateResponse::id).doesNotContain(t.id());
        assertThat(templateStatusAsManager("GET", "/api/schedule-templates/" + t.id(), "7", null, org)).isEqualTo(HttpStatus.OK);

        // Writes now require MANAGE_SCHEDULE_TEMPLATES. With the capability model off — the default in tests —
        // that is admin-only, so a plain manager is refused. When the flag is on, a holder is admitted and the
        // service applies the same branch bound the reads above demonstrate.
        assertThat(templateStatusAsManager("POST", "/api/schedule-templates", "7", create, org)).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void theGeneratorIsIdempotentAndCreatesOrdinarySessions() {
        long org = 50;
        LocalDate occ = soleOccurrence();
        TemplateResponse t = createTemplate(org, occ.getDayOfWeek(), java.time.LocalTime.of(7, 0), 60,
                LocalDate.now().plusDays(1), LocalDate.now().plusDays(4));

        assertThat(triggerGeneration(org).created()).isEqualTo(1);
        assertThat(triggerGeneration(org).created()).isEqualTo(0); // double-run: the ledger is the lock

        GenerationLedgerResponse[] ledger = ledgerOf(org, t.id());
        assertThat(ledger).hasSize(1);
        assertThat(ledger[0].outcome()).isEqualTo(GenerationOutcome.CREATED);
        Long sessionId = ledger[0].sessionId();

        // Ordinary row: fetchable through the normal session API, PLANNED, teacher from the course.
        SessionResponse s = sessionInOrg(org, sessionId);
        assertThat(s.status()).isEqualTo(SessionStatus.PLANNED);
        assertThat(s.teacherId()).isEqualTo(10L);
        assertThat(s.startTime()).isEqualTo(occ.atTime(7, 0));

        // ...and it emits the same SessionCreated event a manual session does (drain until it appears;
        // the shared queue may hold other tests' creations ahead of ours, so the window is generous).
        SessionCreatedEvent created = null;
        for (int i = 0; i < 60; i++) {
            Object e = rabbitTemplate.receiveAndConvert(EventChannels.Q_SESSION_CREATED, 5000);
            if (e instanceof SessionCreatedEvent sce && sce.sessionId().equals(sessionId)) {
                created = sce;
                break;
            }
            if (e == null) {
                break;
            }
        }
        assertThat(created).as("generated session emits an ordinary SessionCreated").isNotNull();
        assertThat(created.teacherId()).isEqualTo(10L);
        assertThat(created.courseName()).isEqualTo("English B2");
    }

    @Test
    void theGeneratorSkipsHolidays() {
        long org = 51;
        LocalDate occ = soleOccurrence();
        createHoliday(org, occ, "Founders Day");
        TemplateResponse t = createTemplate(org, occ.getDayOfWeek(), java.time.LocalTime.of(7, 0), 60,
                LocalDate.now().plusDays(1), LocalDate.now().plusDays(4));

        GenerationRunSummary run = triggerGeneration(org);
        assertThat(run.created()).isZero();
        assertThat(run.skippedHoliday()).isEqualTo(1);

        GenerationLedgerResponse[] ledger = ledgerOf(org, t.id());
        assertThat(ledger).hasSize(1);
        assertThat(ledger[0].outcome()).isEqualTo(GenerationOutcome.SKIPPED_HOLIDAY);
        assertThat(ledger[0].sessionId()).isNull();
    }

    @Test
    void theGeneratorMarksConflictsWithoutCreating() {
        long org = 52;
        LocalDate occ = soleOccurrence();
        LocalDateTime slot = occ.atTime(7, 0);
        createOk(org, 100L, slot, slot.plusHours(1), null); // teacher 10 already occupies the slot manually

        TemplateResponse t = createTemplate(org, occ.getDayOfWeek(), java.time.LocalTime.of(7, 0), 60,
                LocalDate.now().plusDays(1), LocalDate.now().plusDays(4));
        GenerationRunSummary run = triggerGeneration(org);
        assertThat(run.created()).isZero();
        assertThat(run.conflicts()).isEqualTo(1);

        GenerationLedgerResponse[] ledger = ledgerOf(org, t.id());
        assertThat(ledger).hasSize(1);
        assertThat(ledger[0].outcome()).isEqualTo(GenerationOutcome.CONFLICT);
        assertThat(ledger[0].sessionId()).isNull();
    }

    @Test
    void editingATemplateSupersedesFutureUnmarkedButLeavesPastAlone() {
        long org = 53;
        LocalDate occ = soleOccurrence();
        TemplateResponse t = createTemplate(org, occ.getDayOfWeek(), java.time.LocalTime.of(7, 0), 60,
                LocalDate.now().plusDays(1), LocalDate.now().plusDays(4));
        triggerGeneration(org);
        Long futureSessionId = ledgerAt(ledgerOf(org, t.id()), occ).sessionId();

        // Seed a PAST generated occurrence (a week earlier) that the edit must NOT touch.
        LocalDate pastOcc = occ.minusWeeks(1);
        Session pastSession = sessionRepo.save(new Session(org, 100L, 100L, 10L,
                pastOcc.atTime(7, 0), pastOcc.atTime(8, 0), 7L, null));
        ledgerRepo.save(new GenerationLedger(org, t.id(), pastOcc, GenerationOutcome.CREATED, pastSession.getId()));

        // Move the template to 08:00.
        updateTemplate(org, t.id(), new UpdateTemplateRequest(null, null, occ.getDayOfWeek(),
                java.time.LocalTime.of(8, 0), 60, LocalDate.now().plusDays(1), LocalDate.now().plusDays(4), true));

        // The future PLANNED generated session is superseded; a fresh one exists at 08:00.
        assertThat(sessionInOrg(org, futureSessionId).status()).isEqualTo(SessionStatus.CANCELLED);
        Long regeneratedId = ledgerAt(ledgerOf(org, t.id()), occ).sessionId();
        assertThat(regeneratedId).isNotEqualTo(futureSessionId);
        assertThat(sessionInOrg(org, regeneratedId).startTime()).isEqualTo(occ.atTime(8, 0));

        // The past session is untouched (the future-edit boundary).
        assertThat(sessionInOrg(org, pastSession.getId()).status()).isEqualTo(SessionStatus.PLANNED);
    }

    private static GenerationLedgerResponse ledgerAt(GenerationLedgerResponse[] rows, LocalDate date) {
        for (GenerationLedgerResponse row : rows) {
            if (row.occurrenceDate().equals(date)) {
                return row;
            }
        }
        throw new AssertionError("no ledger row for " + date);
    }

    @Test
    void manualSessionCreationStaysFreeAlongsideTemplates() {
        long org = 54;
        LocalDate occ = soleOccurrence();
        createTemplate(org, occ.getDayOfWeek(), java.time.LocalTime.of(7, 0), 60,
                LocalDate.now().plusDays(1), LocalDate.now().plusDays(4));
        triggerGeneration(org);

        // A manual one-off at a different time is still freely creatable — never a cage.
        LocalDateTime manualSlot = occ.atTime(19, 0);
        assertThat(createStatus(org, 100L, manualSlot, manualSlot.plusHours(1), null, "ORG_ADMIN"))
                .isEqualTo(HttpStatus.CREATED);
    }

    // ======================================================= substitutions & make-ups (Phase 23)
    //
    // Per-test orgs; far-future days at 06:00 (an unused hour). course 100 -> teacher 10, course 101 ->
    // teacher 11 (both branch 7) let a substitute's own conflict be exercised.

    private SessionResponse substitute(long orgId, Long sessionId, Long substituteTeacherId) {
        return rest().post().uri("/api/sessions/" + sessionId + "/substitute")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .contentType(MediaType.APPLICATION_JSON).body(new SubstituteRequest(substituteTeacherId))
                .retrieve().body(SessionResponse.class);
    }

    private HttpStatusCode substituteStatus(long orgId, Long sessionId, Long substituteTeacherId, String role) {
        return rest().post().uri("/api/sessions/" + sessionId + "/substitute")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, role)
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .contentType(MediaType.APPLICATION_JSON).body(new SubstituteRequest(substituteTeacherId))
                .exchange((rq, rs) -> rs.getStatusCode());
    }

    private ScheduleConflictResponse substituteConflict(long orgId, Long sessionId, Long substituteTeacherId) {
        return rest().post().uri("/api/sessions/" + sessionId + "/substitute")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .contentType(MediaType.APPLICATION_JSON).body(new SubstituteRequest(substituteTeacherId))
                .exchange((rq, rs) -> {
                    assertThat(rs.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    return rs.bodyTo(ScheduleConflictResponse.class);
                });
    }

    private void cancelInOrg(long orgId, Long sessionId) {
        rest().post().uri("/api/sessions/" + sessionId + "/cancel")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId)).retrieve().toBodilessEntity();
    }

    private SessionResponse createMakeup(long orgId, Long courseId, LocalDateTime start, Long makeupForId) {
        return rest().post().uri("/api/sessions")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .contentType(MediaType.APPLICATION_JSON)
                .body(new CreateSessionRequest(courseId, start, start.plusHours(1), null, makeupForId))
                .retrieve().body(SessionResponse.class);
    }

    private HttpStatusCode createMakeupStatus(long orgId, Long courseId, LocalDateTime start, Long makeupForId) {
        return rest().post().uri("/api/sessions")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .contentType(MediaType.APPLICATION_JSON)
                .body(new CreateSessionRequest(courseId, start, start.plusHours(1), null, makeupForId))
                .exchange((rq, rs) -> rs.getStatusCode());
    }

    private ChangeRequestResponse fileSubstitutionRequest(long orgId, Long sessionId, String teacherUserId,
                                                          Long proposedTeacherId) {
        return rest().post().uri("/api/sessions/" + sessionId + "/change-requests")
                .header(SecurityHeaders.USER_ID, teacherUserId).header(SecurityHeaders.USER_ROLE, "TEACHER")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .contentType(MediaType.APPLICATION_JSON)
                .body(new CreateChangeRequestRequest(ChangeRequestType.SUBSTITUTION, null, proposedTeacherId, "away"))
                .retrieve().body(ChangeRequestResponse.class);
    }

    /**
     * Drains this test's own emissions from the class-scoped broker queues. These tests assert their
     * effects over REST, not the bus, so nothing here is load-bearing — it is cleanup, so a later
     * test's single receive can never pick up one of ours (the shared-queue hazard from Phase 21).
     * TeacherSubstituted has no bound queue in session-service, so it never accumulates.
     */
    private void drainSharedQueues() {
        for (String q : List.of(EventChannels.Q_SESSION_CREATED, EventChannels.Q_SESSION_CANCELLED,
                EventChannels.Q_CHANGE_REQUEST_DECIDED)) {
            while (rabbitTemplate.receiveAndConvert(q, 200) != null) {
                // discard
            }
        }
    }

    @Test
    void substitutingATeacherPreservesTheOriginalAndSwapsTheEffectiveTeacher() {
        long org = 60;
        LocalDateTime slot = day(60, 6);
        SessionResponse s = createOk(org, 100L, slot, slot.plusHours(1), null); // teacher 10

        // Staff cannot substitute — ORG_ADMIN/BRANCH_MANAGER only.
        assertThat(substituteStatus(org, s.id(), 11L, "STAFF")).isEqualTo(HttpStatus.FORBIDDEN);

        SessionResponse subbed = substitute(org, s.id(), 11L);
        assertThat(subbed.teacherId()).isEqualTo(11L);            // effective teacher follows the substitute
        assertThat(subbed.originalTeacherId()).isEqualTo(10L);    // original preserved for audit
        assertThat(subbed.substituteTeacherId()).isEqualTo(11L);
        assertThat(sessionInOrg(org, s.id()).teacherId()).isEqualTo(11L);
        drainSharedQueues();
    }

    @Test
    void substitutingIntoADoubleBookingIsRejected() {
        long org = 61;
        LocalDateTime slot = day(61, 6);
        SessionResponse a = createOk(org, 100L, slot, slot.plusHours(1), null); // teacher 10
        createOk(org, 101L, slot, slot.plusHours(1), null);                     // teacher 11, same slot

        ScheduleConflictResponse conflict = substituteConflict(org, a.id(), 11L);
        assertThat(conflict.resource()).isEqualTo("TEACHER");
        assertThat(conflict.resourceId()).isEqualTo(11L);
        drainSharedQueues();
    }

    @Test
    void aMakeupMustReferenceACancelledSessionInTheSameOrg() {
        long org = 62;
        SessionResponse original = createOk(org, 100L, day(62, 6), day(62, 6).plusHours(1), null);

        // Referencing a still-PLANNED session is refused.
        assertThat(createMakeupStatus(org, 100L, day(63, 6), original.id())).isEqualTo(HttpStatus.BAD_REQUEST);

        // Once cancelled, a make-up links to it and the chain is visible.
        cancelInOrg(org, original.id());
        SessionResponse makeup = createMakeup(org, 100L, day(63, 6), original.id());
        assertThat(makeup.makeupForSessionId()).isEqualTo(original.id());

        // A foreign id is unknown (cross-tenant guard).
        assertThat(createMakeupStatus(org, 100L, day(64, 6), 999999L)).isEqualTo(HttpStatus.BAD_REQUEST);
        drainSharedQueues();
    }

    @Test
    void aTeacherRequestsASubstituteAndAdminApprovalExecutesIt() {
        long org = 65;
        LocalDateTime slot = day(65, 6);
        SessionResponse s = createOk(org, 100L, slot, slot.plusHours(1), null); // teacher 10

        // SUBSTITUTION without a proposed teacher is rejected.
        HttpStatusCode noProposal = rest().post().uri("/api/sessions/" + s.id() + "/change-requests")
                .header(SecurityHeaders.USER_ID, "10").header(SecurityHeaders.USER_ROLE, "TEACHER")
                .header(SecurityHeaders.ORG_ID, String.valueOf(org))
                .contentType(MediaType.APPLICATION_JSON)
                .body(new CreateChangeRequestRequest(ChangeRequestType.SUBSTITUTION, null, null, "away"))
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(noProposal).isEqualTo(HttpStatus.BAD_REQUEST);

        // The owning teacher proposes a substitute; an admin's approval executes the op.
        ChangeRequestResponse cr = fileSubstitutionRequest(org, s.id(), "10", 11L);
        assertThat(cr.status().name()).isEqualTo("PENDING");
        assertThat(cr.proposedTeacherId()).isEqualTo(11L);

        rest().post().uri("/api/change-requests/" + cr.id() + "/approve")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(org)).retrieve().toBodilessEntity();

        SessionResponse after = sessionInOrg(org, s.id());
        assertThat(after.teacherId()).isEqualTo(11L);
        assertThat(after.originalTeacherId()).isEqualTo(10L);
        drainSharedQueues();
    }

    @Test
    @Tag("tenant-isolation")
    void substitutionIdsAreOrgScoped() {
        long orgA = 66;
        long orgB = 67;
        LocalDateTime slot = day(66, 6);
        SessionResponse s = createOk(orgA, 100L, slot, slot.plusHours(1), null);

        assertThat(substituteStatus(orgB, s.id(), 11L, "ORG_ADMIN")).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(substituteStatus(orgA, s.id(), 11L, "ORG_ADMIN")).isEqualTo(HttpStatus.OK);
        drainSharedQueues();
    }

    @Test
    void substitutingATeacherIsAudited() {
        long org = 68;
        SessionResponse s = createOk(org, 100L, day(68, 6), day(68, 6).plusHours(1), null);
        substitute(org, s.id(), 11L);

        String trail = rest().get().uri("/api/sessions/audit?entity=Session")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(org))
                .retrieve().body(String.class);
        assertThat(trail).contains("session.substituted").contains(String.valueOf(s.id()));

        // A teacher cannot read the audit trail.
        HttpStatusCode forbidden = rest().get().uri("/api/sessions/audit")
                .header(SecurityHeaders.USER_ID, "10").header(SecurityHeaders.USER_ROLE, "TEACHER")
                .header(SecurityHeaders.ORG_ID, String.valueOf(org))
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(forbidden).isEqualTo(HttpStatus.FORBIDDEN);
        drainSharedQueues();
    }
}
