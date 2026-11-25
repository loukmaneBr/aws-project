package com.aulara.user;

import com.aulara.common.event.BranchCreatedEvent;
import com.aulara.common.event.OrganizationCreatedEvent;
import com.aulara.common.event.OrganizationUpdatedEvent;
import com.aulara.common.messaging.EventChannels;
import com.aulara.common.security.Role;
import com.aulara.common.security.SecurityHeaders;
import com.aulara.user.domain.enums.CapabilityPreset;
import com.aulara.user.domain.enums.StudentType;
import com.aulara.user.repository.BranchRefRepository;
import com.aulara.user.repository.OrganizationRefRepository;
import com.aulara.user.dto.request.AdminCreateUserRequest;
import com.aulara.user.dto.request.LoginRequest;
import com.aulara.user.dto.request.UpdateUserRequest;
import com.aulara.user.dto.request.ChangePasswordRequest;
import com.aulara.user.dto.request.LogoutRequest;
import com.aulara.user.dto.request.RefreshRequest;
import com.aulara.user.dto.response.AuthResponse;
import com.aulara.user.dto.response.ChildResponse;
import com.aulara.user.dto.response.GuardianResponse;
import com.aulara.user.dto.response.StudentRecipientsResponse;
import com.aulara.user.dto.response.UserDetailResponse;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Full-flow test of the v2 identity domain on real PostgreSQL + Redis (Testcontainers). The V1+V2
 * Flyway chain runs against a fresh database (validating the profile/guardian migration), the
 * bootstrap admin is seeded from properties (there is no public registration), and requests carry
 * the {@code X-User-*} headers the gateway would inject.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "eureka.client.enabled=false",
                "spring.jpa.hibernate.ddl-auto=validate",
                "aulara.bootstrap.admin.email=boss@aulara.test",
                "aulara.bootstrap.admin.password=boss-secret-1",
                "aulara.bootstrap.admin.name=Boss",
                // Phase 25 flipped the production default to slug-mandatory. This suite exercises the
                // pre-existing single-tenant center (org #1), which logs in without a slug during the
                // rollout window — so it pins the fallback on. Slug-mandatory behaviour has its own
                // coverage in SignupProvisioningIntegrationTest.
                "aulara.auth.default-org-fallback=true",
                // Phase H: exercise the past-due login/refresh lock (dark by default in production).
                "aulara.commercial.lock-on-past-due=true"
        })
