package com.aulara.course;

import com.aulara.common.event.BranchCreatedEvent;
import com.aulara.common.event.OrganizationCreatedEvent;
import com.aulara.common.messaging.EventChannels;
import com.aulara.common.security.SecurityHeaders;
import com.aulara.course.dto.request.CourseRequest;
import com.aulara.course.dto.request.EnrollRequest;
import com.aulara.course.dto.request.GroupRequest;
import com.aulara.course.dto.request.UpdateCourseRequest;
import com.aulara.course.dto.request.UpdateGroupRequest;
import com.aulara.course.domain.enums.EntitlementStatus;
import com.aulara.course.dto.response.CourseResponse;
import com.aulara.course.dto.response.GroupResponse;
import com.aulara.course.dto.response.RosterEntry;
import com.aulara.course.repository.BranchRefRepository;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Full-flow test on real PostgreSQL (Testcontainers) with a stub user-service resolved through
 * Spring Cloud simple discovery (exercising the real load-balanced client path).
 *
 * <p>Stub users: 10 = TEACHER, 11 = PARENT (guardian of 20), 20/21/22 = STUDENTs, else 404.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"eureka.client.enabled=false", "spring.jpa.hibernate.ddl-auto=validate"})
@Testcontainers
class CourseServiceIntegrationTest {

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
                if (path.matches("/api/users/students/\\d+/guardians")) {
                    String sid = path.split("/")[4];
                    // Student 20 is a minor with guardian 11; other students are adults (no guardians).
                    respond(exchange, 200, sid.equals("20")
                            ? "[{\"userId\":11,\"name\":\"Some Parent\",\"email\":\"parent@aulara.test\",\"phone\":\"0601\"}]"
                            : "[]");
                    return;
                }
                if (path.equals("/api/users/names")) {
                    // H2 batch: ?ids=20&ids=21... (or comma-joined) -> {"20":"Kid Twenty",...}; unknown ids omitted.
                    StringBuilder json = new StringBuilder("{");
                    String query = exchange.getRequestURI().getQuery();
                    boolean first = true;
                    if (query != null) {
                        for (String pair : query.split("&")) {
                            int eq = pair.indexOf('=');
                            if (eq > 0 && pair.substring(0, eq).equals("ids")) {
                                for (String one : pair.substring(eq + 1).split(",")) {
                                    String name = userName(one);
                                    if (name != null) {
                                        json.append(first ? "" : ",").append('"').append(one).append("\":\"")
                                                .append(name).append('"');
                                        first = false;
                                    }
                                }
                            }
                        }
                    }
                    respond(exchange, 200, json.append('}').toString());
                    return;
                }
                String id = path.substring(path.lastIndexOf('/') + 1);
                switch (id) {
                    case "10" -> respond(exchange, 200, user(10, "Prof Smith", "TEACHER"));
                    case "11" -> respond(exchange, 200, user(11, "Some Parent", "PARENT"));
                    case "20" -> respond(exchange, 200, user(20, "Kid Twenty", "STUDENT"));
                    case "21" -> respond(exchange, 200, user(21, "Kid TwentyOne", "STUDENT"));
                    case "22" -> respond(exchange, 200, user(22, "Kid TwentyTwo", "STUDENT"));
                    default -> {
                        int n = id.matches("\\d+") ? Integer.parseInt(id) : -1;
                        if (n >= 30 && n <= 49) { // Phase 18 gate tests get their own students
                            respond(exchange, 200, user(n, "Student " + n, "STUDENT"));
                        } else {
                            respond(exchange, 404, "{\"timestamp\":\"2026-01-01T00:00:00\",\"status\":404,"
                                    + "\"message\":\"User not found with id: " + id + "\"}");
                        }
                    }
                }
            });
            userServiceStub.start();
        } catch (IOException e) {
            throw new IllegalStateException("could not start user-service stub", e);
        }
    }

    static HttpServer subscriptionServiceStub;

    static {
        try {
            // Stub subscription-service's Phase C (D3) entitlement endpoint. Statuses: 20 = ACTIVE,
            // 21 = EXPIRED, everyone else = NONE. Any request touching student 40 returns 500 — the
            // simulated outage that exercises course-service's fail-open-to-UNKNOWN contract.
            subscriptionServiceStub = HttpServer.create(new InetSocketAddress(0), 0);
            subscriptionServiceStub.createContext("/api/subscriptions/entitlements", exchange -> {
                List<Long> studentIds = new ArrayList<>();
                String query = exchange.getRequestURI().getQuery();
                if (query != null) {
                    for (String pair : query.split("&")) {
                        int eq = pair.indexOf('=');
                        if (eq > 0 && pair.substring(0, eq).equals("studentIds")) {
                            try {
                                studentIds.add(Long.valueOf(pair.substring(eq + 1)));
                            } catch (NumberFormatException ignored) {
                                // skip a malformed id
                            }
                        }
                    }
                }
                if (studentIds.contains(40L)) {
                    respond(exchange, 500, "{\"status\":500,\"message\":\"entitlements boom\"}");
                    return;
                }
                StringBuilder json = new StringBuilder("[");
                for (int i = 0; i < studentIds.size(); i++) {
                    long sid = studentIds.get(i);
                    String status = sid == 20 ? "ACTIVE" : sid == 21 ? "EXPIRED" : "NONE";
                    if (i > 0) {
                        json.append(',');
                    }
                    json.append("{\"studentId\":").append(sid)
                            .append(",\"status\":\"").append(status).append("\"}");
                }
                json.append(']');
                respond(exchange, 200, json.toString());
            });
            subscriptionServiceStub.start();
        } catch (IOException e) {
            throw new IllegalStateException("could not start subscription-service stub", e);
        }
    }

    private static String user(long id, String name, String role) {
        return "{\"id\":" + id + ",\"name\":\"" + name + "\",\"email\":\"u" + id + "@aulara.test\","
                + "\"phone\":\"0600\",\"role\":\"" + role + "\",\"status\":\"ACTIVE\"}";
    }

    /** The stub's name for a user id, or null for an unknown id — shared by GET /{id} and the batch GET /names. */
    private static String userName(String id) {
        return switch (id) {
            case "10" -> "Prof Smith";
            case "11" -> "Some Parent";
            case "20" -> "Kid Twenty";
            case "21" -> "Kid TwentyOne";
            case "22" -> "Kid TwentyTwo";
            default -> {
                int n = id.matches("\\d+") ? Integer.parseInt(id) : -1;
                yield (n >= 30 && n <= 49) ? "Student " + n : null;
            }
        };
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
        subscriptionServiceStub.stop(0);
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.cloud.discovery.client.simple.instances.user-service[0].uri",
                () -> "http://localhost:" + userServiceStub.getAddress().getPort());
        registry.add("spring.cloud.discovery.client.simple.instances.subscription-service[0].uri",
                () -> "http://localhost:" + subscriptionServiceStub.getAddress().getPort());
        registry.add("spring.rabbitmq.host", rabbit::getHost);
        registry.add("spring.rabbitmq.port", rabbit::getAmqpPort);
        registry.add("spring.rabbitmq.username", rabbit::getAdminUsername);
        registry.add("spring.rabbitmq.password", rabbit::getAdminPassword);
    }

    @Autowired
    private Environment environment;
    @Autowired
    private RabbitTemplate rabbitTemplate;
    @Autowired
    private BranchRefRepository branchRefs;
    @Autowired
    private com.aulara.course.repository.EnrollmentRepository enrollments;
    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;
    @Autowired
    private com.aulara.common.entitlement.EntitlementCache entitlementCache;

    private RestClient rest() {
        return RestClient.builder()
                .baseUrl("http://localhost:" + environment.getProperty("local.server.port"))
                .requestFactory(new JdkClientHttpRequestFactory())
                .build();
    }

    // -------------------------------------------------------------- helpers

    private CourseResponse createCourse(String name) {
        return rest().post().uri("/api/courses")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new CourseRequest(name, null))
                .retrieve().body(CourseResponse.class);
    }

    private CourseResponse createInOrg(long orgId, String name) {
        return rest().post().uri("/api/courses")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .contentType(MediaType.APPLICATION_JSON)
                .body(new CourseRequest(name, null))
                .retrieve().body(CourseResponse.class);
    }

    private GroupResponse createGroup(Long courseId, String name, long teacherId, int capacity) {
        return rest().post().uri("/api/courses/" + courseId + "/groups")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new GroupRequest(name, teacherId, capacity))
                .retrieve().body(GroupResponse.class);
    }

    private GroupResponse createGroupInOrg(long orgId, Long courseId, String name, long teacherId, int capacity) {
        return rest().post().uri("/api/courses/" + courseId + "/groups")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .contentType(MediaType.APPLICATION_JSON)
                .body(new GroupRequest(name, teacherId, capacity))
                .retrieve().body(GroupResponse.class);
    }

    private void waitForBranchRef(long id) throws InterruptedException {
        for (int i = 0; i < 50; i++) {
            if (branchRefs.findById(id).isPresent()) {
                return;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("branch ref " + id + " was not consumed into the read-model");
    }

    private HttpStatusCode enroll(Long groupId, Long studentId) {
        return rest().post().uri("/api/groups/" + groupId + "/enrollments")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new EnrollRequest(studentId))
                .exchange((req, res) -> res.getStatusCode());
    }

    private GroupResponse getGroup(Long groupId) {
        return rest().get().uri("/api/groups/" + groupId)
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .retrieve().body(GroupResponse.class);
    }

    // -------------------------------------------------------------- courses & groups

    @Test
    void adminCreatesCourse() {
        CourseResponse created = createCourse("English B2");
        assertThat(created.id()).isNotNull();
        assertThat(created.enrolledCount()).isZero();
    }

    @Test
    void creatingGroupWithUnknownTeacherIsNotFound() {
        CourseResponse course = createCourse("Physics");
        HttpStatusCode status = rest().post().uri("/api/courses/" + course.id() + "/groups")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new GroupRequest("Ghost Group", 999L, 10))
                .exchange((req, res) -> res.getStatusCode());
        assertThat(status).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void patchPartiallyUpdatesCourse() {
        CourseResponse created = createCourse("Spanish A1");

        CourseResponse updated = rest().patch().uri("/api/courses/" + created.id())
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new UpdateCourseRequest("Spanish A2", null))
                .retrieve().body(CourseResponse.class);

        assertThat(updated.name()).isEqualTo("Spanish A2");
    }

    @Test
    void patchPartiallyUpdatesGroup() {
        CourseResponse course = createCourse("Grp Patch");
        GroupResponse group = createGroup(course.id(), "Group A", 10L, 10);

        GroupResponse updated = rest().patch().uri("/api/groups/" + group.id())
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new UpdateGroupRequest("Group B", null, 15))
                .retrieve().body(GroupResponse.class);

        assertThat(updated.name()).isEqualTo("Group B");
        assertThat(updated.teacherId()).isEqualTo(10L); // untouched
        assertThat(updated.capacity()).isEqualTo(15);
    }

    @Test
    void teacherSeesOwnCoursesWithMineFlag() {
        CourseResponse course = createCourse("Mine 1");
        createGroup(course.id(), "Mine Group", 10L, 5);
        CourseResponse[] mine = rest().get().uri("/api/courses?mine=true")
                .header(SecurityHeaders.USER_ID, "10").header(SecurityHeaders.USER_ROLE, "TEACHER")
                .retrieve().body(CourseResponse[].class);
        assertThat(mine).extracting(CourseResponse::id).contains(course.id());
    }

    // ---------------------------------------------------------- enrollments

    @Test
    void enrollmentLifecycleWithCapacityCeiling() {
        CourseResponse course = createCourse("Tiny Class");
        GroupResponse group = createGroup(course.id(), "Tiny Group", 10L, 2);

        assertThat(enroll(group.id(), 20L)).isEqualTo(HttpStatus.CREATED);
        assertThat(enroll(group.id(), 21L)).isEqualTo(HttpStatus.CREATED);
        // duplicate active
        assertThat(enroll(group.id(), 20L)).isEqualTo(HttpStatus.CONFLICT);
        // full
        assertThat(enroll(group.id(), 22L)).isEqualTo(HttpStatus.CONFLICT);

        // withdrawing frees the seat
        HttpStatusCode withdrawn = rest().delete()
                .uri("/api/groups/" + group.id() + "/enrollments/21")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .exchange((req, res) -> res.getStatusCode());
        assertThat(withdrawn).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(enroll(group.id(), 22L)).isEqualTo(HttpStatus.CREATED);

        // enrolledCount reflects ACTIVE rows (group-level, and the course aggregates its groups)
        assertThat(getGroup(group.id()).enrolledCount()).isEqualTo(2);
        CourseResponse reloaded = rest().get().uri("/api/courses/" + course.id())
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .retrieve().body(CourseResponse.class);
        assertThat(reloaded.enrolledCount()).isEqualTo(2);
    }

    @Test
    void archivingAGroupWithdrawsItsActiveEnrollments() {
        // M11: archiving a group must end its enrollments, not leave them ACTIVE forever (stranding
        // students as entitled/counted with no group to attend).
        CourseResponse course = createCourse("Chemistry");
        GroupResponse group = createGroup(course.id(), "Mon 17:00", 10L, 10);
        assertThat(enroll(group.id(), 20L)).isEqualTo(HttpStatus.CREATED);
        assertThat(enroll(group.id(), 21L)).isEqualTo(HttpStatus.CREATED);
        assertThat(getGroup(group.id()).enrolledCount()).isEqualTo(2);

        rest().post().uri("/api/groups/" + group.id() + "/archive")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .retrieve().toBodilessEntity();

        assertThat(getGroup(group.id()).enrolledCount()).as("enrollments withdrawn on archive").isZero();
        assertThat(enrollments.findByGroupIdAndStatus(group.id(),
                com.aulara.course.domain.enums.EnrollmentStatus.ACTIVE)).isEmpty();
    }

    @Test
    void enrollingANonStudentIsBadRequest() {
        CourseResponse course = createCourse("No Parents Allowed");
        GroupResponse group = createGroup(course.id(), "Group", 10L, 5);
        assertThat(enroll(group.id(), 11L)).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void rosterVisibleToOwnTeacherOnly() {
        CourseResponse course = createCourse("Roster Course");
        GroupResponse group = createGroup(course.id(), "Roster Group", 10L, 5);
        enroll(group.id(), 20L);

        RosterEntry[] roster = rest().get().uri("/api/groups/" + group.id() + "/roster")
                .header(SecurityHeaders.USER_ID, "10").header(SecurityHeaders.USER_ROLE, "TEACHER")
                .retrieve().body(RosterEntry[].class);
        assertThat(roster).extracting(RosterEntry::studentId).contains(20L);
        assertThat(roster).extracting(RosterEntry::name).contains("Kid Twenty");

        HttpStatusCode otherTeacher = rest().get().uri("/api/groups/" + group.id() + "/roster")
                .header(SecurityHeaders.USER_ID, "77").header(SecurityHeaders.USER_ROLE, "TEACHER")
                .exchange((req, res) -> res.getStatusCode());
        assertThat(otherTeacher).isEqualTo(HttpStatus.FORBIDDEN);

        // internal ids endpoint needs no identity (service-to-service)
        Long[] ids = rest().get().uri("/api/groups/" + group.id() + "/roster-ids")
                .retrieve().body(Long[].class);
        assertThat(ids).contains(20L);

        // ...but an end user (the gateway always stamps an identity) may not enumerate rosters or a student's courses.
        HttpStatusCode rosterViaGateway = rest().get().uri("/api/groups/" + group.id() + "/roster-ids")
                .header(SecurityHeaders.USER_ID, "77").header(SecurityHeaders.USER_ROLE, "PARENT")
                .exchange((req, res) -> res.getStatusCode());
        assertThat(rosterViaGateway).isEqualTo(HttpStatus.FORBIDDEN);
        HttpStatusCode coursesViaGateway = rest().get().uri("/api/students/20/course-ids")
                .header(SecurityHeaders.USER_ID, "77").header(SecurityHeaders.USER_ROLE, "STUDENT")
                .exchange((req, res) -> res.getStatusCode());
        assertThat(coursesViaGateway).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(rest().get().uri("/api/students/20/course-ids").retrieve().body(Long[].class))
                .contains(course.id());
        // the group-ids internal contract returns the student's group memberships
        assertThat(rest().get().uri("/api/students/20/group-ids").retrieve().body(Long[].class))
                .contains(group.id());
    }

    @Test
    void rosterCarriesEntitlementBadges() {
        // Phase C (D3): each roster row shows the student's plan status for the course, read from
        // subscription-service (stub: 20 = ACTIVE, 21 = EXPIRED, 22 = NONE).
        CourseResponse course = createCourse("Badged Roster");
        GroupResponse group = createGroup(course.id(), "Badged Group", 10L, 5);
        enroll(group.id(), 20L);
        enroll(group.id(), 21L);
        enroll(group.id(), 22L);

        RosterEntry[] roster = rest().get().uri("/api/groups/" + group.id() + "/roster")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .retrieve().body(RosterEntry[].class);

        Map<Long, EntitlementStatus> badges = Arrays.stream(roster)
                .collect(Collectors.toMap(RosterEntry::studentId, RosterEntry::entitlement));
        assertThat(badges.get(20L)).isEqualTo(EntitlementStatus.ACTIVE);
        assertThat(badges.get(21L)).isEqualTo(EntitlementStatus.EXPIRED);
        assertThat(badges.get(22L)).isEqualTo(EntitlementStatus.NONE);
    }

    @Test
    void rosterFailsOpenToUnknownWhenEntitlementLookupErrors() {
        // The entitlement read is enrichment, never a gate: when subscription-service errors (the stub
        // 500s on any request touching student 40), every badge reads UNKNOWN and the roster still serves.
        CourseResponse course = createCourse("Outage Roster");
        GroupResponse group = createGroup(course.id(), "Outage Group", 10L, 5);
        enroll(group.id(), 40L);

        RosterEntry[] roster = rest().get().uri("/api/groups/" + group.id() + "/roster")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .retrieve().body(RosterEntry[].class);

        assertThat(roster).isNotEmpty();
        assertThat(roster).allSatisfy(e -> assertThat(e.entitlement()).isEqualTo(EntitlementStatus.UNKNOWN));
    }

    @Test
    void studentCoursesAreScopedToSelfGuardianOrAdmin() {
        CourseResponse course = createCourse("Scoping Course");
        GroupResponse group = createGroup(course.id(), "Scoping Group", 10L, 5);
        enroll(group.id(), 20L);

        // the student themselves
        CourseResponse[] self = rest().get().uri("/api/students/20/courses")
                .header(SecurityHeaders.USER_ID, "20").header(SecurityHeaders.USER_ROLE, "STUDENT")
                .retrieve().body(CourseResponse[].class);
        assertThat(self).extracting(CourseResponse::id).contains(course.id());

        // their guardian (stub: parent 11 is guardian of student 20)
        CourseResponse[] guardian = rest().get().uri("/api/students/20/courses")
                .header(SecurityHeaders.USER_ID, "11").header(SecurityHeaders.USER_ROLE, "PARENT")
                .retrieve().body(CourseResponse[].class);
        assertThat(guardian).extracting(CourseResponse::id).contains(course.id());

        // another student -> 403
        HttpStatusCode other = rest().get().uri("/api/students/20/courses")
                .header(SecurityHeaders.USER_ID, "21").header(SecurityHeaders.USER_ROLE, "STUDENT")
                .exchange((req, res) -> res.getStatusCode());
        assertThat(other).isEqualTo(HttpStatus.FORBIDDEN);

        // a non-guardian parent -> 403 (stub returns guardian 11 only)
        HttpStatusCode stranger = rest().get().uri("/api/students/20/courses")
                .header(SecurityHeaders.USER_ID, "12").header(SecurityHeaders.USER_ROLE, "PARENT")
                .exchange((req, res) -> res.getStatusCode());
        assertThat(stranger).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void readsRequireIdentity() {
        HttpStatusCode status = rest().get().uri("/api/courses")
                .exchange((req, res) -> res.getStatusCode());
        assertThat(status).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void openApiDocsAreServed() {
        String docs = rest().get().uri("/v3/api-docs").retrieve().body(String.class);
        assertThat(docs).contains("\"openapi\"").contains("\"paths\"");
    }

    @Test
    void singleCourseIsReadableHeaderlessForInternalCallers() {
        CourseResponse created = createCourse("Internal Read");
        // session-service validates courseId service-to-service with no gateway headers
        CourseResponse fetched = rest().get().uri("/api/courses/" + created.id())
                .retrieve().body(CourseResponse.class);
        assertThat(fetched.name()).isEqualTo("Internal Read");
    }

    @Test
    void singleGroupIsReadableHeaderlessForInternalCallers() {
        CourseResponse course = createCourse("Group Internal Read");
        GroupResponse created = createGroup(course.id(), "G", 10L, 5);
        // session-service validates a groupId service-to-service with no gateway headers
        GroupResponse fetched = rest().get().uri("/api/groups/" + created.id())
                .retrieve().body(GroupResponse.class);
        assertThat(fetched.teacherId()).isEqualTo(10L);
        assertThat(fetched.courseId()).isEqualTo(course.id());
    }

    // -------------------------------------------------- optimistic locking (Phase 13, Scenario K)

    @Test
    void concurrentEnrollmentEditsYieldOneWinnerAndOne409() {
        CourseResponse course = createCourse("Locking Course");
        GroupResponse group = createGroup(course.id(), "Locking Group", 10L, 10);
        enroll(group.id(), 22L);
        com.aulara.course.domain.entity.Enrollment stale = enrollments
                .findByGroupIdAndStudentIdAndStatus(group.id(), 22L,
                        com.aulara.course.domain.enums.EnrollmentStatus.ACTIVE)
                .orElseThrow(); // read at version 0

        // A second writer commits first, bumping the row's version behind this stale copy's back.
        jdbcTemplate.update("UPDATE enrollments SET version = version + 1 WHERE id = ?", stale.getId());

        stale.withdraw(); // the stale writer's change
        assertThatThrownBy(() -> enrollments.saveAndFlush(stale))
                .isInstanceOf(org.springframework.dao.OptimisticLockingFailureException.class);
    }


    // ---------------------------------------------------- entitlement growth gate (Phase 18)

    private org.springframework.http.HttpStatusCode enrollInOrg(long orgId, Long groupId, Long studentId) {
        return rest().post().uri("/api/groups/" + groupId + "/enrollments")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .contentType(MediaType.APPLICATION_JSON)
                .body(new EnrollRequest(studentId))
                .exchange((rq, rs) -> rs.getStatusCode());
    }

    private String enrollBody(long orgId, Long groupId, Long studentId) {
        return rest().post().uri("/api/groups/" + groupId + "/enrollments")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .contentType(MediaType.APPLICATION_JSON)
                .body(new EnrollRequest(studentId))
                .exchange((rq, rs) -> new String(rs.getBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
    }

    private CourseResponse courseInOrg(long orgId, String name) {
        return rest().post().uri("/api/courses")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .contentType(MediaType.APPLICATION_JSON)
                .body(new CourseRequest(name, null))
                .retrieve().body(CourseResponse.class);
    }

    @Test
    void theGrowthGateBlocksOnlyTheNextDistinctStudentOverAllowance() {
        long orgId = 100L;
        entitlementCache.putAllowance(orgId, 2); // as if fed by a SaasSubscriptionChanged event
        CourseResponse a = courseInOrg(orgId, "Gate A");
        GroupResponse ag = createGroupInOrg(orgId, a.id(), "Gate A Group", 10L, 50);

        assertThat(enrollInOrg(orgId, ag.id(), 30L)).isEqualTo(HttpStatus.CREATED);
        assertThat(enrollInOrg(orgId, ag.id(), 31L)).isEqualTo(HttpStatus.CREATED); // 2 distinct = the allowance

        // The third DISTINCT student is the single growth action the gate blocks.
        String body = enrollBody(orgId, ag.id(), 32L);
        assertThat(body).contains("upgrade_required").contains("2 of 2");

        // A student already active enrolling in a second group is not new usage — never blocked.
        CourseResponse b = courseInOrg(orgId, "Gate B");
        GroupResponse bg = createGroupInOrg(orgId, b.id(), "Gate B Group", 10L, 50);
        assertThat(enrollInOrg(orgId, bg.id(), 30L)).isEqualTo(HttpStatus.CREATED);
    }

    @Test
    void usageCountsDistinctStudentsNotEnrollments() {
        long orgId = 101L;
        entitlementCache.putAllowance(orgId, 1);
        CourseResponse a = courseInOrg(orgId, "One A");
        CourseResponse b = courseInOrg(orgId, "One B");
        GroupResponse ag = createGroupInOrg(orgId, a.id(), "One A Group", 10L, 50);
        GroupResponse bg = createGroupInOrg(orgId, b.id(), "One B Group", 10L, 50);

        assertThat(enrollInOrg(orgId, ag.id(), 33L)).isEqualTo(HttpStatus.CREATED); // 1 distinct
        // Same student, second group — still one active student, so still within an allowance of 1.
        assertThat(enrollInOrg(orgId, bg.id(), 33L)).isEqualTo(HttpStatus.CREATED);
        // A second distinct student is the one over the line. (422; compare by value — Spring 6.2
        // renamed the 422 constant to UNPROCESSABLE_CONTENT, a different enum instance.)
        assertThat(enrollInOrg(orgId, ag.id(), 34L).value()).isEqualTo(422);
    }

    @Test
    void withNoAllowanceKnownEnrollmentIsAllowedFailOpen() {
        long orgId = 102L; // deliberately never cached — the control plane is, in effect, unreachable
        CourseResponse a = courseInOrg(orgId, "Open");
        GroupResponse ag = createGroupInOrg(orgId, a.id(), "Open Group", 10L, 50);
        assertThat(enrollInOrg(orgId, ag.id(), 35L)).isEqualTo(HttpStatus.CREATED);
        assertThat(enrollInOrg(orgId, ag.id(), 36L)).isEqualTo(HttpStatus.CREATED);
        assertThat(enrollInOrg(orgId, ag.id(), 37L)).isEqualTo(HttpStatus.CREATED);
    }

    @Test
    void theEntitlementCacheIsFedFromTheCommercialStream() {
        long orgId = 103L;
        rabbitTemplate.convertAndSend(EventChannels.EXCHANGE, EventChannels.RK_SAAS_SUBSCRIPTION_CHANGED,
                new com.aulara.common.event.SaasSubscriptionChangedEvent(
                        orgId, "NONE", "TRIALING", "MEDIUM", 150, null, "provisioned"));

        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(entitlementCache.allowanceFor(orgId)).hasValue(150));
    }

    // ------------------------------------------------------------ tenancy (Phase 06)

    @Test
    @Tag("tenant-isolation")
    void coursesAreIsolatedAcrossOrganizations() {
        CourseResponse org2 = createInOrg(2, "Org Two Course");

        // Org-1 admin cannot read an org-2 course -> 404 (existence not revealed).
        HttpStatusCode crossOrg = rest().get().uri("/api/courses/" + org2.id())
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, "1")
                .exchange((req, res) -> res.getStatusCode());
        assertThat(crossOrg).isEqualTo(HttpStatus.NOT_FOUND);

        // The owning org can.
        CourseResponse fetched = rest().get().uri("/api/courses/" + org2.id())
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, "2")
                .retrieve().body(CourseResponse.class);
        assertThat(fetched.id()).isEqualTo(org2.id());
    }

    @Test
    void archivedCourseIsHiddenAndBlocksEnrollment() {
        CourseResponse course = createCourse("To Archive");
        GroupResponse group = createGroup(course.id(), "Archive Group", 10L, 5);

        CourseResponse archived = rest().post().uri("/api/courses/" + course.id() + "/archive")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .retrieve().body(CourseResponse.class);
        assertThat(archived.status()).isEqualTo("ARCHIVED");

        // Hidden from the active listing.
        CourseResponse[] list = rest().get().uri("/api/courses")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .retrieve().body(CourseResponse[].class);
        assertThat(list).extracting(CourseResponse::id).doesNotContain(course.id());

        // Blocks new enrollment, even through a still-active group.
        assertThat(enroll(group.id(), 20L)).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void courseWithUnknownBranchIsBadRequest() {
        HttpStatusCode status = rest().post().uri("/api/courses")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new CourseRequest("Branchy", 9999L))
                .exchange((req, res) -> res.getStatusCode());
        assertThat(status).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void courseAcceptsABranchFromTheRegistryReadModel() throws InterruptedException {
        // Register org 1's branch 5 through a registry event, then a course may reference it.
        rabbitTemplate.convertAndSend(EventChannels.EXCHANGE, EventChannels.RK_BRANCH_CREATED,
                new BranchCreatedEvent(1L, 5L, "Downtown"));
        waitForBranchRef(5L);

        CourseResponse created = rest().post().uri("/api/courses")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new CourseRequest("Branch Course", 5L))
                .retrieve().body(CourseResponse.class);
        assertThat(created.branchId()).isEqualTo(5L);
    }
}