@Testcontainers
class UserServiceIntegrationTest {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Container
    static GenericContainer<?> redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    @Container
    static RabbitMQContainer rabbit = new RabbitMQContainer("rabbitmq:3-management-alpine")
            .withStartupTimeout(java.time.Duration.ofMinutes(4));

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
        registry.add("spring.rabbitmq.host", rabbit::getHost);
        registry.add("spring.rabbitmq.port", rabbit::getAmqpPort);
        registry.add("spring.rabbitmq.username", rabbit::getAdminUsername);
        registry.add("spring.rabbitmq.password", rabbit::getAdminPassword);
    }

    @Autowired
    private Environment environment;
    @Autowired
    private StringRedisTemplate redisTemplate;
    @Autowired
    private RabbitTemplate rabbitTemplate;
    @Autowired
    private OrganizationRefRepository organizationRefs;
    @Autowired
    private BranchRefRepository branchRefs;
    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    private RestClient rest() {
        // Explicit JDK factory so PATCH works.
        return RestClient.builder()
                .baseUrl("http://localhost:" + environment.getProperty("local.server.port"))
                .requestFactory(new JdkClientHttpRequestFactory())
                .build();
    }

    private AdminCreateUserRequest parentReq(String name, String email) {
        return new AdminCreateUserRequest(name, email, "secret123", "0600000000", Role.PARENT,
                null, null, null, null);
    }

    private UserDetailResponse createAsAdmin(AdminCreateUserRequest request) {
        return rest().post().uri("/api/users")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .contentType(MediaType.APPLICATION_JSON).body(request)
                .retrieve().body(UserDetailResponse.class);
    }

    private HttpStatusCode createStatus(AdminCreateUserRequest request, String role) {
        return rest().post().uri("/api/users")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, role)
                .contentType(MediaType.APPLICATION_JSON).body(request)
                .exchange((req, res) -> res.getStatusCode());
    }

    private HttpStatusCode loginStatus(String email, String password) {
        return rest().post().uri("/api/users/login")
                .contentType(MediaType.APPLICATION_JSON).body(new LoginRequest(email, password, null))
                .exchange((req, res) -> res.getStatusCode());
    }

    // ------------------------------------------------------------ bootstrap & auth

    @Test
    void bootstrapAdminIsSeededAndCanLogin() {
        AuthResponse auth = rest().post().uri("/api/users/login")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new LoginRequest("boss@aulara.test", "boss-secret-1", null))
                .retrieve().body(AuthResponse.class);
        assertThat(auth).isNotNull();
        assertThat(auth.role()).isEqualTo(Role.OWNER);
        assertThat(auth.token()).isNotBlank();
    }

    @Test
    void deactivatedUserCannotLogin() {
        UserDetailResponse parent = createAsAdmin(parentReq("Deactivate Me", "gone@aulara.test"));
        assertThat(loginStatus("gone@aulara.test", "secret123")).isEqualTo(HttpStatus.OK);

        HttpStatusCode deleted = rest().delete().uri("/api/users/" + parent.id())
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .exchange((req, res) -> res.getStatusCode());
        assertThat(deleted).isEqualTo(HttpStatus.NO_CONTENT);

        assertThat(loginStatus("gone@aulara.test", "secret123")).isEqualTo(HttpStatus.UNAUTHORIZED);
        // The gateway-side lockout key is written too (Step 17: outstanding tokens die immediately).
        assertThat(redisTemplate.hasKey("aulara:user:deactivated:" + parent.id())).isTrue();
    }

    @Test
    void logoutWritesTokenToBlacklist() {
        String jti = "it-jti-" + System.nanoTime();
        HttpStatusCode status = rest().post().uri("/api/users/logout")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.AUTH_JTI, jti)
                .exchange((req, res) -> res.getStatusCode());
        assertThat(status).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(redisTemplate.hasKey("aulara:jwt:blacklist:" + jti)).isTrue();
    }

    // ------------------------------------------------ token lifecycle v2 (Phase 14)

    private AuthResponse login(String email, String password) {
        return rest().post().uri("/api/users/login")
                .contentType(MediaType.APPLICATION_JSON).body(new LoginRequest(email, password, null))
                .retrieve().body(AuthResponse.class);
    }

    private AuthResponse refresh(String refreshToken) {
        return rest().post().uri("/api/users/refresh")
                .contentType(MediaType.APPLICATION_JSON).body(new RefreshRequest(refreshToken))
                .retrieve().body(AuthResponse.class);
    }

    /** The refusal body, so the machine-readable code can be asserted. */
    private String refreshFailure(String refreshToken) {
        return rest().post().uri("/api/users/refresh")
                .contentType(MediaType.APPLICATION_JSON).body(new RefreshRequest(refreshToken))
                .exchange((req, res) -> {
                    assertThat(res.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
                    return new String(res.getBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                });
    }

    @Test
    void loginIssuesARefreshTokenAndRefreshRotatesIt() {
        createAsAdmin(parentReq("Rotating User", "rotate@aulara.test"));

        AuthResponse first = login("rotate@aulara.test", "secret123");
        assertThat(first.refreshToken()).isNotBlank();
        assertThat(first.expiresInSeconds()).isEqualTo(3600); // 1h access token (Phase 14)

        AuthResponse second = refresh(first.refreshToken());
        assertThat(second.token()).isNotBlank();
        assertThat(second.refreshToken())
                .as("every refresh rotates the token").isNotEqualTo(first.refreshToken());
        assertThat(second.userId()).isEqualTo(first.userId());

        // The rotated successor keeps working.
        assertThat(refresh(second.refreshToken()).refreshToken()).isNotBlank();
    }

    @Test
    void reusingARotatedRefreshTokenRevokesTheWholeFamily() {
        createAsAdmin(parentReq("Stolen Token", "stolen@aulara.test"));
        AuthResponse login = login("stolen@aulara.test", "secret123");
        AuthResponse rotated = refresh(login.refreshToken()); // login's token is now superseded

        // Presenting the superseded token is proof it leaked: refused, and the family dies with it.
        assertThat(refreshFailure(login.refreshToken())).contains("refresh_reused");

        // The thief is stopped *and* the legitimate successor is dead — both parties must sign in again.
        assertThat(refreshFailure(rotated.refreshToken()))
                .as("the whole family is revoked, not just the reused token")
                .contains("refresh_revoked");
    }

    @Test
    void changingThePasswordSignsOutEveryOtherDevice() {
        UserDetailResponse user = createAsAdmin(parentReq("Two Devices", "devices@aulara.test"));
        AuthResponse phone = login("devices@aulara.test", "secret123");
        AuthResponse laptop = login("devices@aulara.test", "secret123"); // a second family

        HttpStatusCode changed = rest().post().uri("/api/users/me/password")
                .header(SecurityHeaders.USER_ID, String.valueOf(user.id()))
                .header(SecurityHeaders.USER_ROLE, "PARENT")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new ChangePasswordRequest("secret123", "new-secret-456", laptop.refreshToken()))
                .exchange((req, res) -> res.getStatusCode());
        assertThat(changed).isEqualTo(HttpStatus.NO_CONTENT);

        // The device that changed the password keeps its session; the other one is signed out.
        assertThat(refresh(laptop.refreshToken()).refreshToken()).isNotBlank();
        assertThat(refreshFailure(phone.refreshToken())).contains("refresh_revoked");

        // The new password is in force.
        assertThat(loginStatus("devices@aulara.test", "secret123")).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(loginStatus("devices@aulara.test", "new-secret-456")).isEqualTo(HttpStatus.OK);
    }

    @Test
    void deactivationRevokesRefreshFamiliesSoNoNewAccessTokenCanBeMinted() {
        UserDetailResponse user = createAsAdmin(parentReq("Locked Out", "lockout@aulara.test"));
        AuthResponse session = login("lockout@aulara.test", "secret123");

        rest().delete().uri("/api/users/" + user.id())
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .retrieve().toBodilessEntity();

        // This is the compensation for the Redis blacklist failing open: even with Redis unavailable,
        // a deactivated user cannot mint a fresh access token, so lockout completes within 1h.
        assertThat(refreshFailure(session.refreshToken())).contains("refresh_revoked");
    }

    @Test
    void logoutRevokesTheDeviceFamilyToo() {
        createAsAdmin(parentReq("Signing Off", "signoff@aulara.test"));
        AuthResponse session = login("signoff@aulara.test", "secret123");

        rest().post().uri("/api/users/logout")
                .header(SecurityHeaders.USER_ID, String.valueOf(session.userId()))
                .header(SecurityHeaders.USER_ROLE, "PARENT")
                .header(SecurityHeaders.AUTH_JTI, "jti-" + System.nanoTime())
                .contentType(MediaType.APPLICATION_JSON)
                .body(new LogoutRequest(session.refreshToken()))
                .retrieve().toBodilessEntity();

        assertThat(refreshFailure(session.refreshToken())).contains("refresh_revoked");
    }

    @Test
    void anUnknownRefreshTokenIsRefusedAsInvalid() {
        assertThat(refreshFailure("not-a-real-refresh-token")).contains("refresh_invalid");
    }

    // ------------------------------------------------------------ admin creation rules

    @Test
    void minorWithTwoGuardiansIsCreatedAtomically() {
        Long p1 = createAsAdmin(parentReq("Guardian One", "g1@aulara.test")).id();
        Long p2 = createAsAdmin(parentReq("Guardian Two", "g2@aulara.test")).id();

        UserDetailResponse child = createAsAdmin(new AdminCreateUserRequest(
                "Little Kid", null, null, null, Role.STUDENT,
                StudentType.MINOR, LocalDate.of(2016, 4, 12), null, List.of(p1, p2)));

        assertThat(child.email()).isNull();
        assertThat(child.studentType()).isEqualTo(StudentType.MINOR);
        assertThat(child.guardians()).extracting(GuardianResponse::userId).containsExactlyInAnyOrder(p1, p2);

        // Both guardians see the child.
        ChildResponse[] ofP1 = rest().get().uri("/api/users/parents/" + p1 + "/children")
                .header(SecurityHeaders.USER_ID, String.valueOf(p1)).header(SecurityHeaders.USER_ROLE, "PARENT")
                .retrieve().body(ChildResponse[].class);
        assertThat(ofP1).extracting(ChildResponse::studentId).contains(child.id());

        // Recipients for a minor = the guardians.
        StudentRecipientsResponse recipients = rest().get()
                .uri("/api/users/students/" + child.id() + "/parent")
                .retrieve().body(StudentRecipientsResponse.class);
        assertThat(recipients.recipientIds()).containsExactlyInAnyOrder(p1, p2);
    }

    @Test
    void minorWithoutGuardianIsRejected() {
        HttpStatusCode status = createStatus(new AdminCreateUserRequest(
                "Orphan Input", null, null, null, Role.STUDENT,
                StudentType.MINOR, null, null, List.of()), "ORG_ADMIN");
        assertThat(status).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void minorWithCredentialsIsRejected() {
        Long p1 = createAsAdmin(parentReq("Guardian Three", "g3@aulara.test")).id();
        HttpStatusCode status = createStatus(new AdminCreateUserRequest(
                "Wrong Minor", "kid@aulara.test", "pw", null, Role.STUDENT,
                StudentType.MINOR, null, null, List.of(p1)), "ORG_ADMIN");
        assertThat(status).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void adultStudentLogsInAndIsOwnRecipient() {
        UserDetailResponse adult = createAsAdmin(new AdminCreateUserRequest(
                "Grown Student", "adult1@aulara.test", "secret123", "0611111111", Role.STUDENT,
                StudentType.ADULT, LocalDate.of(2001, 1, 1), null, null));

        assertThat(loginStatus("adult1@aulara.test", "secret123")).isEqualTo(HttpStatus.OK);

        StudentRecipientsResponse recipients = rest().get()
                .uri("/api/users/students/" + adult.id() + "/parent")
                .retrieve().body(StudentRecipientsResponse.class);
        assertThat(recipients.recipientIds()).containsExactly(adult.id());
    }

    @Test
    void teacherGetsProfileWithSubjectArea() {
        UserDetailResponse teacher = createAsAdmin(new AdminCreateUserRequest(
                "Prof Lang", "prof.lang@aulara.test", "secret123", null, Role.TEACHER,
                null, null, "Languages", null));
        assertThat(teacher.subjectArea()).isEqualTo("Languages");
    }

    @Test
    void duplicateEmailIsConflict() {
        createAsAdmin(parentReq("Dup One", "dup@aulara.test"));
        assertThat(createStatus(parentReq("Dup Two", "dup@aulara.test"), "ORG_ADMIN"))
                .isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void familyRolesCannotCreateUsers() {
        // A PARENT or STUDENT is not an operator and may never create accounts.
        assertThat(createStatus(parentReq("Nope", "nope@aulara.test"), "PARENT"))
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(createStatus(parentReq("Nope Two", "nope2@aulara.test"), "STUDENT"))
                .isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void staffAndBranchManagerCanRegisterFamilies() {
        // Onboarding new students and parents is inherent front-desk work for STAFF and BRANCH_MANAGER
        // (by role, no capability grant required).
        assertThat(createStatus(parentReq("Parent By Staff", "p.by.staff@aulara.test"), "STAFF"))
                .isEqualTo(HttpStatus.CREATED);
        assertThat(createStatus(new AdminCreateUserRequest(
                "Student By Staff", "s.by.staff@aulara.test", "secret123", null, Role.STUDENT,
                StudentType.ADULT, LocalDate.of(2001, 1, 1), null, null), "STAFF"))
                .isEqualTo(HttpStatus.CREATED);
        assertThat(createStatus(parentReq("Parent By BM", "p.by.bm@aulara.test"), "BRANCH_MANAGER"))
                .isEqualTo(HttpStatus.CREATED);
        assertThat(createStatus(new AdminCreateUserRequest(
                "Student By BM", "s.by.bm@aulara.test", "secret123", null, Role.STUDENT,
                StudentType.ADULT, LocalDate.of(2002, 2, 2), null, null), "BRANCH_MANAGER"))
                .isEqualTo(HttpStatus.CREATED);
    }

    @Test
    void staffAndBranchManagerCannotCreatePrivilegedAccounts() {
        // Scope is families only: STAFF/BRANCH_MANAGER can never mint teachers, staff or managers.
        for (String caller : new String[]{"STAFF", "BRANCH_MANAGER"}) {
            String tag = caller.toLowerCase();
            assertThat(createStatus(new AdminCreateUserRequest(
                    "Teacher " + caller, "t." + tag + "@aulara.test", "secret123", null,
                    Role.TEACHER, null, null, "Maths", null), caller))
                    .isEqualTo(HttpStatus.FORBIDDEN);
            assertThat(createStatus(new AdminCreateUserRequest(
                    "Staff " + caller, "s2." + tag + "@aulara.test", "secret123", null,
                    Role.STAFF, null, null, null, null), caller))
                    .isEqualTo(HttpStatus.FORBIDDEN);
            assertThat(createStatus(new AdminCreateUserRequest(
                    "Manager " + caller, "m." + tag + "@aulara.test", "secret123", null,
                    Role.BRANCH_MANAGER, null, null, null, null), caller))
                    .isEqualTo(HttpStatus.FORBIDDEN);
        }
    }

    @Test
    void staffCanEditDeactivateReactivateFamilies() {
        Long studentId = createAsAdmin(new AdminCreateUserRequest(
                "Editable Student", "edit.stu@aulara.test", "secret123", null, Role.STUDENT,
                StudentType.ADULT, LocalDate.of(2001, 1, 1), null, null)).id();

        HttpStatusCode edit = rest().patch().uri("/api/users/" + studentId)
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "STAFF")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new UpdateUserRequest("Edited By Staff", null, "0611111111", null, null))
                .exchange((req, res) -> res.getStatusCode());
        assertThat(edit).isEqualTo(HttpStatus.OK);

        HttpStatusCode deactivate = rest().delete().uri("/api/users/" + studentId)
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "BRANCH_MANAGER")
                .exchange((req, res) -> res.getStatusCode());
        assertThat(deactivate).isEqualTo(HttpStatus.NO_CONTENT);

        HttpStatusCode reactivate = rest().post().uri("/api/users/" + studentId + "/reactivate")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "STAFF")
                .exchange((req, res) -> res.getStatusCode());
        assertThat(reactivate).isEqualTo(HttpStatus.NO_CONTENT);
    }

    @Test
    void staffCannotEditOrDeactivateNonFamily() {
        Long teacherId = createAsAdmin(new AdminCreateUserRequest(
                "Untouchable Teacher", "untouch.t@aulara.test", "secret123", null, Role.TEACHER,
                null, null, "Maths", null)).id();

        HttpStatusCode edit = rest().patch().uri("/api/users/" + teacherId)
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "STAFF")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new UpdateUserRequest("Hijacked", null, null, null, null))
                .exchange((req, res) -> res.getStatusCode());
        assertThat(edit).isEqualTo(HttpStatus.FORBIDDEN);

        HttpStatusCode deactivate = rest().delete().uri("/api/users/" + teacherId)
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "STAFF")
                .exchange((req, res) -> res.getStatusCode());
        assertThat(deactivate).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void staffMayListFamiliesOnly() {
        HttpStatusCode students = rest().get().uri("/api/users?role=STUDENT")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "STAFF")
                .exchange((req, res) -> res.getStatusCode());
        assertThat(students).isEqualTo(HttpStatus.OK); // students/parents: allowed

        HttpStatusCode everyone = rest().get().uri("/api/users")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "STAFF")
                .exchange((req, res) -> res.getStatusCode());
        assertThat(everyone).isEqualTo(HttpStatus.FORBIDDEN); // no family filter: forbidden

        HttpStatusCode teachers = rest().get().uri("/api/users?role=TEACHER")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "STAFF")
                .exchange((req, res) -> res.getStatusCode());
        assertThat(teachers).isEqualTo(HttpStatus.FORBIDDEN); // non-family filter: forbidden
    }

    @Test
    void branchManagerManagesStaffAndTeachersInOwnBranch() throws InterruptedException {
        long org = 40L, myBranch = 940L, otherBranch = 941L;
        registerSchool(org, "bm-scope-org", myBranch, otherBranch);

        assertThat(bm(org, myBranch, "POST", "/api/users",
                "{\"name\":\"Desk A\",\"email\":\"deska@bm.test\",\"password\":\"secret123\",\"role\":\"STAFF\",\"branchIds\":[" + myBranch + "]}"))
                .isEqualTo(HttpStatus.CREATED);
        assertThat(bm(org, myBranch, "POST", "/api/users",
                "{\"name\":\"Prof A\",\"email\":\"profa@bm.test\",\"password\":\"secret123\",\"role\":\"TEACHER\",\"subjectArea\":\"Maths\",\"branchIds\":[" + myBranch + "]}"))
                .isEqualTo(HttpStatus.CREATED);

        long deskId = createStaffAsAdmin(org, "managed@bm.test", myBranch);
        assertThat(bm(org, myBranch, "PATCH", "/api/users/" + deskId, "{\"phone\":\"0600000000\"}"))
                .isEqualTo(HttpStatus.OK);
        assertThat(bm(org, myBranch, "DELETE", "/api/users/" + deskId, null)).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(bm(org, myBranch, "POST", "/api/users/" + deskId + "/reactivate", null))
                .isEqualTo(HttpStatus.NO_CONTENT);
    }

    @Test
    void branchManagerCannotEscalateOrCrossBranch() throws InterruptedException {
        long org = 41L, myBranch = 950L, otherBranch = 951L;
        registerSchool(org, "bm-esc-org", myBranch, otherBranch);

        // staff at another branch, org-wide staff, staff with capabilities, and privileged roles: all refused.
        assertThat(bm(org, myBranch, "POST", "/api/users",
                "{\"name\":\"X\",\"email\":\"x@esc.test\",\"password\":\"secret123\",\"role\":\"STAFF\",\"branchIds\":[" + otherBranch + "]}"))
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(bm(org, myBranch, "POST", "/api/users",
                "{\"name\":\"Y\",\"email\":\"y@esc.test\",\"password\":\"secret123\",\"role\":\"STAFF\"}"))
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(bm(org, myBranch, "POST", "/api/users",
                "{\"name\":\"Z\",\"email\":\"z@esc.test\",\"password\":\"secret123\",\"role\":\"STAFF\",\"branchIds\":[" + myBranch + "],\"capabilities\":[\"VIEW_FINANCE\"]}"))
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(bm(org, myBranch, "POST", "/api/users",
                "{\"name\":\"Adm\",\"email\":\"adm@esc.test\",\"password\":\"secret123\",\"role\":\"ORG_ADMIN\"}"))
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(bm(org, myBranch, "POST", "/api/users",
                "{\"name\":\"Mgr\",\"email\":\"mgr@esc.test\",\"password\":\"secret123\",\"role\":\"BRANCH_MANAGER\",\"branchIds\":[" + myBranch + "]}"))
                .isEqualTo(HttpStatus.FORBIDDEN);

        // cannot manage a staff member at another branch, nor reassign a staff member's branch.
        long otherDesk = createStaffAsAdmin(org, "otherdesk@esc.test", otherBranch);
        assertThat(bm(org, myBranch, "DELETE", "/api/users/" + otherDesk, null)).isEqualTo(HttpStatus.FORBIDDEN);
        long myDesk = createStaffAsAdmin(org, "mydesk@esc.test", myBranch);
        assertThat(bm(org, myBranch, "PATCH", "/api/users/" + myDesk, "{\"branchIds\":[" + otherBranch + "]}"))
                .isEqualTo(HttpStatus.FORBIDDEN);
    }

    // ------------------------------------------------------------ update / search / stats / me

    @Test
    void patchUpdatesUserAndProfile() {
        UserDetailResponse teacher = createAsAdmin(new AdminCreateUserRequest(
                "Patch Teacher", "patch.t@aulara.test", "secret123", "0622222222", Role.TEACHER,
                null, null, "Maths", null));

        UserDetailResponse updated = rest().patch().uri("/api/users/" + teacher.id())
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new UpdateUserRequest("Patched Name", null, "0633333333", "Physics", null))
                .retrieve().body(UserDetailResponse.class);

        assertThat(updated.name()).isEqualTo("Patched Name");
        assertThat(updated.phone()).isEqualTo("0633333333");
        assertThat(updated.subjectArea()).isEqualTo("Physics");
    }

    @Test
    void searchFiltersAndPaginates() {
        createAsAdmin(new AdminCreateUserRequest("Zoe Searchable", "zoe.search@aulara.test", "secret123",
                null, Role.TEACHER, null, null, "Chem", null));

        String page = rest().get().uri("/api/users?role=TEACHER&q=searchable&page=0&size=1")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .retrieve().body(String.class);

        assertThat(page).contains("\"content\"").contains("Zoe Searchable")
                .contains("\"totalElements\"").contains("\"totalPages\"");

        HttpStatusCode nonAdmin = rest().get().uri("/api/users?role=TEACHER")
                .header(SecurityHeaders.USER_ID, "9").header(SecurityHeaders.USER_ROLE, "TEACHER")
                .exchange((req, res) -> res.getStatusCode());
        assertThat(nonAdmin).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void statsCountsActiveStudentsAndRoles() {
        createAsAdmin(new AdminCreateUserRequest("Stat Student", "stat.s@aulara.test", "secret123",
                null, Role.STUDENT, StudentType.ADULT, null, null, null));

        String stats = rest().get().uri("/api/users/stats")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .retrieve().body(String.class);
        assertThat(stats).contains("activeStudents").contains("countsByRole").contains("STUDENT");
    }

    @Test
    void meReturnsRoleSpecificProfileWithChildren() {
        UserDetailResponse parent = createAsAdmin(parentReq("Me Parent", "me.parent@aulara.test"));
        createAsAdmin(new AdminCreateUserRequest("Me Kid", null, null, null, Role.STUDENT,
                StudentType.MINOR, null, null, List.of(parent.id())));

        UserDetailResponse me = rest().get().uri("/api/users/me")
                .header(SecurityHeaders.USER_ID, String.valueOf(parent.id()))
                .header(SecurityHeaders.USER_ROLE, "PARENT")
                .retrieve().body(UserDetailResponse.class);

        assertThat(me.role()).isEqualTo(Role.PARENT);
        assertThat(me.children()).extracting(ChildResponse::name).contains("Me Kid");
    }

    // ------------------------------------------------------------ scoping & hygiene

    // ------------------------------------------------ platform rules (Role 1/2): teacher limit, owner-only, passwords

    @Autowired
    private com.aulara.user.service.TeacherEntitlements teacherEntitlements;

    private HttpStatusCode userCall(String method, String uri, long orgId, String role, String userId, String json) {
        if ("DELETE".equals(method)) {
            return rest().delete().uri(uri).header(SecurityHeaders.USER_ID, userId)
                    .header(SecurityHeaders.USER_ROLE, role).header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                    .exchange((rq, rs) -> rs.getStatusCode());
        }
        org.springframework.web.client.RestClient.RequestBodySpec spec =
                ("PATCH".equals(method) ? rest().patch().uri(uri) : rest().post().uri(uri))
                        .header(SecurityHeaders.USER_ID, userId).header(SecurityHeaders.USER_ROLE, role)
                        .header(SecurityHeaders.ORG_ID, String.valueOf(orgId)).contentType(MediaType.APPLICATION_JSON);
        return (json == null ? spec : spec.body(json)).exchange((rq, rs) -> rs.getStatusCode());
    }

    private Long createIn(long orgId, String callerRole, String json) {
        return rest().post().uri("/api/users")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, callerRole)
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId)).contentType(MediaType.APPLICATION_JSON)
                .body(json).retrieve().body(UserDetailResponse.class).id();
    }

    private String teacherJson(String email) {
        return "{\"name\":\"T " + email + "\",\"email\":\"" + email + "\",\"password\":\"secret123\","
                + "\"role\":\"TEACHER\",\"subjectArea\":\"Math\"}";
    }

    @Test
    void thePlansTeacherLimitRefusesTheNextTeacherAndFreesUpOnDeactivation() {
        long org = 88;
        teacherEntitlements.putAllowance(org, 2);
        Long first = createIn(org, "ORG_ADMIN", teacherJson("limit1@aulara.test"));
        createIn(org, "ORG_ADMIN", teacherJson("limit2@aulara.test"));

        String refused = rest().post().uri("/api/users")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(org)).contentType(MediaType.APPLICATION_JSON)
                .body(teacherJson("limit3@aulara.test"))
                .exchange((rq, rs) -> rs.getStatusCode().value() + " " + new String(rs.getBody().readAllBytes()));
        assertThat(refused).startsWith("422").contains("upgrade_required").contains("2 of 2 active teachers");

        // Only teachers count: a parent is created freely, and another school has no limit at all.
        assertThat(userCall("POST", "/api/users", org, "ORG_ADMIN", "1",
                "{\"name\":\"P\",\"email\":\"limitparent@aulara.test\",\"password\":\"secret123\",\"role\":\"PARENT\"}"))
                .isEqualTo(HttpStatus.CREATED);
        createIn(89, "ORG_ADMIN", teacherJson("otherschool@aulara.test"));

        // Deactivating one frees a seat; reactivating it would use the seat again.
        assertThat(userCall("DELETE", "/api/users/" + first, org, "ORG_ADMIN", "1", null)).isEqualTo(HttpStatus.NO_CONTENT);
        Long third = createIn(org, "ORG_ADMIN", teacherJson("limit3@aulara.test"));
        assertThat(third).isNotNull();
        assertThat(userCall("POST", "/api/users/" + first + "/reactivate", org, "ORG_ADMIN", "1", null).value())
                .isEqualTo(422);

        // A raised limit takes effect: the same reactivation now succeeds.
        teacherEntitlements.putAllowance(org, 3);
        assertThat(userCall("POST", "/api/users/" + first + "/reactivate", org, "ORG_ADMIN", "1", null))
                .isEqualTo(HttpStatus.NO_CONTENT);
    }

    @Test
    void onlyAnOwnerManagesOwnerAndAdminAccounts() {
        long org = 90;
        Long owner2 = createIn(org, "OWNER", "{\"name\":\"Second Owner\",\"email\":\"owner2.own@aulara.test\","
                + "\"password\":\"secret123\",\"role\":\"OWNER\"}");
        Long admin2 = createIn(org, "OWNER", "{\"name\":\"Other Admin\",\"email\":\"admin2.own@aulara.test\","
                + "\"password\":\"secret123\",\"role\":\"ORG_ADMIN\"}");
        Long staff = createIn(org, "OWNER", "{\"name\":\"Desk\",\"email\":\"desk.own@aulara.test\","
                + "\"password\":\"secret123\",\"role\":\"STAFF\"}");
        String caller = "55"; // an ORG_ADMIN who is none of the targets

        assertThat(userCall("PATCH", "/api/users/" + owner2, org, "ORG_ADMIN", caller, "{\"email\":\"takeover@aulara.test\"}"))
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(userCall("PATCH", "/api/users/" + admin2, org, "ORG_ADMIN", caller, "{\"phone\":\"0600\"}"))
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(userCall("DELETE", "/api/users/" + owner2, org, "ORG_ADMIN", caller, null)).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(userCall("DELETE", "/api/users/" + admin2, org, "ORG_ADMIN", caller, null)).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(userCall("POST", "/api/users/" + admin2 + "/reactivate", org, "ORG_ADMIN", caller, null))
                .isEqualTo(HttpStatus.FORBIDDEN);
        // The capability list is part of the account too: an admin cannot rewrite an owner's or admin's, not even to "none".
        assertThat(userCall("PATCH", "/api/users/" + owner2 + "/capabilities", org, "ORG_ADMIN", caller,
                "{\"capabilities\":[]}")).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(userCall("PATCH", "/api/users/" + admin2 + "/capabilities", org, "ORG_ADMIN", caller,
                "{\"capabilities\":[]}")).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(userCall("PATCH", "/api/users/" + staff + "/capabilities", org, "ORG_ADMIN", caller,
                "{\"capabilities\":[\"VIEW_FINANCE\"]}")).isEqualTo(HttpStatus.OK);

        // A person may still edit their own profile, but not deactivate themself.
        assertThat(userCall("PATCH", "/api/users/" + admin2, org, "ORG_ADMIN", String.valueOf(admin2), "{\"phone\":\"0611\"}"))
                .isEqualTo(HttpStatus.OK);
        assertThat(userCall("DELETE", "/api/users/" + admin2, org, "ORG_ADMIN", String.valueOf(admin2), null))
                .isEqualTo(HttpStatus.FORBIDDEN);

        // Everyone else stays an admin's to manage; an owner manages admins and other owners.
        assertThat(userCall("PATCH", "/api/users/" + staff, org, "ORG_ADMIN", caller, "{\"phone\":\"0622\"}"))
                .isEqualTo(HttpStatus.OK);
        assertThat(userCall("PATCH", "/api/users/" + admin2, org, "OWNER", "1", "{\"phone\":\"0633\"}"))
                .isEqualTo(HttpStatus.OK);
        assertThat(userCall("DELETE", "/api/users/" + admin2, org, "OWNER", "1", null)).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(userCall("POST", "/api/users/" + admin2 + "/reactivate", org, "OWNER", "1", null))
                .isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(userCall("PATCH", "/api/users/" + owner2, org, "OWNER", "1", "{\"phone\":\"0644\"}"))
                .isEqualTo(HttpStatus.OK);
    }

    @Test
    void anAdminCreatedAccountNeedsAPasswordOfAtLeastEightCharacters() {
        String base = "{\"name\":\"Pw\",\"email\":\"%s\",\"role\":\"PARENT\",\"password\":\"%s\"}";
        assertThat(userCall("POST", "/api/users", 1, "ORG_ADMIN", "1", String.format(base, "pw7@aulara.test", "1234567")))
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(userCall("POST", "/api/users", 1, "ORG_ADMIN", "1", String.format(base, "pw8@aulara.test", "12345678")))
                .isEqualTo(HttpStatus.CREATED);
    }

    @Test
    void theInternalStatsCountActiveUsersPerSchoolAndNameTheOwner() {
        long org = 91;
        createIn(org, "OWNER", "{\"name\":\"Stats Owner\",\"email\":\"stats.owner@aulara.test\","
                + "\"password\":\"secret123\",\"role\":\"OWNER\"}");
        createIn(org, "ORG_ADMIN", teacherJson("stats.t1@aulara.test"));
        createIn(org, "ORG_ADMIN", teacherJson("stats.t2@aulara.test"));
        createIn(org, "ORG_ADMIN", "{\"name\":\"Stats Parent\",\"email\":\"stats.parent@aulara.test\","
                + "\"password\":\"secret123\",\"role\":\"PARENT\"}");
        createIn(org, "ORG_ADMIN", "{\"name\":\"Stats Student\",\"email\":\"stats.student@aulara.test\","
                + "\"password\":\"secret123\",\"role\":\"STUDENT\",\"studentType\":\"ADULT\",\"dateOfBirth\":\"2000-01-01\"}");

        var stats = rest().get().uri("/internal/stats/by-org").retrieve()
                .body(new org.springframework.core.ParameterizedTypeReference<
                        java.util.Map<String, java.util.Map<String, Integer>>>() { });
        var row = stats.get("91");
        assertThat(row.get("users")).isEqualTo(5);
        assertThat(row.get("teachers")).isEqualTo(2);
        assertThat(row.get("students")).isEqualTo(1);
        assertThat(row.get("parents")).isEqualTo(1);
        assertThat(row.get("staff")).isEqualTo(1); // the owner

        // A school reading only itself gets its own row and no other school's.
        var mine = rest().get().uri("/internal/stats/by-org?organizationId=91").retrieve()
                .body(new org.springframework.core.ParameterizedTypeReference<
                        java.util.Map<String, java.util.Map<String, Integer>>>() { });
        assertThat(mine).containsOnlyKeys("91");
        assertThat(mine.get("91").get("teachers")).isEqualTo(2);
        assertThat(rest().get().uri("/internal/stats/by-org?organizationId=987654").retrieve()
                .body(new org.springframework.core.ParameterizedTypeReference<
                        java.util.Map<String, java.util.Map<String, Integer>>>() { })).isEmpty();

        String owner = rest().get().uri("/internal/stats/owner?organizationId=91").retrieve().body(String.class);
        assertThat(owner).contains("Stats Owner").contains("stats.owner@aulara.test").contains("\"active\":true");
    }

    @Test
    void aHeaderlessInternalCallMayListAParentsChildren() {
        // session-service resolves a parent's children for the parent's own sessions/attendance reads with no end-user
        // identity (service-to-service). Requiring one answered 403 → a 503 for every parent.
        Long parent = createAsAdmin(parentReq("Internal Parent", "internal.parent@aulara.test")).id();
        UserDetailResponse child = createAsAdmin(new AdminCreateUserRequest(
                "Internal Kid", null, null, null, Role.STUDENT,
                StudentType.MINOR, LocalDate.of(2016, 4, 12), null, List.of(parent)));

        ChildResponse[] children = rest().get().uri("/api/users/parents/" + parent + "/children")
                .retrieve().body(ChildResponse[].class);

        assertThat(children).extracting(ChildResponse::studentId).containsExactly(child.id());
    }

    @Test
    void parentCannotListAnotherParentsChildren() {
        Long p1 = createAsAdmin(parentReq("Scope P1", "scope.p1@aulara.test")).id();
        Long p2 = createAsAdmin(parentReq("Scope P2", "scope.p2@aulara.test")).id();

        HttpStatusCode status = rest().get().uri("/api/users/parents/" + p1 + "/children")
                .header(SecurityHeaders.USER_ID, String.valueOf(p2)).header(SecurityHeaders.USER_ROLE, "PARENT")
                .exchange((req, res) -> res.getStatusCode());
        assertThat(status).isEqualTo(HttpStatus.FORBIDDEN);
    }

    // ------------------------------------------------------------ SEC-002: lookup authorization

    @Test
    void sec002NonAdminCannotReadAnotherUserButCanReadSelf() {
        Long victim = createAsAdmin(parentReq("Sec Victim", "sec.victim@aulara.test")).id();
        Long snoop = createAsAdmin(parentReq("Sec Snoop", "sec.snoop@aulara.test")).id();

        // A parent iterating /api/users/{id} to scrape emails/phones is refused for anyone but themselves.
        HttpStatusCode other = rest().get().uri("/api/users/" + victim)
                .header(SecurityHeaders.USER_ID, String.valueOf(snoop)).header(SecurityHeaders.USER_ROLE, "PARENT")
                .exchange((req, res) -> res.getStatusCode());
        assertThat(other).as("SEC-002: a non-admin cannot read another user's PII").isEqualTo(HttpStatus.FORBIDDEN);

        HttpStatusCode self = rest().get().uri("/api/users/" + snoop)
                .header(SecurityHeaders.USER_ID, String.valueOf(snoop)).header(SecurityHeaders.USER_ROLE, "PARENT")
                .exchange((req, res) -> res.getStatusCode());
        assertThat(self).as("but may read their own record").isEqualTo(HttpStatus.OK);
    }

    @Test
    void sec002NonAdminCannotEnumerateIdsByRole() {
        HttpStatusCode status = rest().get().uri("/api/users/ids?role=OWNER")
                .header(SecurityHeaders.USER_ID, "9").header(SecurityHeaders.USER_ROLE, "PARENT")
                .exchange((req, res) -> res.getStatusCode());
        assertThat(status).as("SEC-002: no admin/owner enumeration for a tenant user").isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void sec002NonAdminCannotListGuardiansButInternalStillResolves() {
        Long p1 = createAsAdmin(parentReq("Guard Parent", "guard.parent@aulara.test")).id();
        Long child = createAsAdmin(new AdminCreateUserRequest("Guarded Kid", null, null, null, Role.STUDENT,
                StudentType.MINOR, LocalDate.of(2016, 1, 1), null, List.of(p1))).id();

        HttpStatusCode viaGateway = rest().get().uri("/api/users/students/" + child + "/guardians")
                .header(SecurityHeaders.USER_ID, "9").header(SecurityHeaders.USER_ROLE, "PARENT")
                .exchange((req, res) -> res.getStatusCode());
        assertThat(viaGateway).as("SEC-002: guardians' contact data is not readable by any tenant user")
                .isEqualTo(HttpStatus.FORBIDDEN);

        // The headerless internal resolution path (notification fan-out) is unchanged.
        GuardianResponse[] internal = rest().get().uri("/api/users/students/" + child + "/guardians")
                .retrieve().body(GuardianResponse[].class);
        assertThat(internal).extracting(GuardianResponse::userId).contains(p1);
    }

    // ------------------------------------------------------------ SEC-001: per-account lockout

    @Test
    void sec001AccountLocksAfterRepeatedFailuresEvenWithCorrectPassword() {
        createAsAdmin(new AdminCreateUserRequest("Lock Target", "lock.target@aulara.test", "secret123",
                null, Role.TEACHER, null, null, "Math", null));

        // The default threshold is 10 failures within the window; each wrong attempt returns a generic 401.
        for (int i = 0; i < 10; i++) {
            assertThat(loginStatus("lock.target@aulara.test", "wrong-password"))
                    .as("wrong-password attempt " + i).isEqualTo(HttpStatus.UNAUTHORIZED);
        }
        // Now locked: even the CORRECT password is refused with 429. The lock is keyed by account (the
        // service never sees the client IP), so rotating the source address cannot evade it.
        assertThat(loginStatus("lock.target@aulara.test", "secret123"))
                .as("SEC-001: account locked regardless of credentials/IP").isEqualTo(HttpStatus.TOO_MANY_REQUESTS);

        // A different account is unaffected by this one's failures (the lock is per-account, not global).
        createAsAdmin(new AdminCreateUserRequest("Untouched", "untouched@aulara.test", "secret123",
                null, Role.TEACHER, null, null, "Math", null));
        assertThat(loginStatus("untouched@aulara.test", "secret123")).isEqualTo(HttpStatus.OK);
    }

    // ------------------------------------------------------------ SEC-008: email normalization

    @Test
    void sec008EmailIsCaseInsensitiveOnCreateAndLogin() {
        createAsAdmin(new AdminCreateUserRequest("Case User", "Mixed.Case@Aulara.test", "secret123",
                null, Role.TEACHER, null, null, "Math", null));

        // Login works regardless of the case typed — the email is stored and matched in canonical form.
        assertThat(loginStatus("mixed.case@aulara.test", "secret123")).isEqualTo(HttpStatus.OK);
        assertThat(loginStatus("MIXED.CASE@AULARA.TEST", "secret123")).isEqualTo(HttpStatus.OK);

        // A case-variant of an existing email cannot create a second (again-unreachable) account.
        HttpStatusCode dup = createStatus(new AdminCreateUserRequest("Dup", "MIXED.case@aulara.TEST", "secret123",
                null, Role.TEACHER, null, null, "Math", null), "ORG_ADMIN");
        assertThat(dup).as("SEC-008: case-variant duplicate rejected").isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void passwordIsNeverSerialized() {
        UserDetailResponse parent = createAsAdmin(parentReq("Hygiene Check", "hygiene@aulara.test"));
        String json = rest().get().uri("/api/users/" + parent.id()).retrieve().body(String.class);
        assertThat(json).doesNotContainIgnoringCase("password").doesNotContain("secret123");
    }

    @Test
    void idsByRoleIsHeaderlessInternal() {
        UserDetailResponse teacher = createAsAdmin(new AdminCreateUserRequest(
                "Ids Teacher", "ids.teacher@aulara.test", "secret123", null, Role.TEACHER,
                null, null, "History", null));
        Long[] ids = rest().get().uri("/api/users/ids?role=TEACHER").retrieve().body(Long[].class);
        assertThat(ids).contains(teacher.id());
    }

    @Test
    void internalLookupWorksWithoutIdentityHeaders() {
        // Service-to-service path (course-service validating a teacher) carries no X-User-* headers.
        UserDetailResponse teacher = createAsAdmin(new AdminCreateUserRequest(
                "Internal Lookup", "internal.t@aulara.test", "secret123", null, Role.TEACHER,
                null, null, null, null));
        String json = rest().get().uri("/api/users/" + teacher.id()).retrieve().body(String.class);
        assertThat(json).contains("\"role\":\"TEACHER\"");
    }

    @Test
    void openApiDocsAreServed() {
        String docs = rest().get().uri("/v3/api-docs").retrieve().body(String.class);
        assertThat(docs).contains("\"openapi\"").contains("\"paths\"");
    }

    // ------------------------------------------------------------ tenancy (Phase 03)

    private UserDetailResponse createInOrg(long orgId, AdminCreateUserRequest request) {
        return rest().post().uri("/api/users")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .contentType(MediaType.APPLICATION_JSON).body(request)
                .retrieve().body(UserDetailResponse.class);
    }

    @Test
    void purgeRemovesEveryRowForAnOrg() {
        long org = 700;
        createInOrg(org, parentReq("Leaving Parent A", "a@leaving.test"));
        createInOrg(org, parentReq("Leaving Parent B", "b@leaving.test"));
        assertThat(orgRowCount(org)).as("seeded rows exist").isGreaterThan(0);

        rest().delete().uri("/internal/purge?organizationId=" + org).retrieve().toBodilessEntity();

        assertThat(orgRowCount(org)).as("no residue after purge").isZero();
    }

    /** Total rows across every table in this DB that has an organization_id, for the given org. */
    private long orgRowCount(long org) {
        java.util.List<String> tables = jdbcTemplate.queryForList(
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
    @Tag("tenant-isolation")
    void sameEmailAllowedInDifferentOrganizations() {
        // Default org (no X-Org-Id) is org 1; org 2 may reuse the email — uniqueness is per org now.
        createAsAdmin(parentReq("Org1 Parent", "shared@aulara.test"));
        UserDetailResponse org2 = createInOrg(2, parentReq("Org2 Parent", "shared@aulara.test"));
        assertThat(org2.id()).isNotNull();
    }

    @Test
    @Tag("tenant-isolation")
    void usersAreIsolatedAcrossOrganizations() {
        UserDetailResponse org2User = createInOrg(2, parentReq("Isolated", "isolated2@aulara.test"));

        // Org-1 admin cannot reach an org-2 user by id -> 404 (not 403: existence is not revealed).
        HttpStatusCode crossOrg = rest().get().uri("/api/users/" + org2User.id())
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, "1")
                .exchange((req, res) -> res.getStatusCode());
        assertThat(crossOrg).isEqualTo(HttpStatus.NOT_FOUND);

        // The owning org can.
        UserDetailResponse fetched = rest().get().uri("/api/users/" + org2User.id())
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, "2")
                .retrieve().body(UserDetailResponse.class);
        assertThat(fetched.id()).isEqualTo(org2User.id());
    }

    @Test
    @Tag("tenant-isolation")
    void searchIsScopedToTheCallersOrganization() {
        createInOrg(2, parentReq("Only In Org Two", "scoped2@aulara.test"));

        String org1View = rest().get().uri("/api/users?role=PARENT&q=Only In Org Two")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, "1")
                .retrieve().body(String.class);
        assertThat(org1View).doesNotContain("Only In Org Two");

        String org2View = rest().get().uri("/api/users?role=PARENT&q=Only In Org Two")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, "2")
                .retrieve().body(String.class);
        assertThat(org2View).contains("Only In Org Two");
    }

    @Test
    void registryReadModelConsumesOrganizationCreated() throws InterruptedException {
        long orgId = 4242L;
        rabbitTemplate.convertAndSend(EventChannels.EXCHANGE, EventChannels.RK_ORGANIZATION_CREATED,
                new OrganizationCreatedEvent(orgId, "beta-center", "Beta Center", "Europe/Paris", "TRIAL"));

        boolean present = false;
        for (int i = 0; i < 50; i++) {
            if (organizationRefs.findById(orgId).isPresent()) {
                present = true;
                break;
            }
            Thread.sleep(100);
        }
        assertThat(present).isTrue();
        assertThat(organizationRefs.findById(orgId).orElseThrow().getSlug()).isEqualTo("beta-center");
    }

    private void waitForOrgRef(long id) throws InterruptedException {
        for (int i = 0; i < 50; i++) {
            if (organizationRefs.findById(id).isPresent()) {
                return;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("organization ref " + id + " was not consumed into the read-model");
    }

    @Test
    void slugLoginAuthenticatesWithinTheOrganization() throws InterruptedException {
        rabbitTemplate.convertAndSend(EventChannels.EXCHANGE, EventChannels.RK_ORGANIZATION_CREATED,
                new OrganizationCreatedEvent(2L, "beta-inst", "Beta Institute", "UTC", "ACTIVE"));
        waitForOrgRef(2L);

        createInOrg(2, new AdminCreateUserRequest("Beta Adult", "adult@beta.test", "secret123", null,
                Role.STUDENT, StudentType.ADULT, null, null, null));

        // Login with the org slug succeeds.
        AuthResponse auth = rest().post().uri("/api/users/login")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new LoginRequest("adult@beta.test", "secret123", "beta-inst"))
                .retrieve().body(AuthResponse.class);
        assertThat(auth.token()).isNotBlank();

        // The same credentials without a slug resolve to the default org (1), where this user does
        // not exist -> generic 401.
        assertThat(loginStatus("adult@beta.test", "secret123")).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void loginToSuspendedOrganizationIsRejected() throws InterruptedException {
        rabbitTemplate.convertAndSend(EventChannels.EXCHANGE, EventChannels.RK_ORGANIZATION_CREATED,
                new OrganizationCreatedEvent(3L, "gamma-susp", "Gamma", "UTC", "SUSPENDED"));
        waitForOrgRef(3L);

        createInOrg(3, new AdminCreateUserRequest("Gamma Adult", "adult@gamma.test", "secret123", null,
                Role.STUDENT, StudentType.ADULT, null, null, null));

        HttpStatusCode status = rest().post().uri("/api/users/login")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new LoginRequest("adult@gamma.test", "secret123", "gamma-susp"))
                .exchange((req, res) -> res.getStatusCode());
        assertThat(status).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    // ------------------------------------------------ staff capabilities (Phase K)

    @Test
    void creatingStaffWithAPresetPersistsCapabilities() {
        UserDetailResponse staff = createAsAdmin(new AdminCreateUserRequest(
                "Reception Rita", "rita@aulara.test", "secret123", null, Role.STAFF,
                null, null, null, null, null, CapabilityPreset.RECEPTION, null));
        assertThat(jdbcTemplate.queryForList(
                "SELECT capability FROM user_capabilities WHERE user_id = ?", String.class, staff.id()))
                .containsExactlyInAnyOrder("RECORD_PAYMENT", "MARK_ATTENDANCE", "MANAGE_ENROLLMENTS",
                        "MANAGE_SUBSCRIPTIONS");
    }

    @Test
    void anAccountCreatedWithoutChoosingCapabilitiesGetsItsRolesHouseDefault() {
        // The capability model is on by default, so a new front-desk or branch-manager account must not start empty.
        UserDetailResponse desk = createAsAdmin(new AdminCreateUserRequest(
                "Default Dana", "dana.default@aulara.test", "secret123", null, Role.STAFF, null, null, null, null));
        assertThat(capabilitiesOf(desk.id()))
                .containsExactlyInAnyOrder("RECORD_PAYMENT", "MARK_ATTENDANCE", "MANAGE_ENROLLMENTS",
                        "MANAGE_SUBSCRIPTIONS");

        UserDetailResponse lead = createAsAdmin(new AdminCreateUserRequest(
                "Default Lena", "lena.default@aulara.test", "secret123", null, Role.BRANCH_MANAGER,
                null, null, null, null));
        assertThat(capabilitiesOf(lead.id())).containsExactlyInAnyOrderElementsOf(
                CapabilityPreset.BRANCH_LEAD.capabilities().stream().map(Enum::name).toList());

        UserDetailResponse teacher = createAsAdmin(new AdminCreateUserRequest(
                "Default Theo", "theo.default@aulara.test", "secret123", null, Role.TEACHER, null, null, null, null));
        assertThat(capabilitiesOf(teacher.id())).isEmpty(); // a teacher acts on their own sessions by assignment
    }

    @Test
    void anyoneEditsTheirOwnNameAndPhoneAndNothingElse() {
        UserDetailResponse teacher = createAsAdmin(new AdminCreateUserRequest(
                "Self Editor", "self.editor@aulara.test", "secret123", "0600000001", Role.TEACHER,
                null, null, "Math", null));
        java.util.function.Function<String, RestClient.RequestBodySpec> asSelf = uri -> rest().patch().uri(uri)
                .header(SecurityHeaders.USER_ID, String.valueOf(teacher.id())).header(SecurityHeaders.USER_ROLE, "TEACHER")
                .contentType(MediaType.APPLICATION_JSON);

        // The login identity, role and status are the school's to manage: sending them changes nothing.
        UserDetailResponse edited = asSelf.apply("/api/users/me")
                .body("{\"name\":\"  Renamed Teacher \",\"phone\":\"0600000002\",\"email\":\"attacker@x.test\","
                        + "\"role\":\"OWNER\",\"status\":\"INACTIVE\"}")
                .retrieve().body(UserDetailResponse.class);
        assertThat(edited.name()).isEqualTo("Renamed Teacher");
        assertThat(edited.phone()).isEqualTo("0600000002");
        assertThat(edited.email()).isEqualTo("self.editor@aulara.test");
        assertThat(edited.role()).isEqualTo(Role.TEACHER);
        assertThat(edited.status().name()).isEqualTo("ACTIVE");
        assertThat(loginStatus("self.editor@aulara.test", "secret123")).isEqualTo(HttpStatus.OK); // still signs in

        // A blank name is refused; a blank phone clears it; the other field is left as it was.
        HttpStatusCode blankName = asSelf.apply("/api/users/me").body("{\"name\":\"   \"}")
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(blankName).isEqualTo(HttpStatus.BAD_REQUEST);
        UserDetailResponse cleared = asSelf.apply("/api/users/me").body("{\"phone\":\"\"}")
                .retrieve().body(UserDetailResponse.class);
        assertThat(cleared.phone()).isNull();
        assertThat(cleared.name()).isEqualTo("Renamed Teacher");

        // It is only ever about the caller: an owner's/admin's own edit works too (the admin-side owner-only rule
        // does not stand between anyone and their own profile).
        UserDetailResponse admin = rest().post().uri("/api/users") // only an owner appoints an admin
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "OWNER")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new AdminCreateUserRequest("Self Admin", "self.admin@aulara.test", "secret123", null,
                        Role.ORG_ADMIN, null, null, null, null))
                .retrieve().body(UserDetailResponse.class);
        UserDetailResponse adminEdited = rest().patch().uri("/api/users/me")
                .header(SecurityHeaders.USER_ID, String.valueOf(admin.id())).header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .contentType(MediaType.APPLICATION_JSON).body("{\"name\":\"Self Admin Renamed\"}")
                .retrieve().body(UserDetailResponse.class);
        assertThat(adminEdited.name()).isEqualTo("Self Admin Renamed");

        // No identity, no edit.
        HttpStatusCode anonymous = rest().patch().uri("/api/users/me").contentType(MediaType.APPLICATION_JSON)
                .body("{\"name\":\"Nobody\"}").exchange((rq, rs) -> rs.getStatusCode());
        assertThat(anonymous).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void anExplicitEmptyCapabilityListMeansNoCapabilitiesAtAll() {
        UserDetailResponse readOnly = createAsAdmin(new AdminCreateUserRequest(
                "Readonly Rami", "rami.readonly@aulara.test", "secret123", null, Role.STAFF,
                null, null, null, null, null, null, List.of()));
        assertThat(capabilitiesOf(readOnly.id())).isEmpty();
    }

    private List<String> capabilitiesOf(Long userId) {
        return jdbcTemplate.queryForList("SELECT capability FROM user_capabilities WHERE user_id = ?", String.class, userId);
    }

    @Test
    void updatingCapabilitiesReplacesThem() {
        UserDetailResponse staff = createAsAdmin(new AdminCreateUserRequest(
                "Finance Fred", "fred@aulara.test", "secret123", null, Role.STAFF,
                null, null, null, null, null, CapabilityPreset.RECEPTION, null));
        rest().patch().uri("/api/users/" + staff.id() + "/capabilities")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"capabilities\":[\"VIEW_FINANCE\"]}")
                .retrieve().toBodilessEntity();
        assertThat(jdbcTemplate.queryForList(
                "SELECT capability FROM user_capabilities WHERE user_id = ?", String.class, staff.id()))
                .containsExactly("VIEW_FINANCE");
    }

    @Test
    void updatingCapabilitiesToASetThatOverlapsTheCurrentOneKeepsTheSharedOnes() {
        // The everyday admin edit: keep what the person already has and add one more. Delete-then-insert in one
        // persistence context flushed the insert first and answered 500 (uq_user_capability).
        UserDetailResponse staff = createAsAdmin(new AdminCreateUserRequest(
                "Overlap Olga", "olga@aulara.test", "secret123", null, Role.STAFF,
                null, null, null, null, null, CapabilityPreset.RECEPTION, null));
        rest().patch().uri("/api/users/" + staff.id() + "/capabilities")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"capabilities\":[\"RECORD_PAYMENT\",\"MARK_ATTENDANCE\",\"VIEW_FINANCE\"]}")
                .retrieve().toBodilessEntity();
        assertThat(jdbcTemplate.queryForList(
                "SELECT capability FROM user_capabilities WHERE user_id = ?", String.class, staff.id()))
                .containsExactlyInAnyOrder("RECORD_PAYMENT", "MARK_ATTENDANCE", "VIEW_FINANCE");
    }

    @Test
    void capabilitiesAreRejectedForNonStaffRoles() {
        HttpStatusCode status = createStatus(new AdminCreateUserRequest(
                "Capped Kid", "cappedkid@aulara.test", "secret123", null, Role.STUDENT,
                StudentType.ADULT, null, null, null, null, CapabilityPreset.RECEPTION, null), "ORG_ADMIN");
        assertThat(status).isEqualTo(HttpStatus.BAD_REQUEST);
    }


    // ------------------------------------------------ past-due lock (Phase H)

    @Test
    void loginToPastDueOrganizationIsLockedThenReactivates() throws InterruptedException {
        rabbitTemplate.convertAndSend(EventChannels.EXCHANGE, EventChannels.RK_ORGANIZATION_CREATED,
                new OrganizationCreatedEvent(6L, "pastdue-org", "Past Due", "UTC", "PAST_DUE"));
        waitForOrgRef(6L);
        createInOrg(6, new AdminCreateUserRequest("PD Adult", "adult@pastdue.test", "secret123", null,
                Role.STUDENT, StudentType.ADULT, null, null, null));

        // Valid credentials, but the tenant is locked -> a specific 403 subscription_locked, not the
        // generic credentials 401 (the caller authenticated, so telling their own centre to pay is help).
        String body = rest().post().uri("/api/users/login")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new LoginRequest("adult@pastdue.test", "secret123", "pastdue-org"))
                .exchange((req, res) -> {
                    assertThat(res.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
                    return new String(res.getBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                });
        assertThat(body).contains("subscription_locked");

        // Reactivation: an OrganizationUpdated(ACTIVE) reaches the read-model and login works again.
        rabbitTemplate.convertAndSend(EventChannels.EXCHANGE, EventChannels.RK_ORGANIZATION_UPDATED,
                new OrganizationUpdatedEvent(6L, "pastdue-org", "Past Due", "UTC", "ACTIVE"));
        waitForOrgStatus(6L, "ACTIVE");
        AuthResponse auth = rest().post().uri("/api/users/login")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new LoginRequest("adult@pastdue.test", "secret123", "pastdue-org"))
                .retrieve().body(AuthResponse.class);
        assertThat(auth.token()).isNotBlank();
    }

    @Test
    void aLockedTenantCannotRefreshEither() throws InterruptedException {
        rabbitTemplate.convertAndSend(EventChannels.EXCHANGE, EventChannels.RK_ORGANIZATION_CREATED,
                new OrganizationCreatedEvent(7L, "willlock-org", "Will Lock", "UTC", "ACTIVE"));
        waitForOrgRef(7L);
        createInOrg(7, new AdminCreateUserRequest("WL Adult", "adult@willlock.test", "secret123", null,
                Role.STUDENT, StudentType.ADULT, null, null, null));

        // Obtain a refresh token while the tenant is ACTIVE.
        AuthResponse auth = rest().post().uri("/api/users/login")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new LoginRequest("adult@willlock.test", "secret123", "willlock-org"))
                .retrieve().body(AuthResponse.class);
        assertThat(auth.refreshToken()).isNotBlank();

        // Lock the tenant; the existing session can no longer be extended.
        rabbitTemplate.convertAndSend(EventChannels.EXCHANGE, EventChannels.RK_ORGANIZATION_UPDATED,
                new OrganizationUpdatedEvent(7L, "willlock-org", "Will Lock", "UTC", "PAST_DUE"));
        waitForOrgStatus(7L, "PAST_DUE");
        HttpStatusCode status = rest().post().uri("/api/users/refresh")
                .contentType(MediaType.APPLICATION_JSON).body(new RefreshRequest(auth.refreshToken()))
                .exchange((req, res) -> res.getStatusCode());
        assertThat(status).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void theOwnerCanStillSignInWhileLockedToPay() throws InterruptedException {
        // Carve-out (Phase H): a locked centre blocks staff/teacher/family, but its OWNER may still sign in to
        // reach billing and settle the invoice — never lock the person out of the button that unlocks them.
        rabbitTemplate.convertAndSend(EventChannels.EXCHANGE, EventChannels.RK_ORGANIZATION_CREATED,
                new OrganizationCreatedEvent(8L, "ownerlock-org", "Owner Lock", "UTC", "PAST_DUE"));
        waitForOrgRef(8L);
        // Only an OWNER caller may create an OWNER account.
        rest().post().uri("/api/users")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "OWNER")
                .header(SecurityHeaders.ORG_ID, "8")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new AdminCreateUserRequest("OL Owner", "owner@ownerlock.test", "secret123", null,
                        Role.OWNER, null, null, null, null))
                .retrieve().toBodilessEntity();

        AuthResponse auth = rest().post().uri("/api/users/login")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new LoginRequest("owner@ownerlock.test", "secret123", "ownerlock-org"))
                .retrieve().body(AuthResponse.class);
        assertThat(auth.token()).isNotBlank();
        assertThat(auth.role()).isEqualTo(Role.OWNER);

        // A non-owner in the same locked centre is still refused (the lock is intact for everyone else).
        createInOrg(8, new AdminCreateUserRequest("OL Adult", "adult@ownerlock.test", "secret123", null,
                Role.STUDENT, StudentType.ADULT, null, null, null));
        HttpStatusCode staff = rest().post().uri("/api/users/login")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new LoginRequest("adult@ownerlock.test", "secret123", "ownerlock-org"))
                .exchange((req, res) -> res.getStatusCode());
        assertThat(staff).isEqualTo(HttpStatus.FORBIDDEN);
    }

    private void waitForOrgStatus(long id, String status) throws InterruptedException {
        for (int i = 0; i < 50; i++) {
            if (organizationRefs.findById(id).map(o -> status.equals(o.getStatus())).orElse(false)) {
                return;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("organization ref " + id + " did not reach status " + status);
    }

    // ------------------------------------------------------------ role model (Phase 05)

    @Test
    void lastActiveOwnerCannotBeDeactivated() {
        // The bootstrap account is the org-1 OWNER; deactivating the last one is refused.
        AuthResponse owner = rest().post().uri("/api/users/login")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new LoginRequest("boss@aulara.test", "boss-secret-1", null))
                .retrieve().body(AuthResponse.class);

        HttpStatusCode status = rest().delete().uri("/api/users/" + owner.userId())
                .header(SecurityHeaders.USER_ID, String.valueOf(owner.userId()))
                .header(SecurityHeaders.USER_ROLE, "OWNER")
                .exchange((req, res) -> res.getStatusCode());
        assertThat(status).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void reactivationRestoresLogin() {
        UserDetailResponse parent = createAsAdmin(parentReq("Reactivate Me", "react@aulara.test"));

        rest().delete().uri("/api/users/" + parent.id())
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .exchange((req, res) -> res.getStatusCode());
        assertThat(loginStatus("react@aulara.test", "secret123")).isEqualTo(HttpStatus.UNAUTHORIZED);

        HttpStatusCode reactivated = rest().post().uri("/api/users/" + parent.id() + "/reactivate")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .exchange((req, res) -> res.getStatusCode());
        assertThat(reactivated).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(loginStatus("react@aulara.test", "secret123")).isEqualTo(HttpStatus.OK);
    }

    // ------------------------------------------------------------ the people page (Role 3)

    private record Reply(HttpStatusCode status, String body) {
    }

    private Reply call(String method, String uri, long orgId, String role, String json) {
        RestClient.RequestBodySpec spec = rest().method(org.springframework.http.HttpMethod.valueOf(method)).uri(uri)
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, role)
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId)).contentType(MediaType.APPLICATION_JSON);
        return (json == null ? spec : spec.body(json)).exchange((rq, rs) -> new Reply(rs.getStatusCode(), rs.bodyTo(String.class)));
    }

    /** Call as a BRANCH_MANAGER confined to a single branch (X-User-Branches), for the Phase 3 scope tests. */
    private HttpStatusCode bm(long orgId, long branch, String method, String uri, String json) {
        RestClient.RequestBodySpec spec = rest().method(org.springframework.http.HttpMethod.valueOf(method)).uri(uri)
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "BRANCH_MANAGER")
                .header(SecurityHeaders.ORG_ID, String.valueOf(orgId))
                .header(SecurityHeaders.USER_BRANCHES, String.valueOf(branch))
                .contentType(MediaType.APPLICATION_JSON);
        return (json == null ? spec : spec.body(json)).exchange((rq, rs) -> rs.getStatusCode());
    }

    private long createStaffAsAdmin(long org, String email, long branch) {
        Reply r = call("POST", "/api/users", org, "ORG_ADMIN",
                "{\"name\":\"" + email + "\",\"email\":\"" + email + "\",\"password\":\"secret123\",\"role\":\"STAFF\",\"branchIds\":[" + branch + "]}");
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"id\":(\\d+)").matcher(r.body());
        if (!m.find()) {
            throw new IllegalStateException("no id in create response: " + r.body());
        }
        return Long.parseLong(m.group(1));
    }

    /** A school and two campuses, created the way production does it: by the registry events. */
    private void registerSchool(long org, String slug, long... branches) throws InterruptedException {
        rabbitTemplate.convertAndSend(EventChannels.EXCHANGE, EventChannels.RK_ORGANIZATION_CREATED,
                new OrganizationCreatedEvent(org, slug, slug, "UTC", "ACTIVE"));
        for (long branch : branches) {
            rabbitTemplate.convertAndSend(EventChannels.EXCHANGE, EventChannels.RK_BRANCH_CREATED,
                    new BranchCreatedEvent(org, branch, "Campus " + branch));
        }
        for (long branch : branches) {
            for (int i = 0; i < 50 && !branchRefs.existsByIdAndOrganizationId(branch, org); i++) {
                Thread.sleep(100);
            }
        }
    }

    @Test
    void thePeopleListFiltersByStatusAndCampusAndSortsOnAWhitelist() throws InterruptedException {
        long org = 92;
        registerSchool(org, "people-org", 920, 921);
        Long north = createIn(org, "ORG_ADMIN", "{\"name\":\"Nora North\",\"email\":\"nora@people.test\","
                + "\"password\":\"secret123\",\"role\":\"STAFF\",\"branchIds\":[920]}");
        Long south = createIn(org, "ORG_ADMIN", "{\"name\":\"Sam South\",\"email\":\"sam@people.test\","
                + "\"password\":\"secret123\",\"role\":\"STAFF\",\"branchIds\":[921]}");
        Long everywhere = createIn(org, "ORG_ADMIN", teacherJson("wide@people.test"));
        assertThat(userCall("DELETE", "/api/users/" + south, org, "ORG_ADMIN", "1", null)).isEqualTo(HttpStatus.NO_CONTENT);

        String inactive = call("GET", "/api/users?status=INACTIVE", org, "ORG_ADMIN", null).body();
        assertThat(inactive).contains("sam@people.test").doesNotContain("nora@people.test").doesNotContain("wide@people.test");
        String active = call("GET", "/api/users?status=ACTIVE&role=STAFF", org, "ORG_ADMIN", null).body();
        assertThat(active).contains("nora@people.test").doesNotContain("sam@people.test");

        // A campus lists the people assigned to it — not other campuses' people, not the organization-wide teacher.
        String northOnly = call("GET", "/api/users?branchId=920", org, "ORG_ADMIN", null).body();
        assertThat(northOnly).contains("nora@people.test").doesNotContain("sam@people.test").doesNotContain("wide@people.test");
        // …and the campus filter never reaches into another school's people.
        assertThat(call("GET", "/api/users?branchId=920", 1, "ORG_ADMIN", null).body()).doesNotContain("nora@people.test");

        String byNameDescending = call("GET", "/api/users?role=STAFF&sort=name,desc", org, "ORG_ADMIN", null).body();
        assertThat(byNameDescending.indexOf("Sam South")).isLessThan(byNameDescending.indexOf("Nora North"));
        String byNameAscending = call("GET", "/api/users?role=STAFF&sort=name,asc", org, "ORG_ADMIN", null).body();
        assertThat(byNameAscending.indexOf("Nora North")).isLessThan(byNameAscending.indexOf("Sam South"));

        // The sort is a whitelist, and the whole list is admin-only.
        assertThat(call("GET", "/api/users?sort=password", org, "ORG_ADMIN", null).status()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(call("GET", "/api/users?status=DELETED", org, "ORG_ADMIN", null).status()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(call("GET", "/api/users", org, "STAFF", null).status()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(call("GET", "/api/users", org, "TEACHER", null).status()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(everywhere).isNotNull().isNotEqualTo(north);

        // What can be delegated, and the presets, come from the server so no screen hard-codes them.
        String catalog = call("GET", "/api/users/capabilities/catalog", org, "ORG_ADMIN", null).body();
        assertThat(catalog).contains("RECEPTION").contains("FINANCE").contains("BRANCH_LEAD")
                .contains("MANAGE_ROOMS").contains("RUN_REPORTS").doesNotContain("MANAGE_USERS");
        assertThat(call("GET", "/api/users/capabilities/catalog", org, "STAFF", null).status()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void anAdminReScopesStaffToCampusesAndTheDetailShowsCampusesAndCapabilities() throws InterruptedException {
        long org = 93;
        registerSchool(org, "scope-org", 930, 931);
        Long desk = createIn(org, "ORG_ADMIN", "{\"name\":\"Desk Dana\",\"email\":\"dana@scope.test\","
                + "\"password\":\"secret123\",\"role\":\"STAFF\",\"branchIds\":[930]}");
        Long parent = createIn(org, "ORG_ADMIN", "{\"name\":\"Pat Parent\",\"email\":\"pat@scope.test\","
                + "\"password\":\"secret123\",\"role\":\"PARENT\"}");

        String before = call("GET", "/api/users/" + desk + "/detail", org, "ORG_ADMIN", null).body();
        assertThat(before).contains("\"branchIds\":[930]").contains("RECORD_PAYMENT"); // the house preset for front desk

        assertThat(call("PATCH", "/api/users/" + desk, org, "ORG_ADMIN", "{\"branchIds\":[931]}").status()).isEqualTo(HttpStatus.OK);
        assertThat(call("GET", "/api/users/" + desk + "/detail", org, "ORG_ADMIN", null).body()).contains("\"branchIds\":[931]");
        assertThat(call("PATCH", "/api/users/" + desk, org, "ORG_ADMIN", "{\"branchIds\":[930,931]}").body())
                .contains("930").contains("931");
        // Empty means organization-wide again; leaving the field out changes nothing.
        assertThat(call("PATCH", "/api/users/" + desk, org, "ORG_ADMIN", "{\"branchIds\":[]}").body()).contains("\"branchIds\":[]");
        assertThat(call("PATCH", "/api/users/" + desk, org, "ORG_ADMIN", "{\"phone\":\"0611\"}").body()).contains("\"branchIds\":[]");

        // Unknown campus, another school's campus, and campuses for someone who has none: all 400.
        assertThat(call("PATCH", "/api/users/" + desk, org, "ORG_ADMIN", "{\"branchIds\":[999]}").status()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(call("PATCH", "/api/users/" + desk, org, "ORG_ADMIN", "{\"branchIds\":[500]}").status()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(call("PATCH", "/api/users/" + parent, org, "ORG_ADMIN", "{\"branchIds\":[930]}").status()).isEqualTo(HttpStatus.BAD_REQUEST);

        // A parent's detail carries no campus section; nobody but an admin sees a detail; another school sees nothing.
        assertThat(call("GET", "/api/users/" + parent + "/detail", org, "ORG_ADMIN", null).body()).doesNotContain("branchIds");
        assertThat(call("GET", "/api/users/" + desk + "/detail", org, "STAFF", null).status()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(call("GET", "/api/users/" + desk + "/detail", 1, "ORG_ADMIN", null).status()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(call("PATCH", "/api/users/" + desk, 1, "ORG_ADMIN", "{\"branchIds\":[930]}").status()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void theGuardiansOfAMinorAreReplacedNeverLeftEmptyAndOnlyByAdmins() {
        long org = 94;
        Long p1 = createIn(org, "ORG_ADMIN", "{\"name\":\"Gia One\",\"email\":\"g1@guard.test\",\"password\":\"secret123\",\"role\":\"PARENT\"}");
        Long p2 = createIn(org, "ORG_ADMIN", "{\"name\":\"Gus Two\",\"email\":\"g2@guard.test\",\"password\":\"secret123\",\"role\":\"PARENT\"}");
        Long p3 = createIn(org, "ORG_ADMIN", "{\"name\":\"Gil Three\",\"email\":\"g3@guard.test\",\"password\":\"secret123\",\"role\":\"PARENT\"}");
        Long teacher = createIn(org, "ORG_ADMIN", teacherJson("t@guard.test"));
        Long minor = createIn(org, "ORG_ADMIN", "{\"name\":\"Kid Kim\",\"role\":\"STUDENT\",\"studentType\":\"MINOR\","
                + "\"dateOfBirth\":\"2015-05-05\",\"guardianUserIds\":[" + p1 + "]}");
        Long adult = createIn(org, "ORG_ADMIN", "{\"name\":\"Adult Al\",\"email\":\"al@guard.test\",\"password\":\"secret123\","
                + "\"role\":\"STUDENT\",\"studentType\":\"ADULT\",\"dateOfBirth\":\"1998-01-01\"}");

        // Swap one guardian for two others.
        Reply swapped = call("PUT", "/api/users/students/" + minor + "/guardians", org, "ORG_ADMIN",
                "{\"guardianUserIds\":[" + p2 + "," + p3 + "]}");
        assertThat(swapped.status()).isEqualTo(HttpStatus.OK);
        assertThat(swapped.body()).contains("Gus Two").contains("Gil Three").doesNotContain("Gia One");
        assertThat(call("GET", "/api/users/" + p1 + "/detail", org, "ORG_ADMIN", null).body()).doesNotContain("Kid Kim");
        assertThat(call("GET", "/api/users/" + p2 + "/detail", org, "ORG_ADMIN", null).body()).contains("Kid Kim");
        // Saving the same set again is harmless (no duplicate link, no constraint error).
        assertThat(call("PUT", "/api/users/students/" + minor + "/guardians", org, "ORG_ADMIN",
                "{\"guardianUserIds\":[" + p2 + "," + p3 + "]}").status()).isEqualTo(HttpStatus.OK);

        // Never empty; only real parents; only minors; only admins; only this school.
        assertThat(call("PUT", "/api/users/students/" + minor + "/guardians", org, "ORG_ADMIN", "{\"guardianUserIds\":[]}").status())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(call("PUT", "/api/users/students/" + minor + "/guardians", org, "ORG_ADMIN",
                "{\"guardianUserIds\":[" + teacher + "]}").status()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(call("PUT", "/api/users/students/" + adult + "/guardians", org, "ORG_ADMIN",
                "{\"guardianUserIds\":[" + p1 + "]}").status()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(call("PUT", "/api/users/students/" + minor + "/guardians", org, "STAFF",
                "{\"guardianUserIds\":[" + p1 + "]}").status()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(call("PUT", "/api/users/students/" + minor + "/guardians", 1, "ORG_ADMIN",
                "{\"guardianUserIds\":[" + p1 + "]}").status()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(call("GET", "/api/users/students/" + minor + "/guardians", org, "ORG_ADMIN", null).body())
                .contains("Gus Two").contains("Gil Three"); // the refusals changed nothing
    }

    @Test
    void staffCanBeScopedToAKnownBranchButNotAnUnknownOne() throws InterruptedException {
        rabbitTemplate.convertAndSend(EventChannels.EXCHANGE, EventChannels.RK_ORGANIZATION_CREATED,
                new OrganizationCreatedEvent(5L, "delta-org", "Delta", "UTC", "ACTIVE"));
        rabbitTemplate.convertAndSend(EventChannels.EXCHANGE, EventChannels.RK_BRANCH_CREATED,
                new BranchCreatedEvent(5L, 500L, "Downtown"));
        for (int i = 0; i < 50 && !branchRefs.existsByIdAndOrganizationId(500L, 5L); i++) {
            Thread.sleep(100);
        }

        // Known branch -> created.
        UserDetailResponse staff = createInOrg(5, new AdminCreateUserRequest(
                "Desk Staff", "desk@delta.test", "secret123", null, Role.STAFF,
                null, null, null, null, List.of(500L)));
        assertThat(staff.id()).isNotNull();

        // Unknown branch -> 400.
        HttpStatusCode status = rest().post().uri("/api/users")
                .header(SecurityHeaders.USER_ID, "1").header(SecurityHeaders.USER_ROLE, "ORG_ADMIN")
                .header(SecurityHeaders.ORG_ID, "5")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new AdminCreateUserRequest("Bad Staff", "bad@delta.test", "secret123", null,
                        Role.STAFF, null, null, null, null, List.of(999L)))
                .exchange((req, res) -> res.getStatusCode());
        assertThat(status).isEqualTo(HttpStatus.BAD_REQUEST);
    }
}
